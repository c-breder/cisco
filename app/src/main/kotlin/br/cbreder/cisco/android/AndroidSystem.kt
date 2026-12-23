package br.cbreder.cisco.android

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import br.cbreder.cisco.core.SystemInfo
import br.cbreder.cisco.core.SystemSettings

// Confere e abre as configurações do sistema que fazem os avisos chegarem
class AndroidSystem(private val ctx: Context) : SystemSettings {
    // Fabricante e o que já está liberado
    override suspend fun info(): SystemInfo {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val maker = Build.MANUFACTURER.lowercase()
        return SystemInfo(
            native = true,
            xiaomi = listOf("xiaomi", "redmi", "poco").any { it in maker },
            batteryOk = pm.isIgnoringBatteryOptimizations(ctx.packageName),
            notificationsOk = NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
        )
    }

    // Janela do Android: "Permitir que o app rode em segundo plano?"
    override suspend fun requestBattery() {
        val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
        if (!open(ask) && !open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) appDetails()
    }

    // Xiaomi: tela de "Início automático"; nos outros, a tela do app
    override suspend fun openAutostart() {
        val miui = Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
        if (!open(miui)) appDetails()
    }

    // Notificações do app (no Xiaomi é onde fica "Notificações flutuantes")
    override suspend fun openNotifications() {
        val notif = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        if (!open(notif)) appDetails()
    }

    private fun appDetails() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))

    private fun open(intent: Intent): Boolean = try {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
