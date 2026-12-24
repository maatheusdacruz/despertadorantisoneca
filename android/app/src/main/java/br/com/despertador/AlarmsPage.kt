package br.com.despertador

import android.view.Gravity
import android.view.View
import com.google.android.material.materialswitch.MaterialSwitch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Aba Alarmes. */
class AlarmsPage(private val nav: Nav, private val store: Store, private val issues: Issues) {
    private val ctx = nav.activity

    fun build(): View = with(ctx) {
        val now = System.currentTimeMillis()
        val alarms = store.alarms
        page("Alarmes", action = softButton("+ Novo") { edit(null) }.apply { contentDescription = "Novo alarme" }) {
            val next = Alarm.next(alarms, now)
            addSpaced(hint(next?.let { (a, at) -> "Próximo ${formatWhen(at)}" + if (a.label.isEmpty()) "" else " · ${a.label}" }
                ?: "Nenhum alarme ativo"), 0)
            store.verifyAt.takeIf { it > 0 }?.let { addSpaced(notice("Verificação pendente ${formatWhen(it)}", warn), 12) }
            if (issues.all().any { it.blocksRinging }) {
                addSpaced(notice("Há pendências que impedem o alarme de tocar direito. Toque para ver.", danger) { nav.open(Place.SETTINGS) }, 12)
            }
            if (alarms.isEmpty()) {
                addSpaced(hint("Crie quantos alarmes quiser: por dias da semana, numa data ou num período."), 24)
            }
            for (a in alarms.sortedWith(Alarm.DISPLAY_ORDER)) addSpaced(alarmCard(a, now), 12)
        }
    }

    private fun edit(alarm: Alarm?) = AlarmEditor(ctx, store, alarm) { nav.refresh() }.show()

    private fun alarmCard(a: Alarm, now: Long): View = with(ctx) {
        val nextAt = a.nextTrigger(now)
        val active = a.enabled && nextAt != null
        val state = when {
            nextAt == null -> "Encerrado (data já passou)"
            !a.enabled -> "Desativado"
            else -> "Toca ${formatWhen(nextAt)}"
        }
        card {
            addView(horizontal {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(12), dp(16), dp(12))
                addView(column {
                    addView(text(a.timeText, 40f, if (active) ink else muted))
                    if (a.label.isNotEmpty()) addView(text(a.label, 16f, if (active) ink else muted, bold = true))
                    addView(text(a.describe(), 14f, muted))
                    addView(text(state, 14f, if (active) accent else muted))
                }, weighted())
                addView(MaterialSwitch(ctx).apply {
                    contentDescription = "Ativar alarme das ${a.timeText}"
                    isChecked = a.enabled
                    setOnCheckedChangeListener { _, on -> post { toggle(a, on) } }
                })
                setOnClickListener { edit(a) }
            })
        }
    }

    private fun toggle(a: Alarm, on: Boolean) {
        if (on && a.nextTrigger(System.currentTimeMillis()) == null) {
            ctx.toast("Esse alarme não tem mais datas futuras. Toque nele para mudar a data.")
        } else {
            store.saveAlarm(a.copy(enabled = on))
            Scheduler.scheduleNext(ctx, store)
        }
        nav.refresh()
    }

    /** "hoje às 07:00", "amanhã às 07:00" ou "qua, 10/12 às 07:00". */
    private fun formatWhen(millis: Long): String {
        val t = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        val today = LocalDate.now()
        val time = t.toLocalTime().format(HHMM)
        return when (t.toLocalDate()) {
            today -> "hoje às $time"
            today.plusDays(1) -> "amanhã às $time"
            else -> "${Alarm.shortName(t.dayOfWeek).lowercase()}, ${t.toLocalDate().format(DDMM)} às $time"
        }
    }
}

val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
val DDMM: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
