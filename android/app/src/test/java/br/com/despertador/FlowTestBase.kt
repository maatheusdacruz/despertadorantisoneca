package br.com.despertador

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Before
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate
import java.time.ZoneId

/** Apoio aos testes no Android simulado. O relógio dos avisos começa às 12:00 de hoje. */
abstract class FlowTestBase {
    protected val app: Application = RuntimeEnvironment.getApplication()
    protected val today: LocalDate = LocalDate.now()
    protected val store = TaskStore(app)
    protected val nm = app.getSystemService(NotificationManager::class.java)

    protected fun at(h: Int, m: Int = 0) = today.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    protected fun setClock(h: Int, m: Int = 0) = at(h, m).let { TaskScheduler.clock = { it } }

    protected fun taskAlarm() = shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).scheduledAlarms
        .singleOrNull { shadowOf(it.operation).savedIntent.component?.className == TaskReceiver::class.java.name }

    protected fun fire() = TaskReceiver().onReceive(app, Intent(app, TaskReceiver::class.java))
    protected fun titles() = nm.activeNotifications.map { it.notification.extras.getString(Notification.EXTRA_TITLE) }

    protected fun tapAction(title: String) {
        val action = nm.activeNotifications.flatMap { it.notification.actions.orEmpty().toList() }.first { it.title == title }
        TaskReceiver().onReceive(app, shadowOf(action.actionIntent).savedIntent)
    }

    protected val rules = AlertRules(lateAfterMin = 15, lateEveryMin = 30, lateCount = 2, nudges = listOf(14 * 60, 20 * 60))

    protected fun create(vararg tasks: Task) =
        TaskScheduler.edit(app, store) { store.saveSchedule(Schedule(1, "Rotina", tasks = tasks.toList(), rules = rules)) }

    @Before fun noon() = setClock(12)

    @After fun restoreClock() {
        TaskScheduler.clock = System::currentTimeMillis
    }

    // ------------------------------------------------------------------ telas
    protected fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }

    protected fun MainActivity.root() = window.decorView
    protected fun MainActivity.find(text: String) =
        views(root()).filterIsInstance<TextView>().firstOrNull { it.text.contains(text) } ?: error("Não achei “$text” na tela")
    protected fun MainActivity.tap(text: String) {
        click(find(text))
    }

    /** Clica como o dedo: no próprio texto ou no primeiro pai clicável. */
    protected fun click(view: View) {
        generateSequence(view) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }
    protected fun saveDialog(fill: (Sequence<View>) -> Unit) {
        val dialog = ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        fill(views(dialog.window!!.decorView))
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    protected fun MainActivity.described(text: String) = views(root()).first { it.contentDescription == text }

    protected fun sheetTap(text: String) {
        val dialog = ShadowDialog.getLatestDialog()
        click(views(dialog.window!!.decorView).filterIsInstance<TextView>().first { it.text.contains(text) })
    }
}
