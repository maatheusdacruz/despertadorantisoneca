package br.com.despertador

import android.Manifest
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Tela principal com 4 abas: Alarmes, Pareamento, Teste e Configurações. */
class MainActivity : ComponentActivity() {
    private enum class Tab(val icon: String, val title: String) {
        ALARMS("⏰", "Alarmes"),
        PAIRING("📶", "Pareamento"),
        TEST("🔔", "Teste"),
        SETTINGS("⚙", "Ajustes"),
    }

    private lateinit var store: Store
    private lateinit var content: FrameLayout
    private val tabViews = mutableMapOf<Tab, TextView>()
    private var tab = Tab.ALARMS
    private val main = Handler(Looper.getMainLooper())

    /** Resultado da última verificação de conexão com o computador. */
    private var probeText: String? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        AlarmService.createChannel(this)
        tab = savedInstanceState?.getString(STATE_TAB)?.let { n -> Tab.values().firstOrNull { it.name == n } } ?: Tab.ALARMS

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(View(this).apply { setBackgroundColor(Color.parseColor("#DDDDDD")) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)))
        root.addView(buildTabBar())
        // targetSdk 35+ desenha atrás das barras do sistema: respeita a área segura.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)

        // Reagenda ao abrir (cobre a migração da versão com alarme único e qualquer agendamento perdido).
        Scheduler.scheduleNext(this, store)
        requestRuntimePermissions()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, tab.name)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun buildTabBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#F7F7F7"))
        }
        for (t in Tab.values()) {
            val v = TextView(this).apply {
                text = "${t.icon}\n${t.title}"
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(8))
                setBackgroundResource(selectableBackground())
                setOnClickListener { tab = t; render() }
            }
            tabViews[t] = v
            bar.addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        return bar
    }

    private fun render() {
        if (isFinishing || isDestroyed) return
        tabViews.forEach { (t, v) ->
            val selected = t == tab
            v.setTextColor(if (selected) ACCENT else Color.parseColor("#757575"))
            v.setTypeface(null, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
        val page = when (tab) {
            Tab.ALARMS -> alarmsPage()
            Tab.PAIRING -> pairingPage()
            Tab.TEST -> testPage()
            Tab.SETTINGS -> settingsPage()
        }
        content.removeAllViews()
        content.addView(ScrollView(this).apply { addView(page) })
    }

    // ============================================================ 1. Alarmes
    private fun alarmsPage(): View = page("Alarmes") {
        val now = System.currentTimeMillis()
        val alarms = store.alarms
        val next = Alarm.next(alarms, now)
        val summary = next?.let { (a, at) ->
            "Próximo: ${formatWhen(at)}" + (a.label.takeIf { it.isNotEmpty() }?.let { " — $it" } ?: "")
        } ?: "Nenhum alarme ativo."
        addSpaced(text(summary, 17f), 8)
        store.verifyAt.takeIf { it > 0 }?.let { addSpaced(text("Verificação pendente: ${formatWhen(it)}", 15f, WARN), 4) }
        if (issues().any { it.blocksRinging }) {
            addSpaced(text("⚠ Há pendências que impedem o alarme de tocar direito. Toque aqui para ver.", 15f, ERROR).apply {
                setOnClickListener { tab = Tab.SETTINGS; render() }
            }, 8)
        }
        addSpaced(button("+ Novo alarme") { AlarmEditor(this@MainActivity, store, null) { render() }.show() }, 16)

        if (alarms.isEmpty()) {
            addSpaced(text("Nenhum alarme criado ainda. Toque em “+ Novo alarme”: dá para criar vários, " +
                "cada um semanal (dias da semana), numa data específica ou num período.", 15f, MUTED), 16)
        } else {
            addSpaced(text("Toque num alarme para editar ou excluir.", 13f, MUTED), 16)
            for (a in alarms.sortedWith(Alarm.DISPLAY_ORDER)) {
                addSpaced(divider(), 6)
                addSpaced(alarmRow(a, now), 0)
            }
        }
    }

    private fun alarmRow(a: Alarm, now: Long): View {
        val nextAt = a.nextTrigger(now)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
            setBackgroundResource(selectableBackground())
            setOnClickListener { AlarmEditor(this@MainActivity, store, a) { render() }.show() }
        }
        val active = a.enabled && nextAt != null
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(text(a.timeText, 34f, if (active) Color.BLACK else MUTED, bold = true))
        if (a.label.isNotEmpty()) info.addView(text(a.label, 15f, if (active) Color.BLACK else MUTED))
        info.addView(text(a.describe(), 14f, MUTED))
        val state = when {
            nextAt == null -> "Encerrado (data já passou)"
            !a.enabled -> "Desativado"
            else -> "Toca ${formatWhen(nextAt)}"
        }
        info.addView(text(state, 13f, if (active) ACCENT else MUTED))
        row.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val toggle = Switch(this).apply {
            isChecked = a.enabled
            setOnCheckedChangeListener { sw, checked ->
                if (checked && a.nextTrigger(System.currentTimeMillis()) == null) {
                    sw.isChecked = false
                    toast("Esse alarme não tem mais datas futuras. Toque nele para mudar a data.")
                    return@setOnCheckedChangeListener
                }
                store.saveAlarm(a.copy(enabled = checked))
                Scheduler.scheduleNext(this@MainActivity, store)
                main.post { render() }
            }
        }
        row.addView(toggle)
        return row
    }

    /** "hoje às 07:00", "amanhã às 07:00" ou "qua, 10/12 às 07:00". */
    private fun formatWhen(millis: Long): String {
        val t = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val today = LocalDate.now()
        val time = t.toLocalTime().format(HHMM)
        return when (t.toLocalDate()) {
            today -> "hoje às $time"
            today.plusDays(1) -> "amanhã às $time"
            else -> "${Alarm.shortName(t.dayOfWeek).lowercase()}, ${t.toLocalDate().format(DDMM)} às $time"
        }
    }

    // ========================================================= 2. Pareamento
    private fun pairingPage(): View = page("Pareamento") {
        addSpaced(section("Computador"), 8)
        val host = store.host
        if (host == null) {
            addSpaced(text("Não pareado. Abra o programa no computador e escaneie o QR de pareamento da janela dele.", 16f), 4)
            addSpaced(button("Parear com o computador") { pair() }, 12)
        } else {
            val (ip, port) = Protocol.splitHost(host)
            addSpaced(text("Pareado ✔\nIP do computador: $ip\nPorta: $port", 16f), 4)
            probeText?.let { addSpaced(text(it, 15f), 8) }
            addSpaced(button("Verificar conexão com o computador") { probe() }, 12)
            addSpaced(button("Parear de novo (escanear QR)") { pair() })
            addSpaced(button("Desparear") { confirmUnpair() })
        }

        addSpaced(section("Rede atual do celular"), 24)
        val net = NetInfo.snapshot(this@MainActivity)
        val ssid = when {
            net.type != "Wi-Fi" -> null
            net.ssid != null -> net.ssid
            NetInfo.hasLocationPermission(this@MainActivity) -> "(oculto: ligue a localização do celular)"
            else -> "(oculto: o Android só mostra com a permissão de localização)"
        }
        val lines = buildList {
            add("Conexão: ${net.type}")
            ssid?.let { add("Rede Wi-Fi: $it") }
            add("IP do celular: ${net.ip?.let { "$it/${net.prefix}" } ?: "—"}")
            net.gateway?.let { add("Roteador: $it") }
        }
        addSpaced(text(lines.joinToString("\n"), 16f), 4)

        if (host != null && net.ip != null) {
            val pcIp = Protocol.splitHost(host).first
            if (Protocol.isIpv4(pcIp)) {
                val same = Protocol.sameSubnet(net.ip, pcIp, net.prefix)
                addSpaced(text(
                    if (same) "✔ Celular e computador estão na mesma rede."
                    else "⚠ O computador ($pcIp) não está na rede atual do celular. Conecte os dois no mesmo Wi-Fi " +
                        "ou, se o IP do computador mudou, pareie de novo.",
                    15f, if (same) OK else WARN,
                ), 8)
            }
        }
        if (net.type == "Wi-Fi" && !NetInfo.hasLocationPermission(this@MainActivity)) {
            addSpaced(button("Mostrar o nome da rede Wi-Fi") {
                permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }, 12)
        }
        addSpaced(button("Atualizar") { render() }, 12)
    }

    private fun pair() {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { barcode ->
                val pairing = barcode.rawValue?.let(Protocol::parsePairing)
                if (pairing == null) {
                    toast("QR inválido. Escaneie o QR de pareamento do programa no computador.")
                } else {
                    store.savePairing(pairing)
                    probeText = null
                    toast("Pareado com ${pairing.host}")
                    render()
                }
            }
            .addOnFailureListener { toast("Leitor de QR indisponível: ${it.message}") }
    }

    private fun confirmUnpair() {
        AlertDialog.Builder(this)
            .setMessage("Desparear do computador? Os alarmes continuam tocando, mas só desligam pelo plano B (contas) até parear de novo.")
            .setPositiveButton("Desparear") { _, _ -> store.clearPairing(); probeText = null; render() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Confere, sem disparar o alarme, se o programa do computador responde. */
    private fun probe() {
        val host = store.host ?: return toast("Pareie com o computador primeiro.")
        probeText = "Verificando $host…"
        render()
        Thread {
            val error = RingClient.probe(host)
            val at = LocalTime.now().format(HHMM)
            main.post {
                probeText = if (error == null) "✔ O computador respondeu ($at)." else
                    "✖ Sem resposta do computador ($at): $error\nConfira se o programa está aberto, a porta liberada no firewall " +
                        "e se os dois estão na mesma rede."
                render()
            }
        }.start()
    }

    // ============================================================== 3. Teste
    private fun testPage(): View = page("Teste") {
        addSpaced(text("O teste toca de verdade e avisa o computador, igual a um alarme agendado. " +
            "Depois de tocar no botão, bloqueie a tela para ver como será de manhã.", 15f, MUTED), 8)
        val blocking = issues().filter { it.blocksRinging }
        if (blocking.isNotEmpty()) {
            addSpaced(text("⚠ Resolva antes em Ajustes:\n" + blocking.joinToString("\n") { "• ${it.text}" }, 15f, ERROR).apply {
                setOnClickListener { tab = Tab.SETTINGS; render() }
            }, 12)
        }
        addSpaced(button("Testar alarme em ${Config.TEST_DELAY_S} s") { test(RingMode.ALARM) }, 16)
        addSpaced(text("Como num alarme real, depois de desligar vem a verificação em ${store.verifyDelayMin} min.", 13f, MUTED), 4)
        addSpaced(button("Testar verificação em ${Config.TEST_DELAY_S} s (volume baixo)") { test(RingMode.VERIFY) }, 16)
        addSpaced(text("Toca a ${store.verifyVolumePct}% e dá ${store.verifyWindowMin} min para repetir o ritual.", 13f, MUTED), 4)

        addSpaced(section("Conexão"), 24)
        addSpaced(text(store.host?.let { "Computador: $it" } ?: "Celular ainda não pareado.", 15f), 4)
        probeText?.let { addSpaced(text(it, 15f), 8) }
        if (store.isPaired) addSpaced(button("Verificar conexão com o computador") { probe() }, 12)
        else addSpaced(button("Ir para Pareamento") { tab = Tab.PAIRING; render() }, 12)
    }

    private fun test(mode: RingMode) {
        if (issues().any { it.blocksRinging }) {
            toast("Resolva as pendências (aba Ajustes) antes de testar.")
            return
        }
        if (Scheduler.schedule(this, System.currentTimeMillis() + Config.TEST_DELAY_S * 1000, Kind.TEST, mode)) {
            toast("Vai tocar em ${Config.TEST_DELAY_S} s. Bloqueie a tela para testar de verdade.")
        } else {
            toast("Sem permissão para alarmes exatos.")
        }
    }

    // ======================================================= 4. Configurações
    private fun settingsPage(): View = page("Configurações") {
        addSpaced(section("Permissões"), 8)
        val issues = issues()
        if (issues.isEmpty()) {
            addSpaced(text("Tudo certo com as permissões ✔", 16f, OK), 4)
        } else {
            for (issue in issues) {
                addSpaced(text("• ${issue.text}", 15f, if (issue.blocksRinging) ERROR else WARN), 8)
                addSpaced(button("Corrigir") { issue.fix() }, 4)
            }
        }

        addSpaced(section("Verificação depois do alarme"), 24)
        addSpaced(button("Atraso até a verificação: ${store.verifyDelayMin} min") {
            pickNumber("Minutos entre desligar o alarme e a verificação", (1..60).toList(), store.verifyDelayMin, { "$it min" }) {
                store.verifyDelayMin = it
            }
        }, 8)
        addSpaced(button("Prazo para repetir o ritual: ${store.verifyWindowMin} min") {
            pickNumber("Prazo da verificação (depois disso o volume vai ao máximo)", (1..15).toList(), store.verifyWindowMin, { "$it min" }) {
                store.verifyWindowMin = it
            }
        })
        addSpaced(button("Volume da verificação: ${store.verifyVolumePct}%") {
            pickNumber("Volume da verificação", (5..100 step 5).toList(), store.verifyVolumePct, { "$it%" }) {
                store.verifyVolumePct = it
            }
        })

        addSpaced(section("Plano B"), 24)
        addSpaced(button("Contas seguidas para desligar: ${store.mathCount}") {
            pickNumber("Contas seguidas, sem errar, para desligar sem o computador", (3..20).toList(), store.mathCount, { "$it" }) {
                store.mathCount = it
            }
        }, 8)

        addSpaced(button("Restaurar padrões") {
            AlertDialog.Builder(this@MainActivity).setMessage("Voltar os ajustes acima aos valores padrão?")
                .setPositiveButton("Restaurar") { _, _ -> store.resetSettings(); render() }
                .setNegativeButton("Cancelar", null).show()
        }, 24)

        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
        addSpaced(text("Despertador $version · alarmes ativos: ${store.alarms.count { it.enabled }}", 13f, MUTED), 24)
    }

    private fun pickNumber(title: String, values: List<Int>, current: Int, format: (Int) -> String, onPick: (Int) -> Unit) {
        val picker = NumberPicker(this).apply {
            minValue = 0
            maxValue = values.size - 1
            displayedValues = values.map(format).toTypedArray()
            value = values.indexOfFirst { it >= current }.takeIf { it >= 0 } ?: (values.size - 1)
            wrapSelectorWheel = false
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(picker)
            .setPositiveButton("OK") { _, _ -> onPick(values[picker.value]); render() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ------------------------------------------------------------- pendências
    private class Issue(val text: String, val blocksRinging: Boolean, val fix: () -> Unit)

    private fun issues(): List<Issue> = buildList {
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            add(Issue("Notificações bloqueadas (sem elas a tela do alarme não abre)", true) {
                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            })
        }
        if (Build.VERSION.SDK_INT >= 37 && !granted(LOCAL_NETWORK)) {
            add(Issue("Sem acesso à rede local (não consigo falar com o computador)", false) {
                permissionLauncher.launch(arrayOf(LOCAL_NETWORK))
            })
        }
        if (Build.VERSION.SDK_INT >= 34 && !getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
            add(Issue("Notificações em tela cheia desativadas", true) {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            })
        }
        if (!Scheduler.canScheduleExact(this@MainActivity)) {
            add(Issue("Alarmes exatos não permitidos", true) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            })
        }
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            add(Issue("Otimização de bateria ativa (pode atrasar ou matar o alarme)", false) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            })
        }
        if (!store.isPaired) add(Issue("Celular ainda não pareado com o computador", false) { tab = Tab.PAIRING; render() })
    }

    private fun requestRuntimePermissions() {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT >= 37 && !granted(LOCAL_NETWORK)) add(LOCAL_NETWORK)
        }
        if (wanted.isNotEmpty()) permissionLauncher.launch(wanted.toTypedArray())
    }

    // -------------------------------------------------------------- helpers UI
    private fun page(title: String, build: LinearLayout.() -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(20), dp(20), dp(24))
        addView(text(title, 28f, bold = true))
        build()
    }

    private fun text(s: String, sizeSp: Float, color: Int = Color.BLACK, bold: Boolean = false): TextView =
        label(s, sizeSp, color, bold).apply { gravity = Gravity.START }

    private fun section(s: String) = text(s.uppercase(), 13f, ACCENT, bold = true)

    private fun divider() = View(this).apply {
        setBackgroundColor(Color.parseColor("#E0E0E0"))
        minimumHeight = dp(1)
    }

    private fun selectableBackground(): Int =
        TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private companion object {
        const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
        const val STATE_TAB = "tab"
        val ACCENT = Color.parseColor("#1565C0")
        val MUTED = Color.parseColor("#757575")
        val OK = Color.parseColor("#2E7D32")
        val WARN = Color.parseColor("#E65100")
        val ERROR = Color.parseColor("#C62828")
        val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        val DDMM: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
    }
}
