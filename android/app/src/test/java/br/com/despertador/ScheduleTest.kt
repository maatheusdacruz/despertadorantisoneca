package br.com.despertador

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek.MONDAY
import java.time.LocalDate

class ScheduleTest {
    private fun d(day: Int, month: Int = 3) = LocalDate.of(2026, month, day)

    private val full = Schedule(
        id = 3, name = "Estudos \"2026\"",
        recurrence = Recurrence(Repeat.RANGE, setOf(MONDAY), start = d(1), end = d(30)),
        tasks = listOf(Task(1, "Ler", since = d(2)), Task(2, "Revisar", 0), Task(3, "Prova", 14 * 60 + 5, description = "Sala 2", dayMode = DayMode.OWN,
            recurrence = Recurrence(days = setOf(MONDAY)), dates = setOf(d(5)), skips = setOf(d(9)), onDaysOff = true, rules = AlertRules(lateCount = 1))),
        rules = AlertRules(onTime = false, lateAfterMin = 5, lateEveryMin = 60, lateCount = 0, nudges = listOf(600)),
        enabled = false,
        alertsSince = d(4),
    )

    @Test fun `cronograma sobrevive a gravacao em json`() {
        assertEquals(listOf(full), Schedule.listFromJson(Schedule.listToJson(listOf(full))))
    }

    @Test fun `json corrompido nao derruba o app e so descarta o item ruim`() {
        assertTrue(Schedule.listFromJson("{oops").isEmpty())
        assertTrue(Schedule.listFromJson(null).isEmpty())
        val good = full.toJson()
        assertEquals(listOf(full), Schedule.listFromJson("""[{"id":1},$good]"""))
    }

    @Test fun `regras fora dos limites sao corrigidas ao ler`() {
        val json = full.toJson().put("rules", org.json.JSONObject("""{"lateAfterMin":0,"lateEveryMin":9999,"lateCount":99,"nudges":[600,600,5000,60]}"""))
        val rules = Schedule.fromJson(json)!!.rules
        assertEquals(AlertRules(true, 5, 120, 10, listOf(60, 600)), rules)
    }

    @Test fun `tarefas com horario vem antes em ordem`() {
        assertEquals(listOf(2, 3, 1), full.orderedTasks.map { it.id })
    }

    @Test fun `withTask insere ou substitui sem alterar o original`() {
        assertEquals("Ler mais", full.withTask(Task(1, "Ler mais")).tasks[0].title)
        assertEquals(4, full.withTask(Task(9, "Nova")).tasks.size)
        assertEquals(listOf(1, 3), full.withoutTask(2).tasks.map { it.id })
        assertEquals("Ler", full.tasks[0].title)
    }

    @Test fun `lembretes ficam ordenados e sem repeticao`() {
        val r = AlertRules(nudges = listOf(600))
        assertEquals(listOf(60, 600), r.withNudge(60).withNudge(600).nudges)
        assertEquals(emptyList<Int>(), r.withoutNudge(600).nudges)
    }

    @Test fun `conclusao vale so para o dia marcado e pode ser desfeita`() {
        val log = DoneLog().with(d(10), 1, true).with(d(11), 2, true)
        assertEquals(setOf(1), log.on(d(10)))
        assertEquals(emptySet<Int>(), log.on(d(12)))
        assertEquals(DoneLog().with(d(11), 2, true), log.with(d(10), 1, false))
        assertEquals(log, DoneLog.fromJson(log.toJson()))
        assertEquals(emptySet<Int>(), log.since(d(11)).on(d(10)))
        assertEquals(DoneLog(), DoneLog.fromJson("x"))
    }

    @Test fun `nextDay respeita repeticao`() {
        assertEquals(d(16), Recurrence(days = setOf(MONDAY)).nextDay(d(10)))
        assertEquals(d(10), Recurrence().nextDay(d(10)))
        assertEquals(d(20, 8), Recurrence(Repeat.ONCE, date = d(20, 8)).nextDay(d(10)))
        assertNull(Recurrence(Repeat.ONCE, date = d(9)).nextDay(d(10)))
        assertEquals(d(1, 9), Recurrence(Repeat.RANGE, start = d(1, 9), end = d(5, 9)).nextDay(d(10)))
        assertNull(Recurrence(Repeat.RANGE, start = d(1), end = d(9)).nextDay(d(10)))
        assertNull(Recurrence(days = emptySet()).nextDay(d(10)))
    }

    // ------------------------------------------------------------ dias da tarefa
    /** 10/03/2026 é uma terça-feira. */
    private fun titles(s: Schedule, day: LocalDate, vararg off: DayOff) = Plan(listOf(s), off.toList()).tasksOn(day).map { it.task.title }

    private val mixed = Schedule(1, "Casa", Recurrence(days = Alarm.WEEKDAYS), listOf(
        Task(1, "Do cronograma"),
        Task(2, "Só segunda", dayMode = DayMode.OWN, recurrence = Recurrence(days = setOf(MONDAY))),
        Task(3, "Data", dayMode = DayMode.DATES, dates = setOf(d(16))),
    ))

    @Test fun `mesmo dia junta tarefas semanais e de data especifica`() {
        assertEquals(listOf("Do cronograma", "Só segunda", "Data"), titles(mixed, d(16)))
        assertEquals(listOf("Do cronograma"), titles(mixed, d(10)))
        assertEquals(emptyList<String>(), titles(mixed, d(14)))
    }

    @Test fun `feriado tira as repetidas mas mantem a data especifica e quem trabalha em feriado`() {
        val holiday = DayOff(1, "Feriado", d(16))
        assertEquals(listOf("Data"), titles(mixed, d(16), holiday))
        val medicine = mixed.withTask(Task(4, "Remédio", onDaysOff = true))
        assertEquals(listOf("Data", "Remédio"), titles(medicine, d(16), holiday))
        assertEquals(3, titles(mixed, d(23).minusDays(7), DayOff(1, "Viagem", d(17), d(20))).size)
        assertEquals(emptyList<String>(), titles(mixed, d(18), DayOff(1, "Viagem", d(17), d(20))))
    }

    @Test fun `pular vence a data marcada e desfazer o pulo a traz de volta`() {
        val t = Task(1, "x", dayMode = DayMode.DATES).withDate(d(14)).withSkip(d(14))
        fun on14(task: Task) = titles(Schedule(1, "a", tasks = listOf(task)), d(14))
        assertEquals(emptyList<String>(), on14(t))
        assertEquals(listOf("x"), on14(t.withoutSkip(d(14))))
        assertEquals(listOf("x"), on14(t.withDate(d(14))))
    }

    @Test fun `data unica vale mesmo em feriado`() {
        val once = Recurrence(Repeat.ONCE, date = d(16))
        val holiday = DayOff(1, "Feriado", d(16))
        assertEquals(listOf("x"), titles(Schedule(1, "a", once, listOf(Task(1, "x"))), d(16), holiday))
        assertEquals(listOf("y"), titles(Schedule(1, "a", tasks = listOf(Task(1, "y", dayMode = DayMode.OWN, recurrence = once))), d(16), holiday))
    }

    @Test fun `tarefa nao existe antes de ser criada e desativado nao vale`() {
        val s = Schedule(1, "a", tasks = listOf(Task(1, "x", since = d(10))))
        assertEquals(emptyList<String>(), titles(s, d(9)))
        assertEquals(listOf("x"), titles(s, d(10)))
        assertEquals(emptyList<String>(), titles(s.copy(enabled = false), d(10)))
    }

    @Test fun `le cronograma gravado pela versao 2_0`() {
        val old = """[{"id":1,"name":"Rotina","enabled":true,"repeat":"WEEKLY","days":[1,2],"tasks":[{"id":2,"title":"Ler","minute":480,"since":"2026-03-01"}],"rules":{"onTime":true,"lateAfterMin":15,"lateEveryMin":30,"lateCount":3,"nudges":[540]}}]"""
        val s = Schedule.listFromJson(old).single()
        assertEquals(Task(2, "Ler", 480, d(1)), s.tasks.single())
        assertEquals(listOf(540), s.rulesFor(s.tasks.single()).nudges)
    }

    @Test fun `feriados sobrevivem a gravacao`() {
        val list = listOf(DayOff(1, "Natal", d(25)), DayOff(2, "Férias", d(1), d(20)))
        assertEquals(list, DayOff.listFromJson(DayOff.listToJson(list)))
        assertTrue(DayOff.listFromJson("""[{"id":1,"name":"x","start":"2026-03-10","end":"2026-03-01"}]""").isEmpty())
    }

    // -------------------------------------------------------------- cronômetro
    @Test fun `cronometro soma pausas e guarda inicio e fim`() {
        var log = TimeLog().start(d(10), 1, 1_000)
        assertEquals(listOf(d(10) to 1), log.running())
        log = log.stop(d(10), 1, 61_000).start(d(10), 1, 100_000)
        assertEquals(90_000L, log.of(d(10), 1)!!.total(130_000))
        log = log.stop(d(10), 1, 130_000).stop(d(10), 1, 999_000)
        assertEquals(TaskTime(1_000, 130_000, 90_000), log.of(d(10), 1))
        assertEquals(log, TimeLog.fromJson(log.toJson()))
        assertEquals(TimeLog(), log.clear(d(10), 1))
        assertEquals(TimeLog(), log.since(d(11)))
        assertEquals(TimeLog(), TimeLog.fromJson("x").stop(d(10), 1, 5))
    }

    @Test fun `duracao e resumo dos avisos`() {
        assertEquals(listOf("45 s", "12 min", "1 h 05 min"), listOf(45_000L, 720_000L, 3_900_000L).map(::formatDuration))
        assertEquals("Na hora · após 15 min, até 3 avisos a cada 30 min", AlertRules().describe(true))
        assertEquals("Lembretes: 09:00, 14:00, 20:00", AlertRules().describe(false))
        assertEquals("Sem avisos", AlertRules(onTime = false, lateCount = 0).describe(true))
    }

    @Test fun `partes do dia`() {
        assertEquals(listOf("Madrugada", "Manhã", "Tarde", "Noite"), listOf(0, 540, 840, 1200).map(::partOfDay))
        assertEquals("09:05", formatMinute(545))
    }
}
