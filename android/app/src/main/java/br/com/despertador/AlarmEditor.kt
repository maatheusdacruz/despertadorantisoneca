package br.com.despertador

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Toast
import android.widget.ToggleButton
import java.time.DayOfWeek
import java.time.LocalDate

/** Diálogo para criar ou editar um alarme. [onDone] é chamado depois de salvar ou excluir. */
class AlarmEditor(
    private val activity: Activity,
    private val store: Store,
    private val original: Alarm?,
    private val onDone: () -> Unit,
) {
    private val ctx = activity
    private var hour = original?.hour ?: 7
    private var minute = original?.minute ?: 0
    private var repeat = original?.repeat ?: Repeat.WEEKLY
    private val days = (original?.days ?: Alarm.ALL_DAYS).toMutableSet()
    private var date: LocalDate = original?.date ?: LocalDate.now().plusDays(1)
    private var start: LocalDate = original?.start ?: LocalDate.now()
    private var end: LocalDate = original?.end ?: LocalDate.now().plusDays(6)

    private lateinit var timeButton: Button
    private lateinit var labelInput: EditText
    private lateinit var dateBox: View
    private lateinit var dateButton: Button
    private lateinit var rangeBox: View
    private lateinit var startButton: Button
    private lateinit var endButton: Button
    private lateinit var daysBox: View
    private val dayToggles = mutableMapOf<DayOfWeek, ToggleButton>()

    fun show() {
        val dialog = AlertDialog.Builder(ctx)
            .setTitle(if (original == null) "Novo alarme" else "Editar alarme")
            .setView(buildView())
            .setPositiveButton("Salvar", null)
            .setNegativeButton("Cancelar", null)
            .apply { if (original != null) setNeutralButton("Excluir", null) }
            .create()
        dialog.setOnShowListener {
            // Botões sobrescritos para o diálogo não fechar quando há erro.
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (save()) dialog.dismiss() }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { confirmDelete { dialog.dismiss() } }
        }
        dialog.show()
    }

    // --------------------------------------------------------------------- UI
    private fun buildView(): View {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), ctx.dp(8))
        }
        timeButton = ctx.button("") { pickTime() }.apply { textSize = 40f }
        root.addSpaced(timeButton, 4)

        labelInput = EditText(ctx).apply {
            hint = "Nome (opcional), ex.: Trabalho"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
            setText(original?.label ?: "")
        }
        root.addSpaced(labelInput, 8)

        root.addSpaced(sectionTitle("Repetição"), 16)
        val group = RadioGroup(ctx).apply { orientation = RadioGroup.VERTICAL }
        val options = listOf(
            Repeat.WEEKLY to "Semanal (dias da semana, sempre)",
            Repeat.ONCE to "Data específica (uma vez)",
            Repeat.RANGE to "Período (de uma data até outra)",
        )
        for ((r, text) in options) {
            group.addView(RadioButton(ctx).apply {
                id = View.generateViewId()
                this.text = text
                textSize = 16f
                isChecked = r == repeat
                setOnCheckedChangeListener { _, checked -> if (checked) { repeat = r; refresh() } }
            })
        }
        root.addSpaced(group, 4)

        dateButton = ctx.button("") { pickDate(date) { date = it } }
        dateBox = dateButton
        root.addSpaced(dateBox, 8)

        startButton = ctx.button("") { pickDate(start) { start = it; if (end.isBefore(it)) end = it } }
        endButton = ctx.button("") { pickDate(end) { end = it } }
        rangeBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addSpaced(startButton, 0)
            addSpaced(endButton, 6)
        }
        root.addSpaced(rangeBox, 8)

        daysBox = buildDays()
        root.addSpaced(daysBox, 12)

        refresh()
        return ScrollView(ctx).apply { addView(root) }
    }

    private fun buildDays(): View {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        box.addView(sectionTitle("Dias da semana"))
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for (d in DayOfWeek.values()) {
            val t = ToggleButton(ctx).apply {
                val name = Alarm.shortName(d)
                textOn = name
                textOff = name
                isChecked = d in days
                textSize = 12f
                minWidth = 0
                minimumWidth = 0
                setPadding(0, 0, 0, 0)
                setOnCheckedChangeListener { _, checked -> if (checked) days.add(d) else days.remove(d) }
            }
            dayToggles[d] = t
            row.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addSpaced(row, 4)
        val presets = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for ((text, set) in listOf("Todos" to Alarm.ALL_DAYS, "Seg–Sex" to Alarm.WEEKDAYS, "Fim de semana" to Alarm.WEEKEND)) {
            presets.addView(Button(ctx).apply {
                this.text = text
                isAllCaps = false
                textSize = 13f
                setOnClickListener { setDays(set) }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addSpaced(presets, 4)
        return box
    }

    private fun sectionTitle(text: String) = ctx.label(text, 15f, Color.DKGRAY, bold = true).apply { gravity = Gravity.START }

    private fun setDays(set: Set<DayOfWeek>) {
        days.clear()
        days.addAll(set)
        dayToggles.forEach { (d, t) -> t.isChecked = d in set }
    }

    private fun refresh() {
        timeButton.text = "%02d:%02d".format(hour, minute)
        dateButton.text = "Data: ${date.format(Alarm.DATE)}"
        startButton.text = "De: ${start.format(Alarm.DATE)}"
        endButton.text = "Até: ${end.format(Alarm.DATE)}"
        dateBox.visibility = if (repeat == Repeat.ONCE) View.VISIBLE else View.GONE
        rangeBox.visibility = if (repeat == Repeat.RANGE) View.VISIBLE else View.GONE
        daysBox.visibility = if (repeat == Repeat.ONCE) View.GONE else View.VISIBLE
    }

    // ----------------------------------------------------------------- ações
    private fun pickTime() {
        TimePickerDialog(ctx, { _, h, m -> hour = h; minute = m; refresh() }, hour, minute, true).show()
    }

    private fun pickDate(current: LocalDate, set: (LocalDate) -> Unit) {
        DatePickerDialog(ctx, { _, y, m, d -> set(LocalDate.of(y, m + 1, d)); refresh() },
            current.year, current.monthValue - 1, current.dayOfMonth).apply {
            datePicker.minDate = System.currentTimeMillis() - 1000
        }.show()
    }

    private fun build(): Alarm = Alarm(
        id = original?.id ?: 0,
        hour = hour,
        minute = minute,
        repeat = repeat,
        days = days.toSet(),
        date = date.takeIf { repeat == Repeat.ONCE },
        start = start.takeIf { repeat == Repeat.RANGE },
        end = end.takeIf { repeat == Repeat.RANGE },
        label = labelInput.text.toString().trim(),
        enabled = true,
    )

    private fun save(): Boolean {
        var alarm = build()
        val error = when {
            repeat != Repeat.ONCE && days.isEmpty() -> "Marque pelo menos um dia da semana."
            repeat == Repeat.RANGE && end.isBefore(start) -> "A data final é anterior à inicial."
            !alarm.isValid -> "Alarme inválido."
            alarm.nextTrigger(System.currentTimeMillis()) == null -> when (repeat) {
                Repeat.ONCE -> "Esse dia e horário já passaram."
                else -> "Nenhum dos dias marcados cai dentro do período (ou ele já terminou)."
            }
            else -> null
        }
        if (error != null) {
            Toast.makeText(ctx, error, Toast.LENGTH_LONG).show()
            return false
        }
        if (original == null) alarm = alarm.copy(id = store.newAlarmId())
        store.saveAlarm(alarm)
        Scheduler.scheduleNext(ctx, store)
        Toast.makeText(ctx, "Alarme salvo: ${alarm.timeText} · ${alarm.describe()}", Toast.LENGTH_LONG).show()
        onDone()
        return true
    }

    private fun confirmDelete(afterDelete: () -> Unit) {
        val a = original ?: return
        AlertDialog.Builder(ctx)
            .setMessage("Excluir o alarme das ${a.timeText}?")
            .setPositiveButton("Excluir") { _, _ ->
                store.deleteAlarm(a.id)
                Scheduler.scheduleNext(ctx, store)
                afterDelete()
                onDone()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
