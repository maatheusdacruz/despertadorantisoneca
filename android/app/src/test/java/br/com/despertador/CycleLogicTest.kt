package br.com.despertador

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CycleLogicTest {
    @Test fun `alarme normal sempre agenda verificacao`() {
        assertTrue(CycleLogic.needsVerificationAfterDismiss(RingMode.ALARM, escalated = true))
    }

    @Test fun `verificacao cumprida no prazo encerra o ciclo`() {
        assertFalse(CycleLogic.needsVerificationAfterDismiss(RingMode.VERIFY, escalated = false))
    }

    @Test fun `verificacao estourada agenda nova verificacao`() {
        assertTrue(CycleLogic.needsVerificationAfterDismiss(RingMode.VERIFY, escalated = true))
    }

    @Test fun `plano B apos 30 falhas ou sem pareamento`() {
        assertFalse(CycleLogic.shouldOfferPlanB(29, paired = true))
        assertTrue(CycleLogic.shouldOfferPlanB(30, paired = true))
        assertTrue(CycleLogic.shouldOfferPlanB(0, paired = false))
    }
}
