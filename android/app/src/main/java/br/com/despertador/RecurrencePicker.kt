package br.com.despertador

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.time.DayOfWeek
import java.time.LocalDate

/** Campos para escolher a repetição (semanal, data, período). Usado por alarmes, cronogramas e tarefas. */
class RecurrencePicker(private val ctx: Context, initial: Recurrence) {
    private var repeat = initial.repeat
    private var days: Set<DayOfWeek> = initial.days
    private var date: LocalDate = initial.date ?: LocalDate.now().plusDays(1)
    private var start: LocalDate = initial.start ?: LocalDate.now()
    private var end: LocalDate = initial.end ?: LocalDate.now().plusDays(6)

    private val dayToggles = mutableMapOf<DayOfWeek, TextView>()
    private val dateButton = ctx.softButton("") { ctx.dateDialog(date) { date = it; refresh() } }
    private val startButton = ctx.softButton("") { ctx.dateDialog(start) { start = it; if (end.isBefore(it)) end = it; refresh() } }
    private val endButton = ctx.softButton("") { ctx.dateDialog(end) { end = it; refresh() } }
    private val rangeBox = ctx.column {
        addSpaced(startButton, 0)
        addSpaced(endButton, 4)
    }
    private val daysBox = buildDays()

    val view: View = ctx.column {
        addView(ctx.segmented(listOf("Semanal", "Data", "Período"), OPTIONS.indexOf(repeat)) { repeat = OPTIONS[it]; refresh() })
        addSpaced(dateButton, 8)
        addSpaced(rangeBox, 8)
        addSpaced(daysBox, 12)
    }

    init {
        refresh()
    }

    val value: Recurrence
        get() = Recurrence(
            repeat = repeat,
            days = days,
            date = date.takeIf { repeat == Repeat.ONCE },
            start = start.takeIf { repeat == Repeat.RANGE },
            end = end.takeIf { repeat == Repeat.RANGE },
        )

    /** Mensagem de erro da escolha atual; null se estiver tudo certo. */
    fun error(): String? = when {
        repeat != Repeat.ONCE && days.isEmpty() -> "Marque pelo menos um dia da semana."
        repeat == Repeat.RANGE && end.isBefore(start) -> "A data final é anterior à inicial."
        else -> null
    }

    private fun buildDays(): View = ctx.column {
        addView(ctx.horizontal {
            for (d in DayOfWeek.values()) {
                val toggle = ctx.dayToggle(Alarm.shortName(d), d in days)
                toggle.setOnClickListener { setDays(if (d in days) days - d else days + d) }
                dayToggles[d] = toggle
                addView(toggle, weighted().apply { marginEnd = ctx.dp(3) })
            }
        })
        addSpaced(ctx.horizontal {
            for ((text, set) in listOf("Todos" to Alarm.ALL_DAYS, "Seg–Sex" to Alarm.WEEKDAYS, "Sáb e dom" to Alarm.WEEKEND)) {
                addView(ctx.textButton(text) { setDays(set) }.apply { textSize = 13f; setPadding(0, 0, 0, 0) }, weighted())
            }
        }, 4)
    }

    private fun setDays(set: Set<DayOfWeek>) {
        days = set
        dayToggles.forEach { (d, toggle) -> toggle.paintDayToggle(d in set) }
    }

    private fun refresh() {
        dateButton.text = "Data: ${date.format(Alarm.DATE)}"
        startButton.text = "De: ${start.format(Alarm.DATE)}"
        endButton.text = "Até: ${end.format(Alarm.DATE)}"
        dateButton.visibility = if (repeat == Repeat.ONCE) View.VISIBLE else View.GONE
        rangeBox.visibility = if (repeat == Repeat.RANGE) View.VISIBLE else View.GONE
        daysBox.visibility = if (repeat == Repeat.ONCE) View.GONE else View.VISIBLE
    }

    private companion object {
        val OPTIONS = listOf(Repeat.WEEKLY, Repeat.ONCE, Repeat.RANGE)
    }
}

/** Diálogo para trocar uma repetição; não aceita uma que nunca mais aconteça. */
fun Context.recurrenceDialog(title: String, current: Recurrence, onSave: (Recurrence) -> Unit) {
    val picker = RecurrencePicker(this, current)
    formDialog(title, onSave = {
        val value = picker.value
        val error = picker.error()
            ?: "Nenhum dia marcado cai dentro do período (ou ele já terminou).".takeIf { value.nextDay(LocalDate.now()) == null }
        if (error != null) toast(error) else onSave(value)
        error == null
    }) { addSpaced(picker.view, 0) }
}
