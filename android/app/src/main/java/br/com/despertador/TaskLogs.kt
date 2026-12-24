package br.com.despertador

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Tarefas concluídas em cada dia (ids de tarefa são únicos entre todos os cronogramas). */
data class DoneLog(private val byDay: Map<LocalDate, Set<Int>> = emptyMap()) {
    fun on(day: LocalDate): Set<Int> = byDay[day].orEmpty()

    fun with(day: LocalDate, taskId: Int, done: Boolean): DoneLog {
        val ids = if (done) on(day) + taskId else on(day) - taskId
        return DoneLog(if (ids.isEmpty()) byDay - day else byDay + (day to ids))
    }

    fun since(day: LocalDate) = DoneLog(byDay.filterKeys { !it.isBefore(day) })

    fun toJson(): String = JSONObject().apply {
        byDay.forEach { (day, ids) -> put(day.toString(), JSONArray(ids.sorted())) }
    }.toString()

    companion object {
        fun fromJson(text: String?): DoneLog {
            val o = text?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return DoneLog()
            val entries = o.keys().asSequence().mapNotNull { key ->
                runCatching {
                    val arr = o.getJSONArray(key)
                    LocalDate.parse(key) to (0 until arr.length()).map(arr::getInt).toSet()
                }.getOrNull()
            }
            return DoneLog(entries.toMap())
        }
    }
}

/**
 * Tempo gasto numa tarefa num dia: do primeiro início ([startedAt]) ao último fim ([endedAt]), com pausas.
 * Todos os instantes em epoch ms.
 */
data class TaskTime(val startedAt: Long, val endedAt: Long? = null, val accumulatedMs: Long = 0, val runningSince: Long? = null) {
    val isRunning: Boolean get() = runningSince != null

    fun total(now: Long): Long = accumulatedMs + (runningSince?.let { (now - it).coerceAtLeast(0) } ?: 0)

    fun resumed(now: Long): TaskTime = if (isRunning) this else copy(endedAt = null, runningSince = now)

    fun stopped(now: Long): TaskTime = if (!isRunning) this else copy(endedAt = now, accumulatedMs = total(now), runningSince = null)

    companion object {
        fun started(now: Long) = TaskTime(startedAt = now, runningSince = now)
    }
}

/** Cronometragens por dia e tarefa. */
data class TimeLog(private val entries: Map<Pair<LocalDate, Int>, TaskTime> = emptyMap()) {
    fun of(day: LocalDate, taskId: Int): TaskTime? = entries[day to taskId]

    fun running(): List<Pair<LocalDate, Int>> = entries.filterValues { it.isRunning }.keys.toList()

    fun start(day: LocalDate, taskId: Int, now: Long) =
        TimeLog(entries + ((day to taskId) to (of(day, taskId)?.resumed(now) ?: TaskTime.started(now))))

    fun stop(day: LocalDate, taskId: Int, now: Long): TimeLog =
        of(day, taskId)?.let { TimeLog(entries + ((day to taskId) to it.stopped(now))) } ?: this

    fun clear(day: LocalDate, taskId: Int) = TimeLog(entries - (day to taskId))

    fun since(day: LocalDate) = TimeLog(entries.filterKeys { !it.first.isBefore(day) })

    fun toJson(): String = JSONArray(entries.map { (key, t) ->
        JSONObject().put("day", key.first.toString()).put("task", key.second)
            .put("startedAt", t.startedAt).put("accumulatedMs", t.accumulatedMs)
            .apply { t.endedAt?.let { put("endedAt", it) }; t.runningSince?.let { put("runningSince", it) } }
    }).toString()

    companion object {
        fun fromJson(text: String?): TimeLog {
            val arr = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return TimeLog()
            fun JSONObject.longOrNull(name: String) = if (has(name)) getLong(name) else null
            return TimeLog((0 until arr.length()).mapNotNull { i ->
                runCatching {
                    val o = arr.getJSONObject(i)
                    (LocalDate.parse(o.getString("day")) to o.getInt("task")) to
                        TaskTime(o.getLong("startedAt"), o.longOrNull("endedAt"), o.getLong("accumulatedMs"), o.longOrNull("runningSince"))
                }.getOrNull()
            }.toMap())
        }
    }
}

/** "45 s", "12 min" ou "1 h 05 min". */
fun formatDuration(ms: Long): String {
    val seconds = ms / 1000
    val minutes = seconds / 60
    return when {
        minutes == 0L -> "$seconds s"
        minutes < 60 -> "$minutes min"
        else -> "%d h %02d min".format(minutes / 60, minutes % 60)
    }
}
