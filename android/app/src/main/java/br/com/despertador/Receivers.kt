package br.com.despertador

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** Recebe os disparos do AlarmManager e inicia o serviço de toque. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra(Scheduler.EXTRA_KIND)?.let { runCatching { Kind.valueOf(it) }.getOrNull() } ?: return
        val store = Store(context)
        when (kind) {
            Kind.ALARM -> {
                val id = intent.getIntExtra(Scheduler.EXTRA_ALARM_ID, -1)
                val alarm = store.alarms.find { it.id == id }
                // Alarme de data única se desativa depois de tocar.
                if (alarm != null && alarm.repeat == Repeat.ONCE) store.saveAlarm(alarm.copy(enabled = false))
                Scheduler.scheduleNext(context, store) // agenda o próximo antes de qualquer coisa
                if (alarm != null && alarm.enabled) AlarmService.start(context, RingMode.ALARM)
                else Log.w("AlarmReceiver", "Disparo do alarme $id ignorado (removido ou desativado)")
            }
            Kind.TEST -> AlarmService.start(context, RingMode.fromName(intent.getStringExtra(Scheduler.EXTRA_MODE)) ?: RingMode.ALARM)
            Kind.VERIFY -> AlarmService.start(context, RingMode.VERIFY)
            Kind.RESUME -> AlarmService.start(context, store.ringMode ?: return)
        }
    }
}

/**
 * Depois do boot (ou de atualização do app / mudança de hora) reagenda tudo.
 * No Android 15+ um FGS mediaPlayback não pode iniciar a partir de BOOT_COMPLETED, então o
 * alarme interrompido é religado por um alarme exato alguns segundos depois.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        Scheduler.scheduleNext(context, store)
        val soon = System.currentTimeMillis() + Config.BOOT_DELAY_S * 1000
        val restart = intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        val mode = store.ringMode
        when {
            mode != null && restart -> Scheduler.schedule(context, soon, Kind.RESUME, mode)
            store.verifyAt > 0 -> Scheduler.schedule(context, maxOf(store.verifyAt, soon), Kind.VERIFY)
        }
        // Por último e isolado: um erro nos cronogramas nunca pode impedir o despertador de voltar.
        runCatching { TaskScheduler.refresh(context) }.onFailure { Log.e("BootReceiver", "Falha ao reagendar cronogramas", it) }
        Log.i("BootReceiver", "${intent.action}: ringMode=$mode verifyAt=${store.verifyAt}")
    }
}
