package br.com.despertador

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Como o alarme se repete. */
enum class Repeat {
    /** Nos dias da semana marcados, sem data de fim. */
    WEEKLY,

    /** Uma única vez, numa data específica. */
    ONCE,

    /** Nos dias da semana marcados, entre [Alarm.start] e [Alarm.end] (inclusive). */
    RANGE,
}

/** Um alarme configurado pelo usuário. Sem dependências do Android (só org.json). */
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val repeat: Repeat = Repeat.WEEKLY,
    val days: Set<DayOfWeek> = ALL_DAYS,
    val date: LocalDate? = null,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
    val label: String = "",
    val enabled: Boolean = true,
) {
    val isValid: Boolean
        get() = hour in 0..23 && minute in 0..59 && when (repeat) {
            Repeat.ONCE -> date != null
            Repeat.WEEKLY -> days.isNotEmpty()
            Repeat.RANGE -> start != null && end != null && !end.isBefore(start) && days.isNotEmpty()
        }

    /** O alarme toca no dia [day]? */
    fun matches(day: LocalDate): Boolean = when (repeat) {
        Repeat.ONCE -> day == date
        Repeat.WEEKLY -> day.dayOfWeek in days
        Repeat.RANGE -> start != null && end != null && !day.isBefore(start) && !day.isAfter(end) && day.dayOfWeek in days
    }

    /**
     * Próximo disparo (epoch ms) estritamente depois de [nowMillis]; null se não houver mais
     * (data única que já passou, período encerrado). Não olha [enabled].
     */
    fun nextTrigger(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (!isValid) return null
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val today = now.toLocalDate()
        val (first, last) = when (repeat) {
            Repeat.ONCE -> date!! to date
            Repeat.WEEKLY -> today to today.plusDays(7)
            Repeat.RANGE -> maxOf(start!!, today) to end!!
        }
        var day = maxOf(first, today)
        while (!day.isAfter(last)) {
            if (matches(day)) {
                val t = day.atTime(hour, minute).atZone(zone)
                if (t.isAfter(now)) return t.toInstant().toEpochMilli()
            }
            day = day.plusDays(1)
        }
        return null
    }

    val timeText: String get() = "%02d:%02d".format(hour, minute)

    /** Descrição curta da repetição, ex.: "Seg a sex", "Em 25/12/2026", "De 01/12 a 20/12/2026 · Todos os dias". */
    fun describe(): String = when (repeat) {
        Repeat.ONCE -> "Em ${date?.format(DATE) ?: "?"}"
        Repeat.WEEKLY -> describeDays(days)
        Repeat.RANGE -> {
            val from = start?.let { if (it.year == end?.year) it.format(SHORT_DATE) else it.format(DATE) } ?: "?"
            "De $from a ${end?.format(DATE) ?: "?"} · ${describeDays(days)}"
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("hour", hour)
        put("minute", minute)
        put("repeat", repeat.name)
        put("days", JSONArray(days.map { it.value }.sorted()))
        date?.let { put("date", it.toString()) }
        start?.let { put("start", it.toString()) }
        end?.let { put("end", it.toString()) }
        put("label", label)
        put("enabled", enabled)
    }

    companion object {
        val ALL_DAYS: Set<DayOfWeek> = DayOfWeek.values().toSet()
        val WEEKDAYS: Set<DayOfWeek> = ALL_DAYS - setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        val WEEKEND: Set<DayOfWeek> = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")

        private val SHORT_NAMES = listOf("Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom")

        /** Abreviação em português (Seg … Dom). */
        fun shortName(d: DayOfWeek): String = SHORT_NAMES[d.value - 1]

        fun describeDays(days: Set<DayOfWeek>): String = when (days) {
            ALL_DAYS -> "Todos os dias"
            WEEKDAYS -> "Seg a sex"
            WEEKEND -> "Fins de semana"
            else -> days.sorted().joinToString(", ") { shortName(it) }
        }

        fun fromJson(o: JSONObject): Alarm? = runCatching {
            val daysArr = o.optJSONArray("days")
            val days = if (daysArr == null) ALL_DAYS else
                (0 until daysArr.length()).map { DayOfWeek.of(daysArr.getInt(it)) }.toSet()
            Alarm(
                id = o.getInt("id"),
                hour = o.getInt("hour"),
                minute = o.getInt("minute"),
                repeat = Repeat.valueOf(o.optString("repeat", Repeat.WEEKLY.name)),
                days = days,
                date = o.optString("date").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                start = o.optString("start").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                end = o.optString("end").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                label = o.optString("label", ""),
                enabled = o.optBoolean("enabled", true),
            )
        }.getOrNull()

        fun listToJson(alarms: List<Alarm>): String = JSONArray(alarms.map { it.toJson() }).toString()

        fun listFromJson(text: String?): List<Alarm> {
            if (text.isNullOrBlank()) return emptyList()
            val arr = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::fromJson) }
        }

        /** O alarme ativo que toca primeiro depois de [nowMillis], com o horário do disparo. */
        fun next(alarms: List<Alarm>, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Pair<Alarm, Long>? =
            alarms.asSequence()
                .filter { it.enabled }
                .mapNotNull { a -> a.nextTrigger(nowMillis, zone)?.let { a to it } }
                .minByOrNull { it.second }

        /** Ordem da lista: horário do dia, depois id. */
        val DISPLAY_ORDER: Comparator<Alarm> = compareBy<Alarm>({ it.hour }, { it.minute }, { it.id })
    }
}
