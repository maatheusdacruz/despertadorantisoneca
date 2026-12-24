package br.com.despertador

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Cronograma: conjunto de tarefas com dias e avisos padrão, que cada tarefa pode trocar. */
data class Schedule(
    val id: Int,
    val name: String,
    val recurrence: Recurrence = Recurrence(),
    val tasks: List<Task> = emptyList(),
    val rules: AlertRules = AlertRules(),
    val enabled: Boolean = true,
    /** Dia da última reativação: tarefas de dias anteriores não geram avisos. */
    val alertsSince: LocalDate? = null,
) {
    val orderedTasks: List<Task> get() = tasks.sortedWith(Task.DISPLAY_ORDER)

    fun rulesFor(task: Task): AlertRules = task.rules ?: rules

    fun toggled(on: Boolean, today: LocalDate) = copy(enabled = on, alertsSince = if (on) today else alertsSince)

    /** Insere ou substitui (pelo id). */
    fun withTask(task: Task) = copy(
        tasks = if (tasks.any { it.id == task.id }) tasks.map { if (it.id == task.id) task else it } else tasks + task,
    )

    fun withoutTask(taskId: Int) = copy(tasks = tasks.filterNot { it.id == taskId })

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("enabled", enabled)
        .put("tasks", JSONArray(tasks.map { it.toJson() }))
        .put("rules", rules.toJson())
        .also(recurrence::writeTo)
        .apply { alertsSince?.let { put("alertsSince", it.toString()) } }

    companion object {
        fun fromJson(o: JSONObject): Schedule? = runCatching {
            val arr = o.optJSONArray("tasks") ?: JSONArray()
            Schedule(
                id = o.getInt("id"),
                name = o.getString("name"),
                recurrence = Recurrence.readFrom(o),
                tasks = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(Task::fromJson) },
                rules = AlertRules.fromJson(o.optJSONObject("rules")),
                enabled = o.optBoolean("enabled", true),
                alertsSince = o.optString("alertsSince").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
            )
        }.getOrNull()

        fun listToJson(list: List<Schedule>): String = JSONArray(list.map { it.toJson() }).toString()

        fun listFromJson(text: String?): List<Schedule> = parseList(text, ::fromJson)
    }
}

/** Feriado, folga ou viagem: de [start] a [end] (inclusive) as tarefas repetidas não valem. */
data class DayOff(val id: Int, val name: String, val start: LocalDate, val end: LocalDate = start) {
    operator fun contains(day: LocalDate): Boolean = !day.isBefore(start) && !day.isAfter(end)

    fun describe(): String = if (start == end) start.format(Alarm.DATE) else "${start.format(Alarm.DATE)} a ${end.format(Alarm.DATE)}"

    companion object {
        fun listToJson(list: List<DayOff>): String = JSONArray(list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("start", it.start.toString()).put("end", it.end.toString())
        }).toString()

        fun listFromJson(text: String?): List<DayOff> = parseList(text) { o ->
            runCatching {
                DayOff(o.getInt("id"), o.getString("name"), LocalDate.parse(o.getString("start")), LocalDate.parse(o.getString("end")))
            }.getOrNull()?.takeIf { !it.end.isBefore(it.start) }
        }
    }
}

/** Uma tarefa e o cronograma a que pertence. */
data class PlannedTask(val schedule: Schedule, val task: Task)

/** Tudo que define o que fazer em cada dia. */
data class Plan(val schedules: List<Schedule> = emptyList(), val daysOff: List<DayOff> = emptyList()) {
    fun dayOff(day: LocalDate): DayOff? = daysOff.firstOrNull { day in it }

    /** Tarefas de [day], com horário primeiro. Cronogramas desativados não contam. */
    fun tasksOn(day: LocalDate): List<PlannedTask> {
        val off = dayOff(day) != null
        return schedules.filter { it.enabled }.flatMap { s ->
            s.tasks.filter { it.occursOn(day, s.recurrence, off) }.map { PlannedTask(s, it) }
        }.sortedWith(compareBy(Task.DISPLAY_ORDER) { it.task })
    }

    fun find(taskId: Int): PlannedTask? =
        schedules.firstNotNullOfOrNull { s -> s.tasks.find { it.id == taskId }?.let { PlannedTask(s, it) } }

    /** Dia a partir do qual nada muda além da repetição semanal: basta procurar até ele. */
    fun horizon(today: LocalDate): LocalDate {
        val recurrences = schedules.map { it.recurrence } + schedules.flatMap { s -> s.tasks.map { it.recurrence } }
        val dates = recurrences.flatMap { listOfNotNull(it.date, it.start) } +
            schedules.flatMap { s -> listOfNotNull(s.alertsSince) + s.tasks.flatMap { it.dates + it.skips + listOfNotNull(it.since) } } +
            daysOff.map { it.end }
        return maxOf(today, dates.maxOrNull() ?: today).plusDays(DAYS_IN_WEEK + 1)
    }

    private companion object {
        const val DAYS_IN_WEEK = 7L
    }
}

/** Lê uma lista gravada em JSON, descartando só os itens inválidos. */
private fun <T : Any> parseList(text: String?, parse: (JSONObject) -> T?): List<T> {
    val arr = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(parse) }
}
