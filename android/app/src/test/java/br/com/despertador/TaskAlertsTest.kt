package br.com.despertador

import br.com.despertador.AlertKind.LATE
import br.com.despertador.AlertKind.NUDGE
import br.com.despertador.AlertKind.ON_TIME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek.MONDAY
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class TaskAlertsTest {
    private val sp = ZoneId.of("America/Sao_Paulo")

    /** 10/03/2026 é uma terça-feira. */
    private fun at(h: Int, m: Int = 0, day: Int = 10) = ZonedDateTime.of(2026, 3, day, h, m, 0, 0, sp).toInstant().toEpochMilli()
    private fun d(day: Int) = LocalDate.of(2026, 3, day)

    private val rules = AlertRules(onTime = true, lateAfterMin = 15, lateEveryMin = 30, lateCount = 2, nudges = listOf(9 * 60, 20 * 60))
    private val timed = Schedule(1, "Manhã", tasks = listOf(Task(1, "Remédio", 8 * 60)), rules = rules)
    private val floating = Schedule(2, "Casa", tasks = listOf(Task(2, "Louça"), Task(3, "Lixo")), rules = rules)

    private fun next(s: Schedule, after: Long, done: DoneLog = DoneLog()) = TaskAlerts.nextAt(Plan(listOf(s)), done, after, sp)
    private fun due(after: Long, now: Long, vararg s: Schedule, done: DoneLog = DoneLog()) =
        TaskAlerts.due(Plan(s.toList()), done, after, now, sp)

    @Test fun `tarefa com horario avisa na hora e depois os atrasos configurados`() {
        assertEquals(at(8), next(timed, at(7)))
        assertEquals(at(8, 15), next(timed, at(8)))
        assertEquals(at(8, 45), next(timed, at(8, 15)))
        assertEquals(at(8, day = 11), next(timed, at(8, 45)))
    }

    @Test fun `concluir a tarefa cancela os avisos de hoje mas nao os de amanha`() {
        val done = DoneLog().with(d(10), 1, true)
        assertEquals(at(8, day = 11), next(timed, at(7), done))
        assertTrue(due(at(7), at(9), timed, done = done).isEmpty())
    }

    @Test fun `avisos na hora e de atraso podem ser desligados`() {
        assertEquals(at(8, 15), next(timed.copy(rules = rules.copy(onTime = false)), at(7)))
        assertNull(next(timed.copy(rules = rules.copy(onTime = false, lateCount = 0)), at(7)))
    }

    @Test fun `tarefas sem horario avisam nas partes do dia enquanto houver pendente`() {
        assertEquals(at(9), next(floating, at(7)))
        assertEquals(at(20), next(floating, at(9)))
        val one = DoneLog().with(d(10), 2, true)
        assertEquals(at(9), next(floating, at(7), one))
        assertEquals(at(9, day = 11), next(floating, at(7), one.with(d(10), 3, true)))
    }

    @Test fun `lembretes nao se aplicam a cronograma so com tarefas de horario`() {
        assertTrue(TaskAlerts.forDay(Plan(listOf(timed)), d(10), emptySet(), sp).none { it.kind == NUDGE })
        assertEquals(2, TaskAlerts.forDay(Plan(listOf(floating)), d(10), emptySet(), sp).count { it.at == at(9) })
    }

    @Test fun `atraso de tarefa perto da meia-noite avisa no dia seguinte referente ao dia certo`() {
        val s = timed.copy(tasks = listOf(Task(1, "Dormir", 23 * 60 + 50)))
        assertEquals(at(0, 5, day = 11), next(s, at(23, 55)))
        val alert = due(at(23, 55), at(0, 5, day = 11), s).single()
        assertEquals(LATE, alert.kind)
        assertEquals(d(10), alert.day)
        assertEquals(at(0, 35, day = 11), next(s, at(0, 5, day = 11)))
    }

    @Test fun `ultimo atraso possivel ainda e encontrado`() {
        val max = AlertRules(false, 120, 120, 10, emptyList())
        val s = Schedule(1, "x", Recurrence(Repeat.ONCE, date = d(10)), listOf(Task(1, "t", 23 * 60 + 59)), max)
        assertEquals(at(19, 59, day = 11), next(s, at(19, 0, day = 11)))
        assertEquals(1, due(at(19, 0, day = 11), at(20, 0, day = 11), s).size)
        assertNull(next(s, at(20, 0, day = 11)))
    }

    @Test fun `vencidos inclui o instante exato e nao repete`() {
        assertEquals(ON_TIME, due(at(7), at(8), timed).single().kind)
        assertTrue(due(at(8), at(8), timed).isEmpty())
    }

    @Test fun `celular desligado - so o aviso mais recente por tarefa`() {
        val alerts = due(at(7), at(21), timed, floating)
        assertEquals(listOf(LATE to at(8, 45), NUDGE to at(20), NUDGE to at(20)), alerts.map { it.kind to it.at })
    }

    @Test fun `celular desligado por dias nao despeja lembretes antigos`() {
        assertTrue(due(at(7, day = 5), at(7), floating).isEmpty())
        assertTrue(due(at(7, day = 5), at(9, 30), timed.copy(recurrence = Recurrence(Repeat.ONCE, date = d(6)))).isEmpty())
    }

    @Test fun `repeticao semanal e data distante`() {
        assertEquals(at(8, day = 16), next(timed.copy(recurrence = Recurrence(days = setOf(MONDAY))), at(9)))
        assertEquals(at(8, day = 30), next(timed.copy(recurrence = Recurrence(Repeat.ONCE, date = d(30))), at(9)))
    }

    @Test fun `desativado ou vazio nao agenda nada`() {
        assertNull(next(timed.copy(enabled = false), at(7)))
        assertNull(next(timed.copy(tasks = emptyList()), at(7)))
        assertNull(TaskAlerts.nextAt(Plan(), DoneLog(), at(7), sp))
    }

    @Test fun `tarefa nova ou cronograma reativado nao cobra dias anteriores`() {
        val night = Task(1, "Dormir", 23 * 60 + 30)
        val from = at(0, 1, day = 11)
        assertEquals(1, due(from, at(0, 20, day = 11), timed.copy(tasks = listOf(night))).size)
        assertTrue(due(from, at(0, 20, day = 11), timed.copy(tasks = listOf(night.copy(since = d(11))))).isEmpty())
        val reactivated = timed.copy(tasks = listOf(night)).toggled(false, d(11)).toggled(true, d(11))
        assertTrue(due(from, at(0, 20, day = 11), reactivated).isEmpty())
        assertEquals(at(23, 30, day = 11), next(reactivated, from))
        assertEquals(1, Plan(listOf(reactivated)).tasksOn(d(10)).size)
    }

    @Test fun `avisos proprios da tarefa valem no lugar dos do cronograma`() {
        val s = floating.copy(tasks = listOf(Task(2, "Louça", rules = AlertRules(nudges = listOf(10 * 60))), Task(3, "Lixo")))
        assertEquals(listOf(at(9), at(10), at(20)), TaskAlerts.forDay(Plan(listOf(s)), d(10), emptySet(), sp).map { it.at }.sorted())
    }

    @Test fun `feriado longo nao avisa e volta depois dele`() {
        val plan = Plan(listOf(timed), listOf(DayOff(1, "Férias", d(10), d(29))))
        assertEquals(at(8, day = 30), TaskAlerts.nextAt(plan, DoneLog(), at(7), sp))
        assertTrue(TaskAlerts.due(plan, DoneLog(), at(7), at(9), sp).isEmpty())
    }

    @Test fun `data especifica distante e pulos sao respeitados`() {
        val far = Task(1, "Consulta", 480, dayMode = DayMode.DATES, dates = setOf(LocalDate.of(2028, 1, 5)))
        val expected = ZonedDateTime.of(2028, 1, 5, 8, 0, 0, 0, sp).toInstant().toEpochMilli()
        assertEquals(expected, next(timed.copy(tasks = listOf(far)), at(7)))
        assertEquals(at(8, day = 11), next(timed.copy(tasks = listOf(timed.tasks[0].withSkip(d(10)))), at(7)))
    }

    @Test fun `atraso tardio de ontem nao esconde aviso mais cedo de hoje`() {
        val slow = Schedule(1, "a", tasks = listOf(Task(1, "t", 23 * 60, rules = AlertRules(false, 120, 120, 6))), rules = rules)
        val early = Schedule(2, "b", tasks = listOf(Task(2, "u", 2 * 60)), rules = rules)
        assertEquals(at(2, day = 11), TaskAlerts.nextAt(Plan(listOf(slow, early)), DoneLog(), at(1, 30, day = 11), sp))
    }

    @Test fun `escolhe o primeiro entre varios cronogramas`() {
        assertEquals(at(8, 45), TaskAlerts.nextAt(Plan(listOf(floating, timed)), DoneLog(), at(8, 15), sp))
    }
}
