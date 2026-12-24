package br.com.despertador

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.time.LocalDate

/**
 * Entrega e agenda os avisos dos cronogramas. Independente do [Scheduler] do despertador: usa outro
 * receiver e não aparece como "próximo alarme" na barra de status. Só há um agendamento por vez.
 */
object TaskScheduler {
    private const val TAG = "TaskScheduler"

    /** Trocado só nos testes. */
    internal var clock: () -> Long = System::currentTimeMillis

    /** Mostra os avisos vencidos e agenda o próximo. */
    fun refresh(ctx: Context, store: TaskStore = TaskStore(ctx)) = edit(ctx, store) {}

    /**
     * Toda mudança em cronogramas passa por aqui: entrega o que venceu com os dados atuais, aplica
     * [change], remove notificações que perderam o sentido e reagenda.
     */
    fun edit(ctx: Context, store: TaskStore = TaskStore(ctx), change: () -> Unit) {
        val now = clock()
        val nudged = deliverDue(ctx, store, now)
        change()
        // O que acabou de ser postado pode ainda não constar como ativo: por isso também `nudged`.
        val hasNudge = TaskNotifier.sync(ctx, store, now) || nudged
        // Lembrete na tela: acorda na virada do dia para retirá-lo.
        val midnight = if (hasNudge) TaskNotifier.endOfDay(TaskAlerts.dayOf(now)) else null
        scheduleNext(ctx, listOfNotNull(TaskAlerts.nextAt(store.plan, store.done, now), midnight).minOrNull())
    }

    fun setDone(ctx: Context, day: LocalDate, taskId: Int, done: Boolean) {
        val store = TaskStore(ctx)
        store.setDone(day, taskId, done, clock()) // antes de entregar: não avisar do que acabou de ser concluído
        refresh(ctx, store)
    }

    /** Devolve se mostrou algum lembrete ([AlertKind.NUDGE]). */
    private fun deliverDue(ctx: Context, store: TaskStore, now: Long): Boolean {
        val last = store.alertsDeliveredUntil
        var nudged = false
        // Primeira execução ou relógio atrasado pelo usuário: recomeça de agora.
        if (last in 1..now) {
            val alerts = TaskAlerts.due(store.plan, store.done, last, now)
            if (alerts.isNotEmpty()) TaskNotifier.show(ctx, store, alerts, now)
            nudged = alerts.any { it.kind == AlertKind.NUDGE }
        }
        store.alertsDeliveredUntil = now
        return nudged
    }

    private fun scheduleNext(ctx: Context, at: Long?) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val operation = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, TaskReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (at == null) {
            am.cancel(operation)
            return
        }
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
        } catch (e: SecurityException) {
            Log.w(TAG, "Sem alarmes exatos; o aviso pode atrasar", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
        }
    }
}

/** Disparo de um aviso agendado ou toque em "Concluir" na notificação. */
class TaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TaskNotifier.ACTION_DONE) {
            TaskScheduler.refresh(context)
            return
        }
        val taskId = intent.getIntExtra(TaskNotifier.EXTRA_TASK_ID, -1)
        val day = intent.getStringExtra(TaskNotifier.EXTRA_DAY)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (taskId < 0 || day == null) {
            Log.w("TaskReceiver", "Conclusão sem tarefa ou dia válido")
            return
        }
        TaskScheduler.setDone(context, day, taskId, true)
    }
}
