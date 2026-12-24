package br.com.despertador

import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import java.time.LocalDate

/** Tabela dos próximos dias: uma coluna por dia, uma linha por horário. A coluna dos horários fica fixa. */
class WeekTable(private val nav: Nav, private val store: TaskStore) {
    private val ctx = nav.activity
    private val sheet = TaskSheet(nav, store)

    /** Semanas a partir da atual. */
    private var offset = 0L
    private var scrollX = 0

    /** Tela com a tabela de um só cronograma; null se ele não existe mais. */
    fun page(scheduleId: Int): View? {
        val schedule = store.schedules.find { it.id == scheduleId } ?: return null
        return ctx.page(schedule.name, onBack = nav::back) { addSpaced(table(scheduleId, null), 8) }
    }

    /** [scheduleId] null = todos os cronogramas. [onDay]: toque no cabeçalho de um dia. */
    fun table(scheduleId: Int?, onDay: ((LocalDate) -> Unit)?): View = with(ctx) {
        val today = LocalDate.now()
        val first = today.plusDays(offset * DAYS)
        val days = (0 until DAYS).map(first::plusDays)
        val plan = store.plan
        val byDay = days.associateWith { day -> plan.tasksOn(day).filter { scheduleId == null || it.schedule.id == scheduleId } }
        // null (sem horário) vira a última linha.
        val slots = byDay.values.flatten().map { it.task.minuteOfDay }.distinct().sortedBy { it ?: Int.MAX_VALUE }
        column {
            addView(weekBar(days))
            if (slots.isEmpty()) {
                addSpaced(label("Nada nestes dias", 18f, muted), 48)
                return@column
            }
            val header = days.map { day -> headerCell(day, today, plan.dayOff(day), onDay) }
            val rows = slots.map { slot -> days.map { day -> cell(byDay.getValue(day).filter { it.task.minuteOfDay == slot }, day, today) } }
            addSpaced(grid(listOf("") + slots.map { it?.let(::formatMinute) ?: "Dia" }, listOf(header) + rows), 8)
            addSpaced(hint("Toque numa tarefa para ver detalhes."), 12)
        }
    }

    private fun weekBar(days: List<LocalDate>): View = with(ctx) {
        fun move(by: Long) { offset += by; scrollX = 0; nav.refresh() }
        horizontal {
            addView(iconButton(R.drawable.ic_prev, "Dias anteriores") { move(-1) }.apply { isEnabled = offset > 0; alpha = if (offset > 0) 1f else 0.3f })
            addView(label("${days.first().format(DDMM)} a ${days.last().format(DDMM)}", 18f, bold = true), weighted())
            addView(iconButton(R.drawable.ic_next, "Próximos dias") { move(1) })
        }
    }

    /** Monta as linhas com a mesma altura na coluna fixa e na parte que rola. */
    private fun grid(labels: List<String>, rows: List<List<View>>): View = with(ctx) {
        val width = dp(COLUMN_DP)
        val exact = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val heights = rows.map { cells -> cells.maxOf { it.measure(exact, any); it.measuredHeight } }
        val fixed = column()
        val scrolling = column()
        rows.forEachIndexed { i, cells ->
            if (i > 0) listOf(fixed, scrolling).forEach { it.addView(line(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))) }
            fixed.addView(label(labels[i], 13f, muted, bold = true).apply { gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP; setPadding(0, dp(10), 0, 0) },
                LinearLayout.LayoutParams(dp(LABEL_DP), heights[i]))
            scrolling.addView(LinearLayout(ctx).apply { cells.forEach { addView(it, LinearLayout.LayoutParams(width, heights[i])) } })
        }
        card {
            orientation = LinearLayout.HORIZONTAL
            addView(fixed)
            addView(HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                addView(scrolling)
                val restore = this@WeekTable.scrollX
                post { scrollTo(restore, 0) }
                setOnScrollChangeListener { _, x, _, _, _ -> this@WeekTable.scrollX = x }
            }, weighted())
        }
    }

    private fun line() = View(ctx).apply { setBackgroundColor(ctx.getColor(R.color.line)) }

    private fun headerCell(day: LocalDate, today: LocalDate, off: DayOff?, onDay: ((LocalDate) -> Unit)?): View = with(ctx) {
        column {
            setPadding(dp(8), dp(10), dp(8), dp(10))
            addView(text(if (day == today) "Hoje" else Alarm.shortName(day.dayOfWeek), 15f, if (day == today) accent else ink, bold = true))
            addView(text(day.format(DDMM), 13f, muted))
            off?.let { addView(text(it.name, 12f, warn)) }
            onDay?.let { action -> setOnClickListener { action(day) } }
        }
    }

    private fun cell(tasks: List<PlannedTask>, day: LocalDate, today: LocalDate): View = with(ctx) {
        val done = store.done.on(day)
        column {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            for ((_, task) in tasks) {
                val isDone = task.id in done
                addView(text(task.title, 14f, if (isDone) muted else if (isLate(task, day, today)) danger else ink).apply {
                    setPadding(dp(4), dp(6), dp(4), dp(6))
                    if (isDone) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    setOnClickListener { sheet.show(day, task.id) }
                })
            }
        }
    }

    private companion object {
        const val DAYS = 7L
        const val COLUMN_DP = 116
        const val LABEL_DP = 52
    }
}
