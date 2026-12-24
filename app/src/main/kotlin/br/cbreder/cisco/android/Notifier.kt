package br.cbreder.cisco.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import br.cbreder.cisco.MainActivity
import br.cbreder.cisco.R
import br.cbreder.cisco.core.TEST_ID
import br.cbreder.cisco.core.taskIdOf

// Canal com importância máxima (aparece como janela no topo da tela), com som de alarme e vibração longa.
// O Android não deixa mudar som e vibração de um canal que já existe, então a versão 2 é um canal novo
// (o "lembretes" antigo é apagado).
const val CHANNEL = "lembretes_v2"
private const val OLD_CHANNEL = "lembretes"

// espera 0, vibra 1,5 s, pausa 0,4 s, vibra 1,5 s, pausa 0,4 s, vibra 1,5 s
private val LONG_VIBRATION = longArrayOf(0, 1500, 400, 1500, 400, 1500)
private const val TITLE = "Cisco"

object Notifier {
    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel(OLD_CHANNEL)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        // som do despertador (toca no volume de alarme, mesmo com o celular no silencioso)
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Lembretes", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Avisos na hora das tarefas, repetidos de 2 em 2 minutos até você dizer feito"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(sound, attrs)
                enableVibration(true)
                vibrationPattern = LONG_VIBRATION
                enableLights(true)
            },
        )
    }

    // Botões "Feito" e "Adiar 10 min" abrem o app com a ação (o Brain responde na conversa, como no app web)
    private fun action(ctx: Context, id: Int, taskId: Int, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java)
            .setAction("br.cbreder.cisco.$action.$id")
            .putExtra(MainActivity.EXTRA_TASK, taskId)
            .putExtra(MainActivity.EXTRA_ACTION, action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun show(ctx: Context, id: Int, body: String) {
        ensureChannel(ctx)
        val taskId = taskIdOf(id)
        val builder = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_cisco)
            .setContentTitle(TITLE)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(false) // cada aviso repetido faz barulho e vibra de novo
            .setAutoCancel(true)
        if (id == TEST_ID) {
            builder.setContentIntent(action(ctx, id, 0, "open", id * 4))
        } else {
            builder.setContentIntent(action(ctx, id, taskId, "open", id * 4))
                .addAction(0, "Feito", action(ctx, id, taskId, "done", id * 4 + 1))
                .addAction(0, "Adiar 10 min", action(ctx, id, taskId, "snooze", id * 4 + 2))
        }
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(id, builder.build())
        } catch (e: SecurityException) {
            // sem permissão de notificação: o "diagnóstico" avisa
        }
    }

    fun cancel(ctx: Context, ids: Collection<Int>) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        ids.forEach { nm.cancel(it) }
    }
}
