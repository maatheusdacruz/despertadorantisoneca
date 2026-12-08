package br.com.despertador

enum class RingMode {
    ALARM, VERIFY;

    companion object {
        fun fromName(name: String?): RingMode? = name?.let { n -> values().firstOrNull { it.name == n } }
    }
}

/** Regras do ciclo alarme → verificação, sem dependências do Android. */
object CycleLogic {
    /**
     * Ao desligar: o alarme normal sempre agenda verificação; a verificação cumprida no prazo
     * (sem ter escalado ao volume máximo) encerra o ciclo; se escalou, agenda nova verificação.
     */
    fun needsVerificationAfterDismiss(mode: RingMode, escalated: Boolean): Boolean =
        mode == RingMode.ALARM || escalated

    fun shouldOfferPlanB(consecutiveFailures: Int, paired: Boolean): Boolean =
        !paired || consecutiveFailures >= Config.FAILS_BEFORE_PLAN_B
}
