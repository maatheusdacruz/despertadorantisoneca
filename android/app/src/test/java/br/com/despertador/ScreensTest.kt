package br.com.despertador

import android.content.Intent
import android.os.Looper
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Telas: criar, configurar e concluir como o usuário faria. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35])
class ScreensTest : FlowTestBase() {
    @Test fun `dia escolhido sobrevive a rotacao`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller.get().tap("Tarefas")
        controller.get().described("Dia anterior").performClick()
        controller.get().find("Ontem")
        controller.recreate()
        controller.get().find("Ontem")
    }

    @Test fun `criar cronograma e tarefa pela tela, cronometrar e concluir`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.tap("Cronogramas")
        activity.tap("+ Novo")
        saveDialog { v -> v.filterIsInstance<EditText>().first().setText("Casa") }
        activity.tap("+ Nova tarefa")
        saveDialog { v -> v.filterIsInstance<EditText>().first().setText("Lavar louça") }
        // Abriu a página da tarefa: descrição e avisos próprios.
        activity.tap("Descrição")
        saveDialog { v -> v.filterIsInstance<EditText>().first().setText("Com água fria") }
        val task = store.schedules.single().tasks.single()
        assertEquals("Lavar louça" to "Com água fria", task.title to task.description)

        activity.tap("Tarefas")
        activity.find("0 de 1 concluídas")
        activity.tap("Lavar louça")
        sheetTap("Iniciar cronômetro")
        assertTrue(store.times.of(today, task.id)!!.isRunning)
        sheetTap("Pausar")
        assertTrue(!store.times.of(today, task.id)!!.isRunning)
        sheetTap("Concluir")
        activity.find("Tudo concluído")
        // A caixa desfaz e refaz sem cronometrar.
        (activity.described("Concluir Lavar louça") as CheckBox).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        activity.find("0 de 1 concluídas")
    }

    @Test fun `trocar tipo, dias e avisos na pagina da tarefa`() {
        create(Task(5, "Remédio", 13 * 60))
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun task() = store.plan.find(5)!!.task
        activity.open(Place.TASK, 5)
        val toggles = { text: String -> views(activity.root()).filterIsInstance<com.google.android.material.button.MaterialButton>().first { it.text == text } }
        toggles("Próprios").performClick(); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(rules, task().rules)
        activity.find("Avisar na hora")
        toggles("Sem horário").performClick(); shadowOf(Looper.getMainLooper()).idle()
        assertNull(task().minuteOfDay)
        activity.find("Lembrete · tarde")
        toggles("Com horário").performClick(); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(13 * 60, task().minuteOfDay)
        toggles("Do cronograma").performClick(); shadowOf(Looper.getMainLooper()).idle()
        assertNull(task().rules)
    }

    @Test fun `tabela mostra os proximos dias e volta para o dia tocado`() {
        create(Task(5, "Remédio", 13 * 60), Task(6, "Louça"))
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.tap("Tarefas")
        views(activity.root()).filterIsInstance<com.google.android.material.button.MaterialButton>().first { it.text == "Semana" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(7, views(activity.root()).filterIsInstance<TextView>().count { it.text.toString() == "Remédio" })
        activity.find("13:00")
        activity.tap(today.plusDays(2).format(DDMM))
        activity.find("${Alarm.shortName(today.plusDays(2).dayOfWeek)}, ${today.plusDays(2).format(DDMM)}")
    }

    @Test fun `pular o dia com cronometro ligado encerra a contagem`() {
        create(Task(5, "Estudar"))
        store.updateTimes { it.start(today, 5, at(11)) }
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.tap("Tarefas"); activity.tap("Estudar"); sheetTap("Pular este dia")
        assertTrue(store.times.running().isEmpty())
        activity.find("Nada para este dia")
    }

    @Test fun `excluir a tarefa aberta volta para o cronograma`() {
        create(Task(5, "Remédio", 13 * 60))
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.tap("Cronogramas"); activity.tap("Rotina"); activity.tap("Remédio")
        activity.tap("Excluir tarefa")
        saveDialog { }
        activity.find("+ Nova tarefa")
    }

    @Test fun `todas as telas do despertador continuam acessiveis com voltar`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.tap("Ajustes"); activity.tap("Pareamento e conexão"); activity.find("Rede atual do celular")
        activity.onBackPressedDispatcher.onBackPressed()
        activity.tap("Testar o alarme"); activity.find("Testar alarme em 10 s")
        activity.onBackPressedDispatcher.onBackPressed()
        activity.find("Contas para desligar")
        activity.open(Place.ALARMS); activity.tap("+ Novo")
        saveDialog { }
        assertEquals(listOf(Alarm(1, 7, 0)), Store(app).alarms)
        activity.find("07:00")
    }

    @Test fun `tocar na notificacao abre a aba Tarefas no dia do aviso`() {
        create(Task(5, "Remédio", 13 * 60))
        val intent = Intent(app, MainActivity::class.java).putExtra(TaskNotifier.EXTRA_DAY, today.minusDays(1).toString())
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        activity.find("Ontem")
        activity.find("Remédio")
    }
}
