package br.com.despertador

import android.app.AlarmManager
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Agendamento e notificações. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35])
class TaskFlowTest : FlowTestBase() {
    @Test fun `tarefa com horario avisa, cobra atraso e para ao concluir pela notificacao`() {
        create(Task(5, "Remédio", 13 * 60))
        assertEquals(at(13), taskAlarm()!!.triggerAtMs)

        setClock(13); fire()
        assertEquals(listOf("Remédio"), titles())
        assertEquals(at(13, 15), taskAlarm()!!.triggerAtMs)

        setClock(13, 15); fire()
        assertEquals(listOf("Atrasada: Remédio"), titles())

        tapAction("Concluir")
        assertTrue(titles().isEmpty())
        assertEquals(setOf(5), store.done.on(today))
        assertTrue(taskAlarm()!!.triggerAtMs > at(23, 59))
    }

    @Test fun `avisos do mesmo horario chegam juntos e encolhem ao concluir`() {
        create(Task(5, "Louça"), Task(6, "Lixo"), Task(7, "Remédio", 14 * 60))
        setClock(14); fire()
        assertEquals(listOf("3 tarefas pendentes"), titles())
        tapAction("✓ Louça")
        assertEquals(listOf("2 tarefas pendentes"), titles())
        tapAction("✓ Lixo")
        assertEquals(listOf("Remédio"), titles())
        tapAction("Concluir")
        assertTrue(titles().isEmpty())
    }

    @Test fun `tarefa avisada de novo sai da notificacao antiga`() {
        create(Task(5, "Lixo"), Task(7, "Remédio", 14 * 60))
        setClock(14); fire()
        assertEquals(listOf("2 tarefas pendentes"), titles())
        setClock(14, 15); fire()
        assertEquals(setOf("Lixo", "Atrasada: Remédio"), titles().toSet())
    }

    @Test fun `feriado marcado depois tira o aviso da tela`() {
        create(Task(5, "Remédio", 13 * 60))
        setClock(13); fire()
        TaskScheduler.edit(app, store) { store.daysOff = listOf(DayOff(9, "Feriado", today)) }
        assertTrue(titles().isEmpty())
    }

    @Test fun `lembrete na tela agenda a retirada na virada do dia`() {
        TaskScheduler.edit(app, store) {
            store.saveSchedule(Schedule(1, "Rotina", tasks = listOf(Task(5, "Lixo")), rules = AlertRules(nudges = listOf(14 * 60))))
        }
        setClock(14); fire()
        assertEquals(TaskNotifier.endOfDay(today), taskAlarm()!!.triggerAtMs)
    }

    @Test fun `mudar horario tira o aviso antigo e renomear o atualiza`() {
        create(Task(5, "Remédio", 13 * 60), Task(6, "Ligar", 13 * 60))
        setClock(13); fire()
        TaskScheduler.edit(app, store) { store.updateTask(5) { it.copy(minuteOfDay = 20 * 60) } }
        assertEquals(listOf("Ligar"), titles())
        TaskScheduler.edit(app, store) { store.updateTask(6) { it.copy(title = "Ligar para Ana") } }
        assertEquals(listOf("Ligar para Ana"), titles())
    }

    @Test fun `concluir encerra o cronometro ligado`() {
        create(Task(5, "Estudar"))
        store.updateTimes { it.start(today, 5, at(11)) }
        TaskScheduler.setDone(app, today, 5, true)
        assertEquals(TaskTime(at(11), at(12), 3_600_000), store.times.of(today, 5))
    }

    @Test fun `lembrete de ontem some em vez de concluir o dia errado`() {
        create(Task(5, "Beber água"))
        setClock(20); fire()
        assertEquals(1, titles().size)
        TaskScheduler.clock = { at(20) + 5 * 3_600_000L }
        fire()
        assertTrue(titles().isEmpty())
    }

    @Test fun `criar cronograma nao dispara avisos ja passados`() {
        create(Task(5, "Remédio", 8 * 60))
        assertTrue(titles().isEmpty())
    }

    @Test fun `desativar ou excluir limpa notificacoes e agendamento`() {
        create(Task(5, "Remédio", 13 * 60))
        setClock(13); fire()
        TaskScheduler.edit(app, store) { store.deleteSchedule(1) }
        assertTrue(titles().isEmpty())
        assertNull(taskAlarm())
    }

    @Test fun `reiniciar o celular reagenda cronogramas e despertador`() {
        Store(app).saveAlarm(Alarm(1, 7, 0))
        create(Task(5, "Remédio", 13 * 60))
        val am = shadowOf(app.getSystemService(AlarmManager::class.java))
        am.scheduledAlarms.toList().forEach { a -> a.operation?.let { app.getSystemService(AlarmManager::class.java).cancel(it) } }
        assertNull(taskAlarm())
        BootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNotNull(taskAlarm())
        assertEquals(2, am.scheduledAlarms.size)
    }
}
