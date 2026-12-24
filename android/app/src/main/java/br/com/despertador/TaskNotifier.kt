package br.com.despertador

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import java.time.LocalDate
import java.time.ZoneId

/**
 * Notificações das tarefas. Avisos que vencem juntos saem numa notificação só; cada tarefa aparece em no
 * máximo uma. O que cada notificação contém fica nos extras dela, para poder atualizá-la quando algo muda.
 */
object TaskNotifier {
    const val ACTION_DONE = "br.com.despertador.TASK_DONE"
    const val EXTRA_TASK_ID = "taskId"
    const val EXTRA_DAY = "day"

    private const val TAG = "tarefas"
    private const val EXTRA_ITEMS = "items"
    private const val MINUTE_MS = 60_000L

    /** O Android mostra no máximo 3 botões por notificação. */
    private const val MAX_ACTIONS = 3

    /** Um aviso dentro de uma notificação. */
    private data class Item(val taskId: Int, val day: LocalDate, val kind: AlertKind, val minute: Int?, val titleHash: Int) {
        constructor(task: Task, day: LocalDate, kind: AlertKind) : this(task.id, day, kind, task.minuteOfDay, task.title.hashCode())

        fun encode() = "$taskId|$day|${kind.name}|${minute ?: ""}|$titleHash"

        companion object {
            fun decode(s: String): Item? = runCatching {
                val (id, day, kind, minute, titleHash) = s.split("|")
                Item(id.toInt(), LocalDate.parse(day), AlertKind.valueOf(kind), minute.toIntOrNull(), titleHash.toInt())
            }.getOrNull()
        }
    }

    fun createChannels(ctx: Context) {
        fun channel(kind: AlertKind, name: String, about: String, importance: Int) =
            NotificationChannel(channelId(kind), name, importance).apply { description = about }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            channel(AlertKind.ON_TIME, "Tarefas na hora", "Quando chega o horário de uma tarefa", NotificationManager.IMPORTANCE_HIGH),
            channel(AlertKind.LATE, "Tarefas atrasadas", "Tarefas com horário ainda não concluídas", NotificationManager.IMPORTANCE_HIGH),
            channel(AlertKind.NUDGE, "Lembretes do dia", "Tarefas sem horário ainda pendentes", NotificationManager.IMPORTANCE_DEFAULT),
        ))
    }

    private fun channelId(kind: AlertKind) = when (kind) {
        AlertKind.ON_TIME -> "tarefas_na_hora"
        AlertKind.LATE -> "tarefas_atrasadas"
        AlertKind.NUDGE -> "tarefas_lembretes"
    }

    /** Mostra [alerts] juntos, tirando essas tarefas de notificações anteriores. */
    fun show(ctx: Context, store: TaskStore, alerts: List<TaskAlert>, now: Long) {
        createChannels(ctx)
        val id = (now / MINUTE_MS).toInt()
        val new = alerts.map { Item(it.task, it.day, it.kind) }
        val newIds = new.map { it.taskId }.toSet()
        var sameMinute = emptyList<Item>()
        for (sbn in active(ctx)) {
            val rest = items(sbn).filter { it.taskId !in newIds }
            if (sbn.id == id) sameMinute = rest else if (rest != items(sbn)) post(ctx, store, sbn.id, rest, now, silent = true)
        }
        post(ctx, store, id, sameMinute + new, now, silent = false)
    }

    /**
     * Tira das notificações o que foi concluído, excluído, desativado, mudou de horário ou é lembrete de
     * outro dia, e atualiza os nomes.
     * Devolve se ainda há algum lembrete na tela.
     */
    fun sync(ctx: Context, store: TaskStore, now: Long): Boolean {
        val notifications = active(ctx)
        if (notifications.isEmpty()) return false
        val plan = store.plan
        val done = store.done
        val today = TaskAlerts.dayOf(now)
        var hasNudge = false
        for (sbn in notifications) {
            val before = items(sbn)
            val valid = before.mapNotNull { item ->
                val task = plan.tasksOn(item.day).find { it.task.id == item.taskId }?.task
                val holds = task != null && item.taskId !in done.on(item.day) && item.minute == task.minuteOfDay &&
                    (item.kind != AlertKind.NUDGE || item.day == today)
                if (holds) Item(task!!, item.day, item.kind) else null
            }
            hasNudge = hasNudge || valid.any { it.kind == AlertKind.NUDGE }
            if (valid != before) post(ctx, store, sbn.id, valid, now, silent = true)
        }
        return hasNudge
    }

    fun endOfDay(day: LocalDate): Long = day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun active(ctx: Context): List<StatusBarNotification> =
        ctx.getSystemService(NotificationManager::class.java).activeNotifications.filter { it.tag == TAG }

    private fun items(sbn: StatusBarNotification): List<Item> =
        sbn.notification.extras.getStringArray(EXTRA_ITEMS).orEmpty().mapNotNull(Item::decode)

    // Sem a permissão de notificações o sistema ignora; a aba Tarefas mostra a pendência.
    private fun post(ctx: Context, store: TaskStore, id: Int, items: List<Item>, now: Long, silent: Boolean) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val plan = store.plan
        val planned = items.mapNotNull { item -> plan.find(item.taskId)?.let { item to it } }
        if (planned.isEmpty()) nm.cancel(TAG, id) else nm.notify(TAG, id, build(ctx, planned, now, silent))
    }

    private fun build(ctx: Context, items: List<Pair<Item, PlannedTask>>, now: Long, silent: Boolean): Notification {
        val today = TaskAlerts.dayOf(now)
        val day = items.minOf { it.first.day }
        val builder = NotificationCompat.Builder(ctx, channelId(items.maxOf { it.first.kind }))
            .setSmallIcon(R.drawable.ic_stat_task)
            .setColor(ctx.getColor(R.color.accent))
            .setAutoCancel(true)
            .setSilent(silent)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openIntent(ctx, day))
            .addExtras(Bundle().apply { putStringArray(EXTRA_ITEMS, items.map { it.first.encode() }.toTypedArray()) })
        val single = items.singleOrNull()
        if (single != null) {
            val (item, planned) = single
            val (schedule, task) = planned
            val whenText = task.timeText?.let { "Programada para $it${dateSuffix(item.day, today)}" } ?: "Ainda não concluída"
            val text = "$whenText · ${schedule.name}"
            builder.setContentTitle(if (item.kind == AlertKind.LATE) "Atrasada: ${task.title}" else task.title).setContentText(text)
            if (task.description.isNotEmpty()) builder.setStyle(NotificationCompat.BigTextStyle().bigText("$text\n${task.description}"))
            builder.addAction(0, "Concluir", doneIntent(ctx, item))
            return builder.build()
        }
        val lines = items.map { (item, planned) ->
            listOfNotNull(planned.task.timeText, planned.task.title).joinToString(" ") +
                (if (item.kind == AlertKind.LATE) " (atrasada${dateSuffix(item.day, today)})" else "")
        }
        builder.setContentTitle("${items.size} tarefas pendentes")
            .setContentText(items.joinToString(", ") { it.second.task.title })
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n") { "• $it" }))
        items.take(MAX_ACTIONS).forEach { (item, planned) -> builder.addAction(0, "✓ ${planned.task.title}", doneIntent(ctx, item)) }
        return builder.build()
    }

    /** Atraso que passou da meia-noite: deixa claro a que dia se refere. */
    private fun dateSuffix(day: LocalDate, today: LocalDate) = if (day == today) "" else " de ${day.format(Alarm.DATE)}"

    /** A URI distingue os PendingIntents (extras não contam na comparação). */
    private fun doneIntent(ctx: Context, item: Item): PendingIntent = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, TaskReceiver::class.java).setAction(ACTION_DONE).setData(Uri.parse("tarefa:${item.day}/${item.taskId}"))
            .putExtra(EXTRA_TASK_ID, item.taskId).putExtra(EXTRA_DAY, item.day.toString()),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openIntent(ctx: Context, day: LocalDate): PendingIntent = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).setData(Uri.parse("dia:$day")).putExtra(EXTRA_DAY, day.toString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
