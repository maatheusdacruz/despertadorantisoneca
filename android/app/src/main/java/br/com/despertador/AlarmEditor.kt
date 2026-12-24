package br.com.despertador

import android.app.Activity
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog

/** Diálogo para criar ou editar um alarme. [onDone] é chamado depois de salvar ou excluir. */
class AlarmEditor(
    private val ctx: Activity,
    private val store: Store,
    private val original: Alarm?,
    private val onDone: () -> Unit,
) {
    private var minuteOfDay = original?.let { it.hour * 60 + it.minute } ?: DEFAULT_MINUTE
    private val picker = RecurrencePicker(ctx, original?.recurrence ?: Recurrence())
    private val labelInput: EditText = ctx.input("Nome (opcional), ex.: Trabalho", original?.label ?: "")

    fun show() {
        val timeView: TextView = ctx.label(formatMinute(minuteOfDay), 56f, ctx.accent, bold = true)
        timeView.contentDescription = "Horário do alarme"
        timeView.setOnClickListener {
            ctx.timeDialog(minuteOfDay) { minuteOfDay = it; timeView.text = formatMinute(it) }
        }
        val dialog = ctx.formDialog(
            title = if (original == null) "Novo alarme" else "Editar alarme",
            onDelete = original?.let { { } }, // só cria o botão; a ação, com confirmação, vem abaixo
            onSave = ::save,
        ) {
            addSpaced(timeView, 0)
            addSpaced(labelInput, 8)
            addSpaced(picker.view, 16)
        }
        // Sobrescrito para o diálogo não fechar enquanto a exclusão não for confirmada.
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { confirmDelete { dialog.dismiss() } }
    }

    private fun build(): Alarm {
        val r = picker.value
        return Alarm(
            id = original?.id ?: 0,
            hour = minuteOfDay / 60,
            minute = minuteOfDay % 60,
            repeat = r.repeat,
            days = r.days,
            date = r.date,
            start = r.start,
            end = r.end,
            label = labelInput.text.toString().trim(),
            enabled = true,
        )
    }

    private fun save(): Boolean {
        val draft = build()
        val error = picker.error() ?: when {
            !draft.isValid -> "Alarme inválido."
            draft.nextTrigger(System.currentTimeMillis()) == null -> when (draft.repeat) {
                Repeat.ONCE -> "Esse dia e horário já passaram."
                else -> "Nenhum dos dias marcados cai dentro do período (ou ele já terminou)."
            }
            else -> null
        }
        if (error != null) {
            ctx.toast(error)
            return false
        }
        val alarm = if (original == null) draft.copy(id = store.newAlarmId()) else draft
        store.saveAlarm(alarm)
        Scheduler.scheduleNext(ctx, store)
        ctx.toast("Alarme salvo: ${alarm.timeText} · ${alarm.describe()}")
        onDone()
        return true
    }

    private fun confirmDelete(afterDelete: () -> Unit) {
        val alarm = original ?: return
        ctx.confirm("Excluir o alarme das ${alarm.timeText}?", "Excluir") {
            store.deleteAlarm(alarm.id)
            Scheduler.scheduleNext(ctx, store)
            afterDelete()
            onDone()
        }
    }

    private companion object {
        const val DEFAULT_MINUTE = 7 * 60
    }
}
