package br.com.despertador

import android.app.NotificationManager
import android.graphics.Paint
import android.view.View
import android.widget.LinearLayout
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.time.LocalDate
import java.time.LocalTime

/** Aba Tarefas: o que fazer num dia (com caixas para concluir) ou a tabela da semana. */
class TasksPage(private val nav: Nav, private val store: TaskStore, private val week: WeekTable) {
    private val ctx = nav.activity
    private val sheet = TaskSheet(nav, store)

    /** Dia mostrado; null acompanha o dia atual. */
    private var chosenDay: LocalDate? = null
    private var chosenOn: LocalDate? = null
    private var showWeek = false

    /** Escolha a preservar ao recriar a tela. */
    val savedDay: String? get() = chosenDay?.toString()

    fun showDay(day: LocalDate?) {
        val today = LocalDate.now()
        chosenDay = day?.takeIf { it != today }
        chosenOn = today
        if (day != null) showWeek = false
    }

    fun build(): View = with(ctx) {
        val today = LocalDate.now()
        if (chosenOn != today) chosenDay = null // o dia virou desde a escolha: volta para hoje
        val day = chosenDay ?: today
        page("Tarefas") {
            addSpaced(segmented(listOf("Dia", "Semana"), if (showWeek) 1 else 0) { showWeek = it == 1; nav.refresh() }, 0)
            if (!getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
                addSpaced(notice("Notificações bloqueadas: os avisos não vão aparecer. Toque para resolver.", danger) { nav.open(Place.SETTINGS) }, 12)
            }
            addRunningElsewhere(day)
            if (showWeek) addSpaced(week.table(null) { showDay(it); showWeek = false; nav.refresh() }, 12) else addDay(day, today)
        }
    }

    /** Cronômetro ligado que a lista mostrada não contém: outro dia, ou tarefa que saiu deste. */
    private fun LinearLayout.addRunningElsewhere(day: LocalDate) {
        val plan = store.plan
        val listed = if (showWeek) emptySet() else plan.tasksOn(day).map { day to it.task.id }.toSet()
        for ((other, taskId) in store.times.running().filter { it !in listed }) {
            val title = plan.find(taskId)?.task?.title ?: continue
            addSpaced(ctx.notice("Cronômetro ligado: $title (${other.format(DDMM)})", ctx.accent) { sheet.show(other, taskId) }, 12)
        }
    }

    private fun LinearLayout.addDay(day: LocalDate, today: LocalDate) = with(ctx) {
        addSpaced(dayBar(day, today), 8)
        val plan = store.plan
        val done = store.done.on(day)
        val tasks = plan.tasksOn(day)
        plan.dayOff(day)?.let { addSpaced(hint("Dia restrito: ${it.name}"), 4) }
        if (tasks.isEmpty()) {
            addSpaced(label("Nada para este dia", 18f, muted), 48)
            if (plan.schedules.isEmpty()) addSpaced(button("Criar um cronograma") { nav.open(Place.SCHEDULES) }, 16)
            return@with
        }
        val count = tasks.count { it.task.id in done }
        addSpaced(hint(if (count == tasks.size) "Tudo concluído ✔" else "$count de ${tasks.size} concluídas"), 8)
        addSpaced(LinearProgressIndicator(ctx).apply {
            max = tasks.size
            progress = count
            trackThickness = dp(6)
            trackCornerRadius = dp(3)
            trackColor = getColor(R.color.accent_soft)
            setIndicatorColor(if (count == tasks.size) okColor else accent)
        }, 8)
        val (timed, floating) = tasks.partition { it.task.minuteOfDay != null }
        for ((title, group) in listOf("Com horário" to timed, "Durante o dia" to floating)) {
            if (group.isEmpty()) continue
            addSection(title)
            addSpaced(card { group.forEach { addView(taskRow(it, day, today, it.task.id in done)) } }, 8)
        }
    }

    private fun dayBar(day: LocalDate, today: LocalDate): View = with(ctx) {
        fun go(target: LocalDate) { showDay(target); nav.refresh() }
        horizontal {
            addView(iconButton(R.drawable.ic_prev, "Dia anterior") { go(day.minusDays(1)) }.apply {
                isEnabled = day.isAfter(today.minusDays(TaskStore.KEEP_DAYS))
            })
            addView(label(dayTitle(day, today), 18f, bold = true).apply { setOnClickListener { go(today) } }, weighted())
            addView(iconButton(R.drawable.ic_next, "Próximo dia") { go(day.plusDays(1)) })
        }
    }

    private fun taskRow(planned: PlannedTask, day: LocalDate, today: LocalDate, isDone: Boolean): View = with(ctx) {
        val task = planned.task
        val late = !isDone && isLate(task, day, today)
        val time = store.times.of(day, task.id)
        val detail = listOfNotNull(
            task.timeText?.let { if (late) "$it · atrasada" else it },
            planned.schedule.name,
            time?.takeIf { !it.isRunning }?.let { formatDuration(it.total(0)) },
        ).joinToString(" · ")
        val row = row(task.title, detail, color = if (isDone) muted else if (late) danger else ink) { sheet.show(day, task.id) }
        row.setPadding(dp(8), dp(6), dp(16), dp(6))
        if (isDone) (((row.getChildAt(0) as LinearLayout).getChildAt(0)) as android.widget.TextView).apply {
            paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        }
        row.addView(MaterialCheckBox(ctx).apply {
            contentDescription = "Concluir ${task.title}"
            isChecked = isDone
            isEnabled = !day.isAfter(today)
            setOnCheckedChangeListener { _, checked -> post { TaskScheduler.setDone(ctx, day, task.id, checked); nav.refresh() } }
        }, 0)
        if (time != null && time.isRunning) row.addView(runningClock(time))
        row
    }
}

fun isLate(task: Task, day: LocalDate, today: LocalDate): Boolean {
    val now = LocalTime.now()
    val minute = task.minuteOfDay ?: return false
    return day.isBefore(today) || (day == today && minute < now.hour * 60 + now.minute)
}

/** "Hoje, 24/12", "Amanhã, 25/12" ou "Sáb, 26/12". */
fun dayTitle(day: LocalDate, today: LocalDate): String {
    val name = when (day) {
        today -> "Hoje"
        today.minusDays(1) -> "Ontem"
        today.plusDays(1) -> "Amanhã"
        else -> Alarm.shortName(day.dayOfWeek)
    }
    return "$name, ${day.format(DDMM)}"
}
