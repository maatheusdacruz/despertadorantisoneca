package br.com.despertador

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDate

/** Cronogramas, feriados, conclusões e tempos persistidos, separados do estado do alarme ([Store]). */
class TaskStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("cronogramas", Context.MODE_PRIVATE)

    var schedules: List<Schedule>
        get() = Schedule.listFromJson(sp.getString("schedules", null))
        private set(v) = put { putString("schedules", Schedule.listToJson(v)) }

    var daysOff: List<DayOff>
        get() = DayOff.listFromJson(sp.getString("daysOff", null))
        set(v) = put { putString("daysOff", DayOff.listToJson(v)) }

    val plan: Plan get() = Plan(schedules, daysOff)

    val done: DoneLog get() = DoneLog.fromJson(sp.getString("done", null))
    val times: TimeLog get() = TimeLog.fromJson(sp.getString("times", null))

    /** Até quando (epoch ms) os avisos já foram entregues; 0 = nunca. */
    var alertsDeliveredUntil: Long
        get() = sp.getLong("alertsDeliveredUntil", 0)
        set(v) = put { putLong("alertsDeliveredUntil", v) }

    /** Insere ou substitui (pelo id). */
    fun saveSchedule(schedule: Schedule) {
        val list = schedules
        schedules = if (list.any { it.id == schedule.id }) list.map { if (it.id == schedule.id) schedule else it } else list + schedule
    }

    fun updateSchedule(id: Int, change: (Schedule) -> Schedule) {
        schedules.find { it.id == id }?.let { saveSchedule(change(it)) }
    }

    fun updateTask(taskId: Int, change: (Task) -> Task) {
        plan.find(taskId)?.let { (schedule, task) -> saveSchedule(schedule.withTask(change(task))) }
    }

    fun deleteSchedule(id: Int) {
        schedules = schedules.filterNot { it.id == id }
    }

    /** Concluir também encerra o cronômetro que estiver ligado. */
    fun setDone(day: LocalDate, taskId: Int, isDone: Boolean, now: Long) {
        val log = done.with(day, taskId, isDone).since(oldest())
        val timeLog = if (isDone) times.stop(day, taskId, now) else times
        put {
            putString("done", log.toJson())
            putString("times", timeLog.since(oldest()).toJson())
        }
    }

    fun updateTimes(change: (TimeLog) -> TimeLog) = put { putString("times", change(times).since(oldest()).toJson()) }

    /** Id novo para cronograma, tarefa ou feriado; nunca é reutilizado. */
    fun newId(): Int {
        val id = sp.getInt("nextId", 1)
        put { putInt("nextId", id + 1) }
        return id
    }

    private fun oldest() = LocalDate.now().minusDays(KEEP_DAYS)

    private inline fun put(block: SharedPreferences.Editor.() -> Unit) {
        sp.edit().apply(block).commit()
    }

    companion object {
        /** Conclusões e tempos mais antigos que isto são apagados. */
        const val KEEP_DAYS = 60L
    }
}
