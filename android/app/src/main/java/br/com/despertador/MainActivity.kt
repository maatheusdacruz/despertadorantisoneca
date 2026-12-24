package br.com.despertador

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationBarView
import java.time.LocalDate

/** Moldura do app: barra com 4 abas e a pilha de telas abertas. O conteúdo fica nas classes *Page. */
class MainActivity : ComponentActivity(), Nav {
    override val activity: Activity get() = this

    private lateinit var alarmsPage: AlarmsPage
    private lateinit var tasksPage: TasksPage
    private lateinit var schedulesPage: SchedulesPage
    private lateinit var taskPage: TaskPage
    private lateinit var daysOffPage: DaysOffPage
    private lateinit var weekTable: WeekTable
    private lateinit var settingsPage: SettingsPage
    private lateinit var computerPage: ComputerPage
    private lateinit var testPage: TestPage

    private lateinit var content: FrameLayout
    private lateinit var tabs: BottomNavigationView
    private var stack: List<Screen> = listOf(Screen(Place.ALARMS))
    private var rendered: Screen? = null

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = back()
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmService.createChannel(this)
        TaskNotifier.createChannels(this)
        createPages()
        savedInstanceState?.getStringArray(STATE_STACK)?.mapNotNull(Screen::decode)?.takeIf { it.isNotEmpty() }?.let { stack = it }
        savedInstanceState?.getString(STATE_DAY)?.let { tasksPage.showDay(LocalDate.parse(it)) }
        onBackPressedDispatcher.addCallback(this, backCallback)
        // Reaberto pelos Recentes, o Android reentrega o toque antigo na notificação: ignorar.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) openDayFrom(intent)
        setContentView(buildFrame())

        // Reagenda ao abrir (cobre a migração da versão com alarme único e qualquer agendamento perdido).
        Scheduler.scheduleNext(this)
        TaskScheduler.refresh(this)
        requestRuntimePermissions()
    }

    private fun createPages() {
        val store = Store(this)
        val taskStore = TaskStore(this)
        val request: (Array<String>) -> Unit = { permissionLauncher.launch(it) }
        val issues = Issues(this, store, request)
        alarmsPage = AlarmsPage(this, store, issues)
        weekTable = WeekTable(this, taskStore)
        tasksPage = TasksPage(this, taskStore, weekTable)
        schedulesPage = SchedulesPage(this, taskStore)
        taskPage = TaskPage(this, taskStore)
        daysOffPage = DaysOffPage(this, taskStore)
        settingsPage = SettingsPage(this, store, issues)
        computerPage = ComputerPage(this, store, request)
        testPage = TestPage(this, store, issues, computerPage)
    }

    private fun buildFrame() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        content = FrameLayout(context)
        addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        tabs = BottomNavigationView(context).apply {
            setBackgroundColor(getColor(R.color.card))
            labelVisibilityMode = NavigationBarView.LABEL_VISIBILITY_LABELED
            for (p in Place.values().filter { it.isTab }) menu.add(0, p.ordinal, p.ordinal, p.title).setIcon(p.icon)
            val colors = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, muted))
            itemIconTintList = colors
            itemTextColor = colors
            setOnItemSelectedListener { openTab(Place.values()[it.itemId]); true }
            setOnItemReselectedListener { openTab(Place.values()[it.itemId]) }
        }
        addView(tabs)
        // targetSdk 35+ desenha atrás das barras do sistema: respeita a área segura.
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            tabs.setPadding(0, 0, 0, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    // --------------------------------------------------------------- navegação
    private fun openTab(place: Place) {
        if (place == Place.TASKS) tasksPage.showDay(null)
        stack = listOf(Screen(place))
        refresh()
    }

    override fun open(place: Place, id: Int) {
        if (place.isTab) {
            stack = listOf(Screen(place))
        } else {
            stack = stack + Screen(place, id)
        }
        refresh()
    }

    override fun back() {
        if (stack.size > 1) stack = stack.dropLast(1)
        refresh()
    }

    override fun refresh() {
        if (isFinishing || isDestroyed) return
        // Uma tela cujo cronograma ou tarefa foi excluído devolve null: volta para a anterior.
        var page = build(stack.last())
        while (page == null && stack.size > 1) {
            stack = stack.dropLast(1)
            page = build(stack.last())
        }
        val screen = stack.last()
        // Redesenhar a mesma tela (marcar uma tarefa, por exemplo) não pode voltar ao topo.
        val scrollY = if (screen == rendered) content.getChildAt(0)?.scrollY ?: 0 else 0
        rendered = screen
        backCallback.isEnabled = stack.size > 1
        tabs.menu.findItem(stack.first().place.ordinal)?.isChecked = true
        content.removeAllViews()
        content.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(page)
            post { scrollTo(0, scrollY) }
        })
    }

    private fun build(screen: Screen) = when (screen.place) {
        Place.ALARMS -> alarmsPage.build()
        Place.TASKS -> tasksPage.build()
        Place.SCHEDULES -> schedulesPage.list()
        Place.SETTINGS -> settingsPage.build()
        Place.SCHEDULE -> schedulesPage.detail(screen.id)
        Place.TASK -> taskPage.build(screen.id)
        Place.WEEK -> weekTable.page(screen.id)
        Place.DAYS_OFF -> daysOffPage.build()
        Place.COMPUTER -> computerPage.build()
        Place.TEST -> testPage.build()
    }

    // ------------------------------------------------------------- ciclo de vida
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openDayFrom(intent)
        refresh()
    }

    /** Toque numa notificação de tarefa: abre a aba Tarefas no dia do aviso. */
    private fun openDayFrom(intent: Intent) {
        val day = intent.getStringExtra(TaskNotifier.EXTRA_DAY)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return
        tasksPage.showDay(day)
        stack = listOf(Screen(Place.TASKS))
    }

    /** Fechar a gaveta de notificações não chama onResume; uma tarefa pode ter sido concluída por lá. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && stack.last().place == Place.TASKS) refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArray(STATE_STACK, stack.map { it.encode() }.toTypedArray())
        outState.putString(STATE_DAY, tasksPage.savedDay)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun requestRuntimePermissions() {
        fun missing(permission: String) = checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33 && missing(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT >= 37 && missing(LOCAL_NETWORK)) add(LOCAL_NETWORK)
        }
        if (wanted.isNotEmpty()) permissionLauncher.launch(wanted.toTypedArray())
    }

    private companion object {
        const val STATE_STACK = "stack"
        const val STATE_DAY = "day"
    }
}
