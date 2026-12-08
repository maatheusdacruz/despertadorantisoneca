package br.com.despertador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmTest {
    private val sp = ZoneId.of("America/Sao_Paulo")

    /** 10/03/2026 é uma terça-feira. */
    private fun at(h: Int, m: Int, s: Int = 0, day: Int = 10, month: Int = 3) =
        ZonedDateTime.of(2026, month, day, h, m, s, 0, sp).toInstant().toEpochMilli()

    private fun d(day: Int, month: Int = 3) = LocalDate.of(2026, month, day)

    // ---------------------------------------------------------------- semanal
    @Test fun `todos os dias - hoje se ainda nao passou`() {
        assertEquals(at(7, 0), Alarm(1, 7, 0).nextTrigger(at(6, 0), sp))
    }

    @Test fun `todos os dias - amanha se ja passou ou e agora`() {
        val a = Alarm(1, 7, 0)
        assertEquals(at(7, 0, day = 11), a.nextTrigger(at(7, 0, 0), sp))
        assertEquals(at(7, 0, day = 11), a.nextTrigger(at(7, 0, 1), sp))
        assertEquals(at(7, 0, day = 11), a.nextTrigger(at(23, 59), sp))
    }

    @Test fun `semanal pula para o proximo dia marcado`() {
        val a = Alarm(1, 7, 0, days = setOf(MONDAY, FRIDAY))
        assertEquals(at(7, 0, day = 13), a.nextTrigger(at(8, 0), sp)) // ter -> sex
        assertEquals(at(7, 0, day = 16), a.nextTrigger(at(8, 0, day = 13), sp)) // sex -> seg
    }

    @Test fun `semanal so com o dia de hoje ja passado cai na semana seguinte`() {
        val a = Alarm(1, 7, 0, days = setOf(java.time.DayOfWeek.TUESDAY))
        assertEquals(at(7, 0, day = 17), a.nextTrigger(at(8, 0), sp))
    }

    @Test fun `semanal sem dias e invalido`() {
        val a = Alarm(1, 7, 0, days = emptySet())
        assertFalse(a.isValid)
        assertNull(a.nextTrigger(at(6, 0), sp))
    }

    // ----------------------------------------------------------- data única
    @Test fun `data unica toca so naquele dia`() {
        val a = Alarm(1, 9, 30, Repeat.ONCE, date = d(12))
        assertEquals(at(9, 30, day = 12), a.nextTrigger(at(8, 0), sp))
        assertEquals(at(9, 30, day = 12), a.nextTrigger(at(9, 29, day = 12), sp))
        assertNull(a.nextTrigger(at(9, 30, day = 12), sp))
        assertNull(a.nextTrigger(at(8, 0, day = 13), sp))
    }

    // ---------------------------------------------------------------- período
    @Test fun `periodo respeita inicio, fim e dias`() {
        val a = Alarm(1, 6, 0, Repeat.RANGE, days = setOf(MONDAY, WEDNESDAY, FRIDAY), start = d(16), end = d(20))
        assertEquals(at(6, 0, day = 16), a.nextTrigger(at(8, 0), sp)) // antes do início
        assertEquals(at(6, 0, day = 18), a.nextTrigger(at(6, 0, day = 16), sp))
        assertEquals(at(6, 0, day = 20), a.nextTrigger(at(7, 0, day = 18), sp))
        assertNull(a.nextTrigger(at(6, 0, day = 20), sp)) // acabou
    }

    @Test fun `periodo sem nenhum dia marcado dentro dele nao toca`() {
        val a = Alarm(1, 6, 0, Repeat.RANGE, days = setOf(SATURDAY), start = d(16), end = d(20))
        assertNull(a.nextTrigger(at(8, 0), sp))
    }

    @Test fun `periodo com fim antes do inicio e invalido`() {
        assertFalse(Alarm(1, 6, 0, Repeat.RANGE, start = d(20), end = d(16)).isValid)
        assertTrue(Alarm(1, 6, 0, Repeat.RANGE, start = d(16), end = d(16)).isValid)
    }

    // ------------------------------------------------------------ vários
    @Test fun `proximo entre varios ignora desativados e encerrados`() {
        val alarms = listOf(
            Alarm(1, 7, 0),
            Alarm(2, 6, 30, enabled = false),
            Alarm(3, 6, 45, Repeat.ONCE, date = d(9)), // já passou
            Alarm(4, 22, 0, Repeat.ONCE, date = d(10)),
        )
        val (a, t) = Alarm.next(alarms, at(8, 0), sp)!!
        assertEquals(4, a.id)
        assertEquals(at(22, 0), t)
        assertEquals(1, Alarm.next(alarms, at(23, 0), sp)!!.first.id)
        assertNull(Alarm.next(emptyList(), at(8, 0), sp))
    }

    @Test fun `ida e volta em json`() {
        val alarms = listOf(
            Alarm(1, 7, 0, label = "Trabalho", days = Alarm.WEEKDAYS),
            Alarm(2, 9, 15, Repeat.ONCE, date = d(12), enabled = false),
            Alarm(3, 5, 5, Repeat.RANGE, days = setOf(SATURDAY), start = d(1), end = d(30, 4)),
        )
        assertEquals(alarms, Alarm.listFromJson(Alarm.listToJson(alarms)))
        assertEquals(emptyList<Alarm>(), Alarm.listFromJson("lixo"))
        assertEquals(emptyList<Alarm>(), Alarm.listFromJson(null))
    }

    @Test fun `descricoes`() {
        assertEquals("Todos os dias", Alarm(1, 7, 0).describe())
        assertEquals("Seg a sex", Alarm(1, 7, 0, days = Alarm.WEEKDAYS).describe())
        assertEquals("Seg, Qua", Alarm(1, 7, 0, days = setOf(WEDNESDAY, MONDAY)).describe())
        assertEquals("Em 12/03/2026", Alarm(1, 7, 0, Repeat.ONCE, date = d(12)).describe())
        assertEquals("De 16/03 a 20/03/2026 · Fins de semana",
            Alarm(1, 7, 0, Repeat.RANGE, days = Alarm.WEEKEND, start = d(16), end = d(20)).describe())
    }

    // ------------------------------------------------------------------ rede
    @Test fun `mesma sub-rede`() {
        assertTrue(Protocol.sameSubnet("192.168.0.23", "192.168.0.10", 24))
        assertFalse(Protocol.sameSubnet("192.168.1.23", "192.168.0.10", 24))
        assertTrue(Protocol.sameSubnet("10.0.5.1", "10.0.9.200", 16))
        assertFalse(Protocol.sameSubnet("192.168.0.23", "pc.local", 24))
        assertEquals("192.168.0.10" to "8765", Protocol.splitHost("192.168.0.10:8765"))
    }
}
