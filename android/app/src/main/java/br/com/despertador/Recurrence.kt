package br.com.despertador

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Em que dias algo (alarme ou cronograma) acontece. Sem dependências do Android (só org.json). */
data class Recurrence(
    val repeat: Repeat = Repeat.WEEKLY,
    val days: Set<DayOfWeek> = Alarm.ALL_DAYS,
    val date: LocalDate? = null,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
) {
    val isValid: Boolean
        get() = when (repeat) {
            Repeat.ONCE -> date != null
            Repeat.WEEKLY -> days.isNotEmpty()
            Repeat.RANGE -> start != null && end != null && !end.isBefore(start) && days.isNotEmpty()
        }

    fun matches(day: LocalDate): Boolean = when (repeat) {
        Repeat.ONCE -> day == date
        Repeat.WEEKLY -> day.dayOfWeek in days
        Repeat.RANGE -> start != null && end != null && !day.isBefore(start) && !day.isAfter(end) && day.dayOfWeek in days
    }

    /** Primeiro dia válido em [from] ou depois; null se não houver mais. */
    fun nextDay(from: LocalDate): LocalDate? {
        if (!isValid) return null
        val first = when (repeat) {
            Repeat.ONCE -> return date?.takeIf { !it.isBefore(from) }
            Repeat.WEEKLY -> from
            Repeat.RANGE -> maxOf(start!!, from)
        }
        return (0L until DAYS_IN_WEEK).map(first::plusDays).firstOrNull(::matches)
    }

    /** Ex.: "Seg a sex", "Em 25/12/2026", "De 01/12 a 20/12/2026 · Todos os dias". */
    fun describe(): String = when (repeat) {
        Repeat.ONCE -> "Em ${date?.format(Alarm.DATE) ?: "?"}"
        Repeat.WEEKLY -> Alarm.describeDays(days)
        Repeat.RANGE -> {
            val from = start?.let { if (it.year == end?.year) it.format(SHORT_DATE) else it.format(Alarm.DATE) } ?: "?"
            "De $from a ${end?.format(Alarm.DATE) ?: "?"} · ${Alarm.describeDays(days)}"
        }
    }

    /** Grava os campos direto em [o] (formato usado pelos alarmes desde a versão 1). */
    fun writeTo(o: JSONObject) {
        o.put("repeat", repeat.name)
        o.put("days", JSONArray(days.map { it.value }.sorted()))
        date?.let { o.put("date", it.toString()) }
        start?.let { o.put("start", it.toString()) }
        end?.let { o.put("end", it.toString()) }
    }

    companion object {
        private const val DAYS_IN_WEEK = 7L
        private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")

        /** Lança exceção se os campos forem inválidos; quem chama descarta o item. */
        fun readFrom(o: JSONObject): Recurrence {
            val arr = o.optJSONArray("days")
            fun date(name: String) = o.optString(name).takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
            return Recurrence(
                repeat = Repeat.valueOf(o.optString("repeat", Repeat.WEEKLY.name)),
                days = if (arr == null) Alarm.ALL_DAYS else (0 until arr.length()).map { DayOfWeek.of(arr.getInt(it)) }.toSet(),
                date = date("date"),
                start = date("start"),
                end = date("end"),
            )
        }
    }
}
