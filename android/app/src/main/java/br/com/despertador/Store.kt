package br.com.despertador

import android.content.Context

/** Estado persistido (sobrevive a reinício do app e do celular). */
class Store(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("despertador", Context.MODE_PRIVATE)

    /** Alarmes configurados. Na primeira leitura migra o alarme diário único da versão antiga. */
    var alarms: List<Alarm>
        get() {
            migrateLegacyAlarm()
            return Alarm.listFromJson(sp.getString("alarms", null))
        }
        set(v) = put { putString("alarms", Alarm.listToJson(v)) }

    /** Insere ou substitui (pelo id). Um alarme novo deve vir com id de [newAlarmId]. */
    fun saveAlarm(alarm: Alarm) {
        val list = alarms.toMutableList()
        val i = list.indexOfFirst { it.id == alarm.id }
        if (i >= 0) list[i] = alarm else list.add(alarm)
        alarms = list
    }

    fun deleteAlarm(id: Int) {
        alarms = alarms.filterNot { it.id == id }
    }

    fun newAlarmId(): Int {
        val next = maxOf(sp.getInt("nextAlarmId", 1), (alarms.maxOfOrNull { it.id } ?: 0) + 1)
        put { putInt("nextAlarmId", next + 1) }
        return next
    }

    private fun migrateLegacyAlarm() {
        if (sp.contains("alarms")) return
        val hour = sp.getInt("hour", -1)
        val list = if (hour in 0..23) listOf(Alarm(id = 1, hour = hour, minute = sp.getInt("minute", 0))) else emptyList()
        put {
            putString("alarms", Alarm.listToJson(list))
            remove("hour")
            remove("minute")
        }
    }

    // ------------------------------------------------------------- ajustes
    /** Minutos entre desligar o alarme e a verificação. */
    var verifyDelayMin: Int
        get() = sp.getInt("verifyDelayMin", Config.VERIFY_DELAY_MIN.toInt())
        set(v) = put { putInt("verifyDelayMin", v) }

    /** Prazo (minutos) para repetir o ritual durante a verificação. */
    var verifyWindowMin: Int
        get() = sp.getInt("verifyWindowMin", Config.VERIFY_WINDOW_MIN.toInt())
        set(v) = put { putInt("verifyWindowMin", v) }

    /** Volume do stream de alarme na verificação, em % do máximo. */
    var verifyVolumePct: Int
        get() = sp.getInt("verifyVolumePct", (Config.VERIFY_VOLUME_FRACTION * 100).toInt())
        set(v) = put { putInt("verifyVolumePct", v) }

    /** Contas seguidas, sem erro, para desligar pelo plano B. */
    var mathCount: Int
        get() = sp.getInt("mathCount", Config.MATH_COUNT)
        set(v) = put { putInt("mathCount", v) }

    fun resetSettings() = put {
        remove("verifyDelayMin"); remove("verifyWindowMin"); remove("verifyVolumePct"); remove("mathCount")
    }

    var host: String?
        get() = sp.getString("host", null)
        set(v) = put { putString("host", v) }
    var key: String?
        get() = sp.getString("key", null)
        set(v) = put { putString("key", v) }
    val isPaired: Boolean get() = host != null && key != null

    /** Não nulo enquanto o alarme/verificação está tocando. */
    var ringMode: RingMode?
        get() = sp.getString("ringMode", null)?.let { runCatching { RingMode.valueOf(it) }.getOrNull() }
        set(v) = put { putString("ringMode", v?.name) }

    /** Verificação já escalou ao volume máximo (prazo estourado). */
    var escalated: Boolean
        get() = sp.getBoolean("escalated", false)
        set(v) = put { putBoolean("escalated", v) }

    /** Fim do prazo da verificação que está tocando (epoch ms). */
    var verifyDeadline: Long
        get() = sp.getLong("verifyDeadline", 0)
        set(v) = put { putLong("verifyDeadline", v) }

    /** Horário (epoch ms) da verificação pendente; 0 se não houver. */
    var verifyAt: Long
        get() = sp.getLong("verifyAt", 0)
        set(v) = put { putLong("verifyAt", v) }

    fun savePairing(p: Pairing) {
        put { putString("host", p.host); putString("key", p.key) }
    }

    fun clearPairing() = put { remove("host"); remove("key") }

    // commit() síncrono: o estado precisa estar em disco antes de um possível reinício.
    private inline fun put(block: android.content.SharedPreferences.Editor.() -> Unit) {
        sp.edit().apply(block).commit()
    }
}
