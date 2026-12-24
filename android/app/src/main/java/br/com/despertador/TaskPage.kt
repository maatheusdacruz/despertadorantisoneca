package br.com.despertador

import android.view.View
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.LocalTime

/** Configuração de uma tarefa: o que é, tipo, dias e avisos. Cada mudança é salva na hora. */
class TaskPage(private val nav: Nav, private val store: TaskStore) {
    private val ctx = nav.activity

    /** Horário de antes de trocar para "Sem horário", para a troca poder ser desfeita. */
    private var lastMinutes: Map<Int, Int> = emptyMap()

    private fun update(id: Int, change: (Task) -> Task) {
        TaskScheduler.edit(ctx, store) { store.updateTask(id, change) }
        nav.refresh()
    }

    /** null se a tarefa não existe mais. */
    fun build(taskId: Int): View? {
        val (schedule, task) = store.plan.find(taskId) ?: return null
        return with(ctx) {
            page(task.title, onBack = nav::back) {
                addSpaced(hint("Em ${schedule.name}"), 0)
                addSpaced(card {
                    addView(row("Nome", task.title) {
                        textDialog("Nome da tarefa", "O que fazer", task.title) { v -> update(task.id) { it.copy(title = v) } }
                    })
                    addView(row("Descrição", task.description.ifEmpty { "Adicionar detalhes" }) {
                        textDialog("Descrição", "Detalhes, passos, links…", task.description, multiline = true, required = false) { v ->
                            update(task.id) { it.copy(description = v) }
                        }
                    })
                }, 12)
                addType(task)
                addDays(schedule, task)
                addAlerts(schedule, task)
                addSpaced(textButton("Excluir tarefa", danger) {
                    confirm("Excluir a tarefa “${task.title}”?", "Excluir") {
                        TaskScheduler.edit(ctx, store) { store.updateSchedule(schedule.id) { it.withoutTask(task.id) } }
                        nav.refresh()
                    }
                }, 24)
            }
        }
    }

    private fun LinearLayout.addType(task: Task) = with(ctx) {
        addSection("Horário")
        val minute = task.minuteOfDay
        addSpaced(segmented(listOf("Com horário", "Sem horário"), if (minute != null) 0 else 1) { choice ->
            minute?.let { lastMinutes = lastMinutes + (task.id to it) }
            // Próxima hora cheia, sem passar para o dia seguinte.
            val suggested = lastMinutes[task.id] ?: ((LocalTime.now().hour + 1) * 60).coerceAtMost(MINUTES_OF_DAY.last)
            update(task.id) { it.copy(minuteOfDay = if (choice == 0) it.minuteOfDay ?: suggested else null) }
        }, 4)
        if (minute != null) addSpaced(card {
            addView(row("Fazer às", value = formatMinute(minute)) {
                timeDialog(minute) { m -> update(task.id) { it.copy(minuteOfDay = m) } }
            })
        }, 8)
    }

    private fun LinearLayout.addDays(schedule: Schedule, task: Task) = with(ctx) {
        val today = LocalDate.now()
        addSection("Dias")
        val mode = when (task.dayMode) {
            DayMode.SCHEDULE -> "Os do cronograma" to schedule.recurrence.describe()
            DayMode.OWN -> "Próprios" to "Só desta tarefa"
            DayMode.DATES -> "Datas" to "Só nas datas marcadas abaixo"
        }
        addSpaced(card {
            addView(row("Repetição", mode.second, mode.first) {
                val options = listOf("Os dias do cronograma", "Dias próprios da tarefa", "Só em datas específicas")
                choose("Quando fazer", options, task.dayMode.ordinal) { i -> update(task.id) { it.copy(dayMode = DayMode.values()[i]) } }
            })
            if (task.dayMode == DayMode.OWN) addView(row("Dias da tarefa", value = task.recurrence.describe()) {
                recurrenceDialog("Dias da tarefa", task.recurrence) { r -> update(task.id) { it.copy(recurrence = r) } }
            })
            if (task.dayMode != DayMode.DATES) addView(switchRow("Fazer em feriados e folgas", checked = task.onDaysOff) { on ->
                update(task.id) { it.copy(onDaysOff = on) }
            })
        }, 8)
        if (task.dayMode == DayMode.DATES && task.dates.none { !it.isBefore(today) }) {
            addSpaced(notice("Nenhuma data futura marcada: a tarefa não vai aparecer.", warn), 12)
        }
        addSpaced(card {
            addDates(if (task.dayMode == DayMode.DATES) "Data" else "Também em", task.dates, today) { d -> update(task.id) { it.withoutDate(d) } }
            addView(row(if (task.dayMode == DayMode.DATES) "+ Adicionar data" else "+ Fazer também numa data", color = accent) {
                dateDialog(today) { d -> update(task.id) { it.withDate(d) } }
            })
            addDates("Pular", task.skips, today) { d -> update(task.id) { it.withoutSkip(d) } }
            if (task.dayMode != DayMode.DATES) addView(row("+ Pular uma data", color = accent) {
                dateDialog(today) { d -> update(task.id) { it.withSkip(d) } }
            })
        }, 12)
    }

    /** Datas de hoje em diante; tocar oferece remover. */
    private fun LinearLayout.addDates(title: String, dates: Set<LocalDate>, today: LocalDate, remove: (LocalDate) -> Unit) = with(ctx) {
        for (d in dates.filter { !it.isBefore(today) }.sorted()) {
            addView(row(title, value = "${Alarm.shortName(d.dayOfWeek)}, ${d.format(Alarm.DATE)}") {
                confirm("Remover ${d.format(Alarm.DATE)} da lista?", "Remover") { remove(d) }
            })
        }
    }

    private fun LinearLayout.addAlerts(schedule: Schedule, task: Task) = with(ctx) {
        val timed = task.minuteOfDay != null
        addSection("Avisos")
        addSpaced(segmented(listOf("Do cronograma", "Próprios"), if (task.rules == null) 0 else 1) { choice ->
            update(task.id) { it.copy(rules = if (choice == 0) null else it.rules ?: schedule.rules) }
        }, 4)
        val own = task.rules
        if (own == null) addSpaced(hint(schedule.rules.describe(timed)), 8)
        else addSpaced(card {
            addRules(own, timed) { c -> update(task.id) { t -> t.copy(rules = c(t.rules ?: schedule.rules)) } }
        }, 8)
        addSpaced(hint("Só avisa enquanto a tarefa não for concluída. Avisos no mesmo horário chegam juntos."), 8)
    }
}

/** Cronogramas › Feriados e folgas. */
class DaysOffPage(private val nav: Nav, private val store: TaskStore) {
    private val ctx = nav.activity

    fun build(): View = with(ctx) {
        page("Feriados e folgas", onBack = nav::back) {
            addSpaced(hint("Nestes dias as tarefas repetidas não aparecem nem avisam. Continuam valendo as marcadas para a data " +
                "exata e as que têm “Fazer em feriados e folgas” ligado."), 0)
            val list = store.daysOff.sortedBy { it.start }
            if (list.isNotEmpty()) addSpaced(card {
                for (d in list) addView(row(d.name, d.describe()) { edit(d) })
            }, 16)
            addSpaced(button("+ Adicionar") { edit(null) }, 16)
        }
    }

    private fun edit(original: DayOff?) = with(ctx) {
        val name = input("Nome, ex.: Natal", original?.name ?: "")
        var start = original?.start ?: LocalDate.now()
        var end = original?.end ?: start
        lateinit var refresh: () -> Unit
        val startButton = softButton("") { dateDialog(start) { start = it; if (end.isBefore(it)) end = it; refresh() } }
        val endButton = softButton("") { dateDialog(end) { end = it; refresh() } }
        refresh = {
            startButton.text = "De: ${start.format(Alarm.DATE)}"
            endButton.text = "Até: ${end.format(Alarm.DATE)}"
        }
        refresh()
        fun save(change: (List<DayOff>) -> List<DayOff>) {
            TaskScheduler.edit(ctx, store) { store.daysOff = change(store.daysOff) }
            nav.refresh()
        }
        formDialog(if (original == null) "Novo dia restrito" else "Editar dia restrito",
            onDelete = original?.let { o -> { save { list -> list.filterNot { it.id == o.id } } } },
            onSave = {
                val valid = !end.isBefore(start)
                if (!valid) toast("A data final é anterior à inicial.")
                else {
                    val day = DayOff(original?.id ?: store.newId(), name.text.toString().trim().ifEmpty { "Folga" }, start, end)
                    save { list -> list.filterNot { it.id == day.id } + day }
                }
                valid
            }) {
            addSpaced(name, 0)
            addSpaced(startButton, 12)
            addSpaced(endButton, 4)
        }
    }
}
