package br.com.despertador

import android.Manifest
import android.os.Handler
import android.os.Looper
import android.view.View
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.time.LocalTime

/** Ajustes › Computador: pareamento, conexão e rede. */
class ComputerPage(private val nav: Nav, private val store: Store, private val requestPermissions: (Array<String>) -> Unit) {
    private val ctx = nav.activity
    private val main = Handler(Looper.getMainLooper())

    /** Resultado da última verificação de conexão com o computador. */
    var probeText: String? = null
        private set

    fun build(): View = with(ctx) {
        page("Computador", onBack = nav::back) {
            val host = store.host
            if (host == null) {
                addSpaced(hint("Abra o programa no computador e escaneie o QR de pareamento da janela dele."), 0)
                addSpaced(button("Parear com o computador") { pair() }, 16)
            } else {
                val (ip, port) = Protocol.splitHost(host)
                addSpaced(card { addView(row("Pareado", "IP $ip · porta $port", "✔")) }, 8)
                probeText?.let { addSpaced(hint(it), 12) }
                addSpaced(button("Verificar conexão") { probe() }, 12)
                addSpaced(softButton("Parear de novo (escanear QR)") { pair() }, 4)
                addSpaced(textButton("Desparear", danger) { confirmUnpair() }, 0)
            }
            addSection("Rede atual do celular")
            val net = NetInfo.snapshot(ctx)
            addSpaced(card {
                addView(row("Conexão", value = net.type))
                if (net.type == "Wi-Fi") addView(row("Rede Wi-Fi", value = net.ssid ?: "oculta", detail = when {
                    net.ssid != null -> null
                    NetInfo.hasLocationPermission(ctx) -> "Ligue a localização do celular para ver o nome"
                    else -> "O Android só mostra com a permissão de localização"
                }))
                addView(row("IP do celular", value = net.ip?.let { "$it/${net.prefix}" } ?: "—"))
                net.gateway?.let { addView(row("Roteador", value = it)) }
            }, 8)
            if (host != null && net.ip != null) {
                val pcIp = Protocol.splitHost(host).first
                if (Protocol.isIpv4(pcIp)) {
                    val same = Protocol.sameSubnet(net.ip, pcIp, net.prefix)
                    addSpaced(notice(
                        if (same) "Celular e computador estão na mesma rede."
                        else "O computador ($pcIp) não está na rede atual do celular. Conecte os dois no mesmo Wi-Fi " +
                            "ou, se o IP do computador mudou, pareie de novo.",
                        if (same) okColor else warn,
                    ), 12)
                }
            }
            if (net.type == "Wi-Fi" && !NetInfo.hasLocationPermission(ctx)) {
                addSpaced(softButton("Mostrar o nome da rede Wi-Fi") {
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }, 12)
            }
            addSpaced(textButton("Atualizar") { nav.refresh() }, 4)
        }
    }

    private fun pair() {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(ctx, options).startScan()
            .addOnSuccessListener { barcode ->
                val pairing = barcode.rawValue?.let(Protocol::parsePairing)
                if (pairing == null) {
                    ctx.toast("QR inválido. Escaneie o QR de pareamento do programa no computador.")
                } else {
                    store.savePairing(pairing)
                    probeText = null
                    ctx.toast("Pareado com ${pairing.host}")
                    nav.refresh()
                }
            }
            .addOnFailureListener { ctx.toast("Leitor de QR indisponível: ${it.message}") }
    }

    private fun confirmUnpair() =
        ctx.confirm("Desparear do computador? Os alarmes continuam tocando, mas só desligam pelo plano B (contas) até parear de novo.", "Desparear") {
            store.clearPairing()
            probeText = null
            nav.refresh()
        }

    /** Confere, sem disparar o alarme, se o programa do computador responde. */
    fun probe() {
        val host = store.host ?: return ctx.toast("Pareie com o computador primeiro.")
        probeText = "Verificando $host…"
        nav.refresh()
        Thread {
            val error = RingClient.probe(host)
            val at = LocalTime.now().format(HHMM)
            main.post {
                probeText = if (error == null) "✔ O computador respondeu ($at)." else
                    "✖ Sem resposta do computador ($at): $error\nConfira se o programa está aberto, a porta liberada no firewall " +
                        "e se os dois estão na mesma rede."
                nav.refresh()
            }
        }.start()
    }
}
