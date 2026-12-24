package br.com.despertador

import android.app.Activity

/** Telas do app. As que têm [tab] próprio aparecem na barra de baixo; as outras abrem por cima de uma delas. */
enum class Place(val title: String = "", val icon: Int = 0) {
    ALARMS("Alarmes", R.drawable.ic_nav_alarm),
    TASKS("Tarefas", R.drawable.ic_nav_tasks),
    SCHEDULES("Cronogramas", R.drawable.ic_nav_schedules),
    SETTINGS("Ajustes", R.drawable.ic_nav_settings),
    SCHEDULE, TASK, WEEK, DAYS_OFF, COMPUTER, TEST;

    val isTab: Boolean get() = icon != 0
}

/** Uma tela aberta; [id] é o do cronograma ou da tarefa, quando a tela trata de um. */
data class Screen(val place: Place, val id: Int = 0) {
    fun encode() = "${place.name}:$id"

    companion object {
        fun decode(s: String): Screen? = runCatching { s.split(":").let { Screen(Place.valueOf(it[0]), it[1].toInt()) } }.getOrNull()
    }
}

/** O que uma tela pode pedir à [MainActivity]. */
interface Nav {
    val activity: Activity

    /** Abre por cima da atual (ou troca de aba, se for uma). */
    fun open(place: Place, id: Int = 0)
    fun back()

    /** Redesenha a tela atual com os dados gravados. */
    fun refresh()
}
