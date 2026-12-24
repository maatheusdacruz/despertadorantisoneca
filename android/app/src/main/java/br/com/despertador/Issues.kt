package br.com.despertador

import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

/** Uma pendência de permissão ou pareamento e como resolvê-la. */
class Issue(val text: String, val blocksRinging: Boolean, val fix: () -> Unit)

/** Confere o que falta para alarmes e avisos funcionarem. */
class Issues(private val nav: Nav, private val store: Store, private val requestPermissions: (Array<String>) -> Unit) {
    fun all(): List<Issue> = with(nav.activity) { buildList {
        if (!getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
            add(Issue("Notificações bloqueadas (sem elas a tela do alarme não abre e as tarefas não avisam)", true) {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            })
        }
        if (Build.VERSION.SDK_INT >= 37 && !granted(LOCAL_NETWORK)) {
            add(Issue("Sem acesso à rede local (não consigo falar com o computador)", false) {
                requestPermissions(arrayOf(LOCAL_NETWORK))
            })
        }
        if (Build.VERSION.SDK_INT >= 34 && !getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
            add(Issue("Notificações em tela cheia desativadas", true) {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            })
        }
        if (!Scheduler.canScheduleExact(nav.activity)) {
            add(Issue("Alarmes exatos não permitidos", true) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            })
        }
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            add(Issue("Otimização de bateria ativa (pode atrasar ou matar o alarme)", false) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            })
        }
        if (!store.isPaired) add(Issue("Celular ainda não pareado com o computador", false) { nav.open(Place.COMPUTER) })
    } }

    fun granted(permission: String) = nav.activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
