package br.com.despertador

import android.content.Context
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.Chronometer
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Relógio que corre sozinho enquanto a cronometragem [time] está ligada. */
fun Context.runningClock(time: TaskTime, sizeSp: Float = 16f): Chronometer = Chronometer(this).apply {
    textSize = sizeSp
    setTextColor(accent)
    base = SystemClock.elapsedRealtime() - time.total(System.currentTimeMillis())
    start()
}

/** Painel de uma tarefa num dia: descrição, cronômetro opcional, concluir, pular e configurar. */
class TaskSheet(private val nav: Nav, private val store: TaskStore) {
    private val ctx = nav.activity

    fun show(day: LocalDate, taskId: Int) {
        val dialog = BottomSheetDialog(ctx)
        val content = ctx.column { setPadding(ctx.dp(24), ctx.dp(24), ctx.dp(24), ctx.dp(24)) }
        dialog.setContentView(android.widget.ScrollView(ctx).apply { addView(content) })
        content.fill(dialog, day, taskId)
        dialog.show()
        // Aberto inteiro: a altura parcial esconderia os últimos botões.
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
    }

    private fun LinearLayout.fill(dialog: BottomSheetDialog, day: LocalDate, taskId: Int): Unit = with(ctx) {
        val (schedule, task) = store.plan.find(taskId) ?: return dialog.dismiss()
        val today = LocalDate.now()
        val isDone = taskId in store.done.on(day)
        removeAllViews()
        addView(text(task.title, 24f, bold = true))
        addSpaced(text(listOfNotNull(dayTitle(day, today), task.timeText, schedule.name).joinToString(" · "), 14f, muted), 4)
        if (task.description.isNotEmpty()) addSpaced(text(task.description, 16f), 16)

        if (day.isAfter(today)) {
            addSpaced(text("Dá para concluir quando o dia chegar.", 14f, muted), 16)
        } else {
            addTimer(day, taskId, isDone) { fill(dialog, day, taskId); nav.refresh() }
            val action = {
                TaskScheduler.setDone(ctx, day, taskId, !isDone)
                dialog.dismiss()
                nav.refresh()
            }
            addSpaced(if (isDone) softButton("Desfazer conclusão", action) else button("Concluir", action), 16)
        }
        addSpaced(horizontal {
            if (!isDone && !day.isBefore(today)) addView(textButton("Pular este dia") {
                TaskScheduler.edit(ctx, store) {
                    store.updateTask(taskId) { it.withSkip(day) }
                    store.updateTimes { it.stop(day, taskId, System.currentTimeMillis()) }
                }
                dialog.dismiss()
                nav.refresh()
                toast("Pulada em ${day.format(DDMM)}. Para desfazer, abra a configuração da tarefa.")
            }, weighted())
            addView(textButton("Configurar") { dialog.dismiss(); nav.open(Place.TASK, taskId) }, weighted())
        }, 4)
    }

    private fun LinearLayout.addTimer(day: LocalDate, taskId: Int, isDone: Boolean, changed: () -> Unit) = with(ctx) {
        val time = store.times.of(day, taskId)
        fun update(change: (TimeLog, Long) -> TimeLog) {
            store.updateTimes { change(it, System.currentTimeMillis()) }
            changed()
        }
        if (time != null) {
            if (time.isRunning) addSpaced(runningClock(time, 44f).apply { gravity = Gravity.CENTER }, 20)
            else addSpaced(label(formatDuration(time.total(0)), 32f, accent), 20)
            val end = time.endedAt?.let { "fim ${clock(it)}" } ?: "em andamento"
            addSpaced(label("Início ${clock(time.startedAt)} · $end", 14f, muted), 0)
        }
        if (time?.isRunning == true) {
            addSpaced(softButton("Pausar") { update { log, now -> log.stop(day, taskId, now) } }, 12)
        } else if (!isDone) {
            addSpaced(softButton(if (time == null) "Iniciar cronômetro" else "Continuar cronômetro") {
                update { log, now -> log.start(day, taskId, now) }
            }, 16)
        }
        if (time != null && !time.isRunning) addSpaced(textButton("Apagar tempo", muted) {
            confirm("Apagar o tempo registrado neste dia?", "Apagar") { update { log, _ -> log.clear(day, taskId) } }
        }, 0)
    }

    private fun clock(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(HHMM)
}
