package br.com.despertador

import org.json.JSONArray
import org.json.JSONObject

/** Quando e quanto avisar. Padrão no cronograma, podendo ser trocado em cada tarefa. */
data class AlertRules(
    /** Avisar no próprio horário da tarefa. */
    val onTime: Boolean = true,
    /** Minutos depois do horário até o primeiro aviso de atraso. */
    val lateAfterMin: Int = 15,
    /** Minutos entre um aviso de atraso e o seguinte. */
    val lateEveryMin: Int = 30,
    /** Quantos avisos de atraso por tarefa; 0 desliga. */
    val lateCount: Int = 3,
    /** Horários (minuto do dia) dos lembretes das tarefas sem horário. */
    val nudges: List<Int> = listOf(9 * 60, 14 * 60, 20 * 60),
) {
    fun withNudge(minute: Int) = copy(nudges = (nudges + minute).distinct().sorted())
    fun withoutNudge(minute: Int) = copy(nudges = nudges - minute)

    /** Resumo para a tela, conforme o tipo da tarefa. */
    fun describe(timed: Boolean): String {
        if (!timed) return if (nudges.isEmpty()) "Sem lembretes" else "Lembretes: " + nudges.joinToString(", ", transform = ::formatMinute)
        val late = when (lateCount) {
            0 -> null
            1 -> "1 aviso após $lateAfterMin min"
            else -> "após $lateAfterMin min, até $lateCount avisos a cada $lateEveryMin min"
        }
        return listOfNotNull("Na hora".takeIf { onTime }, late).joinToString(" · ").ifEmpty { "Sem avisos" }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("onTime", onTime)
        .put("lateAfterMin", lateAfterMin)
        .put("lateEveryMin", lateEveryMin)
        .put("lateCount", lateCount)
        .put("nudges", JSONArray(nudges))

    companion object {
        // Limites: o último aviso de atraso cai sempre menos de 24 h depois do horário (ver TaskAlerts).
        val LATE_AFTER_OPTIONS = listOf(5, 10, 15, 20, 30, 45, 60, 90, 120)
        val LATE_EVERY_OPTIONS = LATE_AFTER_OPTIONS
        val LATE_COUNT_OPTIONS = (0..10).toList()

        fun fromJson(o: JSONObject?): AlertRules {
            val d = AlertRules()
            if (o == null) return d
            val arr = o.optJSONArray("nudges")
            return AlertRules(
                onTime = o.optBoolean("onTime", d.onTime),
                lateAfterMin = o.optInt("lateAfterMin", d.lateAfterMin)
                    .coerceIn(LATE_AFTER_OPTIONS.first(), LATE_AFTER_OPTIONS.last()),
                lateEveryMin = o.optInt("lateEveryMin", d.lateEveryMin)
                    .coerceIn(LATE_EVERY_OPTIONS.first(), LATE_EVERY_OPTIONS.last()),
                lateCount = o.optInt("lateCount", d.lateCount)
                    .coerceIn(LATE_COUNT_OPTIONS.first(), LATE_COUNT_OPTIONS.last()),
                nudges = if (arr == null) d.nudges else
                    (0 until arr.length()).map { arr.optInt(it, -1) }.filter { it in MINUTES_OF_DAY }.distinct().sorted(),
            )
        }
    }
}

val MINUTES_OF_DAY = 0 until 24 * 60

fun formatMinute(minuteOfDay: Int): String = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

/** Parte do dia de um horário: "Madrugada", "Manhã", "Tarde" ou "Noite". */
fun partOfDay(minuteOfDay: Int): String = when (minuteOfDay / 60) {
    in 0..4 -> "Madrugada"
    in 5..11 -> "Manhã"
    in 12..17 -> "Tarde"
    else -> "Noite"
}
