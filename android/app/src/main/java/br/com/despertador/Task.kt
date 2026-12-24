package br.com.despertador

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** De onde vêm os dias de uma tarefa. */
enum class DayMode {
    /** Os mesmos dias do cronograma. */
    SCHEDULE,

    /** Repetição própria ([Task.recurrence]). */
    OWN,

    /** Só nas datas de [Task.dates]. */
    DATES,
}

/** Tarefa de um cronograma. [minuteOfDay] null = sem horário (pode ser feita a qualquer momento do dia). */
data class Task(
    val id: Int,
    val title: String,
    val minuteOfDay: Int? = null,
    /** Dia em que foi criada: não existe (nem atrasa) nos dias anteriores. */
    val since: LocalDate? = null,
    val description: String = "",
    val dayMode: DayMode = DayMode.SCHEDULE,
    /** Usada só em [DayMode.OWN]. */
    val recurrence: Recurrence = Recurrence(),
    /** Datas marcadas uma a uma; somam-se à repetição e valem mesmo em feriados e folgas. */
    val dates: Set<LocalDate> = emptySet(),
    /** Datas em que não deve ser feita, mesmo que a repetição diga que sim. */
    val skips: Set<LocalDate> = emptySet(),
    /** Fazer também em feriados e folgas. */
    val onDaysOff: Boolean = false,
    /** Avisos próprios; null usa o padrão do cronograma. */
    val rules: AlertRules? = null,
) {
    val timeText: String? get() = minuteOfDay?.let(::formatMinute)

    /** Pular não apaga a data de [dates]: ao desfazer o pulo, ela volta a valer. */
    fun withDate(day: LocalDate) = copy(dates = dates + day, skips = skips - day)
    fun withoutDate(day: LocalDate) = copy(dates = dates - day)
    fun withSkip(day: LocalDate) = copy(skips = skips + day)
    fun withoutSkip(day: LocalDate) = copy(skips = skips - day)

    /** A tarefa deve ser feita em [day]? [schedule] é a repetição do cronograma; [dayOff], se o dia é restrito. */
    fun occursOn(day: LocalDate, schedule: Recurrence, dayOff: Boolean): Boolean {
        val repetition = when (dayMode) {
            DayMode.SCHEDULE -> schedule
            DayMode.OWN -> recurrence
            DayMode.DATES -> null
        }
        return when {
            since != null && day.isBefore(since) -> false
            day in skips -> false
            day in dates -> true
            repetition == null || !repetition.isValid || !repetition.matches(day) -> false
            // Data única é escolha explícita: vale mesmo em dia restrito.
            else -> !dayOff || onDaysOff || repetition.repeat == Repeat.ONCE
        }
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title).put("description", description)
        .put("dayMode", dayMode.name).put("onDaysOff", onDaysOff)
        .put("recurrence", JSONObject().also(recurrence::writeTo))
        .put("dates", datesToJson(dates)).put("skips", datesToJson(skips))
        .apply {
            minuteOfDay?.let { put("minute", it) }
            since?.let { put("since", it.toString()) }
            rules?.let { put("rules", it.toJson()) }
        }

    companion object {
        /** Com horário primeiro (em ordem), depois as sem horário na ordem de criação. */
        val DISPLAY_ORDER: Comparator<Task> = compareBy({ it.minuteOfDay ?: Int.MAX_VALUE }, { it.id })

        /** Aceita também o formato da versão 2.0 (só id, título, horário e "since"). */
        fun fromJson(o: JSONObject): Task? = runCatching {
            Task(
                id = o.getInt("id"),
                title = o.getString("title"),
                minuteOfDay = if (o.has("minute")) o.getInt("minute") else null,
                since = o.optString("since").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                description = o.optString("description"),
                dayMode = DayMode.valueOf(o.optString("dayMode", DayMode.SCHEDULE.name)),
                recurrence = o.optJSONObject("recurrence")?.let(Recurrence::readFrom) ?: Recurrence(),
                dates = datesFromJson(o.optJSONArray("dates")),
                skips = datesFromJson(o.optJSONArray("skips")),
                onDaysOff = o.optBoolean("onDaysOff", false),
                rules = o.optJSONObject("rules")?.let(AlertRules::fromJson),
            )
        }.getOrNull()?.takeIf { it.minuteOfDay == null || it.minuteOfDay in MINUTES_OF_DAY }

        private fun datesToJson(dates: Set<LocalDate>) = JSONArray(dates.sorted().map { it.toString() })

        private fun datesFromJson(arr: JSONArray?): Set<LocalDate> =
            if (arr == null) emptySet() else (0 until arr.length()).map { LocalDate.parse(arr.getString(it)) }.toSet()
    }
}
