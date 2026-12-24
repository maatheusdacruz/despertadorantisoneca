package br.com.despertador

import android.view.View
import android.widget.LinearLayout
import com.google.android.material.materialswitch.MaterialSwitch
import java.time.LocalDate

/** Aba Cronogramas (lista) e a tela de um cronograma. Cada mudança é salva na hora. */
class SchedulesPage(private val nav: Nav, private val store: TaskStore) {
    private val ctx = nav.activity

    /** Aplica [change] sobre a versão gravada, nunca sobre a cópia (talvez velha) que a tela tem. */
    private fun update(id: Int, change: (Schedule) -> Schedule) {
        TaskScheduler.edit(ctx, store) { store.updateSchedule(id, change) }
        nav.refresh()
    }

    // ----------------------------------------------------------------- lista
    fun list(): View = with(ctx) {
        page("Cronogramas", action = softButton("+ Novo", ::create).apply { contentDescription = "Novo cronograma" }) {
            val schedules = store.schedules
            if (schedules.isEmpty()) {
                addSpaced(hint("Um cronograma reúne tarefas com dias e avisos em comum. Ex.: Rotina da manhã, Estudos, Casa."), 4)
            }
            for (s in schedules) addSpaced(scheduleCard(s), 12)
            addSection("Dias restritos")
            val next = store.daysOff.filter { !it.end.isBefore(LocalDate.now()) }.minByOrNull { it.start }
            addSpaced(card {
                addView(row("Feriados e folgas", next?.let { "Próximo: ${it.name}, ${it.describe()}" } ?: "Dias em que as tarefas repetidas não valem") {
                    nav.open(Place.DAYS_OFF)
                })
            }, 8)
        }
    }

    private fun create() = ctx.textDialog("Novo cronograma", "Nome, ex.: Rotina da manhã", "") { name ->
        val created = Schedule(store.newId(), name)
        TaskScheduler.edit(ctx, store) { store.saveSchedule(created) }
        nav.open(Place.SCHEDULE, created.id)
    }

    private fun scheduleCard(s: Schedule): View = with(ctx) {
        val count = if (s.tasks.size == 1) "1 tarefa" else "${s.tasks.size} tarefas"
        card {
            addView(row(s.name, "${s.recurrence.describe()} · $count", color = if (s.enabled) ink else muted) { nav.open(Place.SCHEDULE, s.id) }.apply {
                addView(MaterialSwitch(ctx).apply {
                    contentDescription = "Ativar ${s.name}"
                    isChecked = s.enabled
                    setOnCheckedChangeListener { _, on -> post { update(s.id) { it.toggled(on, LocalDate.now()) } } }
                })
            })
        }
    }

    // --------------------------------------------------------------- detalhe
    fun detail(id: Int): View? {
        val s = store.schedules.find { it.id == id } ?: return null
        return with(ctx) {
            page(s.name, onBack = nav::back) {
                if (!s.enabled) addSpaced(notice("Desativado: não aparece em Tarefas e não avisa.", warn), 8)
                addSection("Tarefas")
                if (s.tasks.isNotEmpty()) addSpaced(card { s.orderedTasks.forEach { addView(taskRow(it)) } }, 8)
                addSpaced(button("+ Nova tarefa") { newTask(s) }, 12)
                if (s.tasks.isNotEmpty()) addSpaced(softButton("Ver tabela dos próximos dias") { nav.open(Place.WEEK, s.id) }, 4)

                addSection("Dias padrão")
                addSpaced(card {
                    addView(row("Quando", value = s.recurrence.describe()) {
                        recurrenceDialog("Dias do cronograma", s.recurrence) { r -> update(s.id) { it.copy(recurrence = r) } }
                    })
                }, 8)
                addSection("Avisos padrão")
                addSpaced(hint("Valem para as tarefas que não têm avisos próprios."), 2)
                addSpaced(card { addRules(s.rules, timed = true) { c -> update(s.id) { it.copy(rules = c(it.rules)) } } }, 8)
                addSpaced(card { addRules(s.rules, timed = false) { c -> update(s.id) { it.copy(rules = c(it.rules)) } } }, 12)

                addSection("Cronograma")
                addSpaced(card {
                    addView(switchRow("Ativo", checked = s.enabled) { on -> update(s.id) { it.toggled(on, LocalDate.now()) } })
                    addView(row("Renomear") {
                        textDialog("Renomear", "Nome", s.name) { name -> update(s.id) { it.copy(name = name) } }
                    })
                    addView(row("Excluir cronograma", color = danger) {
                        confirm("Excluir “${s.name}” e tudo que há nele (tarefas: ${s.tasks.size})?", "Excluir") {
                            TaskScheduler.edit(ctx, store) { store.deleteSchedule(s.id) }
                            nav.refresh()
                        }
                    })
                }, 8)
            }
        }
    }

    private fun taskRow(t: Task): View {
        val days = when (t.dayMode) {
            DayMode.SCHEDULE -> null
            DayMode.OWN -> t.recurrence.describe()
            DayMode.DATES -> "Datas específicas"
        }
        return ctx.row(t.title, listOfNotNull(t.timeText ?: "Sem horário", days).joinToString(" · ")) { nav.open(Place.TASK, t.id) }
    }

    private fun newTask(s: Schedule) = ctx.textDialog("Nova tarefa", "O que fazer, ex.: Tomar remédio", "") { title ->
        val task = Task(store.newId(), title, since = LocalDate.now())
        TaskScheduler.edit(ctx, store) { store.updateSchedule(s.id) { it.withTask(task) } }
        nav.open(Place.TASK, task.id)
    }
}

/** Linhas para configurar os avisos de um tipo de tarefa. [change] recebe a alteração a aplicar. */
fun LinearLayout.addRules(r: AlertRules, timed: Boolean, change: ((AlertRules) -> AlertRules) -> Unit) = with(context) {
    if (!timed) {
        for (minute in r.nudges) {
            addView(row("Lembrete · ${partOfDay(minute).lowercase()}", value = formatMinute(minute)) {
                choose("Lembrete das ${formatMinute(minute)}", listOf("Mudar horário", "Remover"), -1) { which ->
                    if (which == 0) timeDialog(minute) { new -> change { it.withoutNudge(minute).withNudge(new) } }
                    else change { it.withoutNudge(minute) }
                }
            })
        }
        addView(row("+ Adicionar lembrete", if (r.nudges.isEmpty()) "Tarefas sem horário não vão avisar" else null, color = accent) {
            timeDialog(NEW_NUDGE_MINUTE) { new -> change { it.withNudge(new) } }
        })
        return@with
    }
    addView(switchRow("Avisar na hora", checked = r.onTime) { on -> change { it.copy(onTime = on) } })
    addView(row("Avisos de atraso", "Se a tarefa não for concluída", if (r.lateCount == 0) "Nenhum" else "Até ${r.lateCount}") {
        numberDialog("Quantos avisos de atraso", AlertRules.LATE_COUNT_OPTIONS, r.lateCount, { if (it == 0) "Nenhum" else "$it" }) { n ->
            change { it.copy(lateCount = n) }
        }
    })
    if (r.lateCount > 0) addView(row("Primeiro aviso", value = "${r.lateAfterMin} min depois") {
        numberDialog("Primeiro aviso, depois do horário", AlertRules.LATE_AFTER_OPTIONS, r.lateAfterMin, { "$it min" }) { n ->
            change { it.copy(lateAfterMin = n) }
        }
    })
    if (r.lateCount > 1) addView(row("Repetir a cada", value = "${r.lateEveryMin} min") {
        numberDialog("Intervalo entre os avisos", AlertRules.LATE_EVERY_OPTIONS, r.lateEveryMin, { "$it min" }) { n ->
            change { it.copy(lateEveryMin = n) }
        }
    })
}

private const val NEW_NUDGE_MINUTE = 12 * 60
