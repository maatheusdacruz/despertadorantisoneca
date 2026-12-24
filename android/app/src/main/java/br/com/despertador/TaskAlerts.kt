package br.com.despertador

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class AlertKind {
    /** Lembrete de tarefa sem horário ainda pendente. */
    NUDGE,

    /** No horário da tarefa. */
    ON_TIME,

    /** Passou do horário e a tarefa não foi concluída. */
    LATE,
}

/** Um aviso a mostrar em [at] (epoch ms), referente à tarefa do dia [day]. */
data class TaskAlert(val at: Long, val kind: AlertKind, val day: LocalDate, val task: Task)

/** Calcula os avisos das tarefas. Sem dependências do Android. */
object TaskAlerts {
    private const val MINUTE_MS = 60_000L
    private const val DAY_MS = 24 * 60 * MINUTE_MS

    /** Avisos do dia [day], só das tarefas ainda não concluídas. Os de atraso podem passar da meia-noite. */
    fun forDay(plan: Plan, day: LocalDate, done: Set<Int>, zone: ZoneId): List<TaskAlert> {
        fun millis(minute: Int) = day.atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli()
        return plan.tasksOn(day)
            .filter { (s, t) -> t.id !in done && s.alertsSince?.let(day::isBefore) != true }
            .flatMap { (schedule, task) ->
                val rules = schedule.rulesFor(task)
                val at = task.minuteOfDay?.let(::millis)
                    ?: return@flatMap rules.nudges.map { TaskAlert(millis(it), AlertKind.NUDGE, day, task) }
                val onTime = if (rules.onTime) listOf(TaskAlert(at, AlertKind.ON_TIME, day, task)) else emptyList()
                onTime + (0 until rules.lateCount).map { i ->
                    TaskAlert(at + (rules.lateAfterMin + i * rules.lateEveryMin) * MINUTE_MS, AlertKind.LATE, day, task)
                }
            }
    }

    /** Horário do próximo aviso estritamente depois de [after]; null se não houver. */
    fun nextAt(plan: Plan, done: DoneLog, after: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val today = dayOf(after, zone)
        var found: Long? = null
        for (day in days(today.minusDays(1), plan.horizon(today))) {
            val onDay = forDay(plan, day, done.on(day), zone).map { it.at }.filter { it > after }.minOrNull()
            // Um atraso que cruza a meia-noite pode vir depois do primeiro aviso do dia seguinte: olha um dia a mais.
            if (found != null) return minOf(found, onDay ?: found)
            found = onDay
        }
        return found
    }

    /**
     * Avisos vencidos em ([after], [now]]. Se vários da mesma tarefa venceram (celular desligado, por
     * exemplo), fica só o mais recente. Lembretes de dias anteriores e avisos com mais de 24 h são descartados.
     */
    fun due(plan: Plan, done: DoneLog, after: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<TaskAlert> {
        val from = maxOf(after, now - DAY_MS)
        val today = dayOf(now, zone)
        return days(dayOf(from, zone).minusDays(1), today)
            .flatMap { forDay(plan, it, done.on(it), zone) }
            .filter { it.at > from && it.at <= now && (it.kind != AlertKind.NUDGE || it.day == today) }
            .groupBy { it.task.id }
            .map { (_, alerts) -> alerts.maxBy { it.at } }
            .sortedBy { it.at }
    }

    fun dayOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    private fun days(first: LocalDate, last: LocalDate): Iterable<LocalDate> =
        generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.asIterable()
}
