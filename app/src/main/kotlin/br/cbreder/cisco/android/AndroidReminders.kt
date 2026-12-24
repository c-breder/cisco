package br.cbreder.cisco.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import br.cbreder.cisco.core.AlarmPlan
import br.cbreder.cisco.core.AlarmSpec
import br.cbreder.cisco.core.Diagnosis
import br.cbreder.cisco.core.Reminders
import br.cbreder.cisco.core.Repeat
import br.cbreder.cisco.core.ScheduledAlarm
import br.cbreder.cisco.core.TEST_ID
import br.cbreder.cisco.core.isNag
import br.cbreder.cisco.core.Task
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

// Avisos agendados no próprio sistema (AlarmManager): chegam com o app fechado.
// A lógica de "quais avisos" está em AlarmPlan (testada); aqui só se fala com o Android.
class AndroidReminders(private val ctx: Context) : Reminders {
    private val alarms = ctx.getSystemService(AlarmManager::class.java)
    // O AlarmManager não deixa listar o que está agendado; guardamos à parte (id -> hora) para o "diagnóstico"
    private val registry = ctx.getSharedPreferences("cisco_alarms", Context.MODE_PRIVATE)
    private val zone get() = ZoneId.systemDefault()

    private fun millis(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()
    private fun now() = LocalDateTime.now()

    private fun operation(id: Int, spec: AlarmSpec? = null): PendingIntent {
        val intent = Intent(ctx, AlarmReceiver::class.java)
        if (spec != null) {
            intent.putExtra(AlarmReceiver.EXTRA_ID, spec.id).putExtra(AlarmReceiver.EXTRA_BODY, spec.body)
            when (val r = spec.repeat) {
                Repeat.Daily -> intent.putExtra(AlarmReceiver.EXTRA_REPEAT, "daily")
                is Repeat.Weekly -> intent.putExtra(AlarmReceiver.EXTRA_REPEAT, "weekly").putExtra(AlarmReceiver.EXTRA_WEEKDAY, r.weekday)
                null -> {}
            }
            intent.putExtra(AlarmReceiver.EXTRA_HOUR, spec.hour).putExtra(AlarmReceiver.EXTRA_MINUTE, spec.minute)
            if (spec.nags.isNotEmpty()) intent.putExtra(AlarmReceiver.EXTRA_NAGS, spec.nags.toTypedArray())
        }
        return PendingIntent.getBroadcast(ctx, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun openApp() = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, br.cbreder.cisco.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun arm(spec: AlarmSpec) {
        val at = millis(spec.at)
        registry.edit().putLong(spec.id.toString(), at).apply()
        val op = operation(spec.id, spec)
        if (isNag(spec.id)) {
            // insistência: como despertador (setAlarmClock). O aviso normal é adiado pelo Android em modo de economia
            // (no máximo um a cada ~9 minutos), e 2 minutos só se cumprem assim.
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp()), op)
        } else if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        else alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
    }

    fun disarm(ids: Collection<Int>) {
        val edit = registry.edit()
        for (id in ids) {
            alarms.cancel(operation(id))
            edit.remove(id.toString())
        }
        edit.apply()
        Notifier.cancel(ctx, ids) // cancel só impede os futuros; os que já apareceram na tela ficam até alguém limpar
    }

    fun forget(id: Int) = registry.edit().remove(id.toString()).apply()

    override suspend fun schedule(task: Task, nag: Boolean, nagFrom: LocalDateTime?) {
        cancel(task.id)
        val now = now()
        AlarmPlan.forTask(task, nag, nagFrom, now).forEach(::arm)
        AlarmPlan.criticalAt(task, now)?.let { critical(task.id, millis(it)) }
    }

    override suspend fun scheduleOnce(task: Task, at: LocalDateTime, nag: Boolean) {
        cancelNags(task.id)
        AlarmPlan.once(task, at, nag, now()).forEach(::arm)
    }

    override suspend fun cancelNags(taskId: Int) = disarm(AlarmPlan.nagIds(taskId))

    override suspend fun cancel(taskId: Int) {
        disarm(AlarmPlan.mainIds(taskId) + AlarmPlan.nagIds(taskId))
        alarms.cancel(wakeOperation(taskId)) // sem efeito se essa tarefa nunca teve um (não é dose)
    }

    // Acorda o aparelho exatamente na hora certa, como um despertador de verdade (AlarmManager.setAlarmClock):
    // é o único tipo imune ao "balde de uso" do Android, que pode atrasar por horas o aviso normal de um app parado.
    // Efeito esperado: o iconezinho de despertador aparece na barra de status enquanto o alarme está pendente.
    private fun wakeOperation(id: Int) =
        PendingIntent.getBroadcast(ctx, id, Intent(ctx, WakeReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun critical(id: Int, at: Long) {
        val op = wakeOperation(id)
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, op), op)
    }

    override suspend fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < 31) return
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(intent) } catch (e: Exception) { /* sem tela própria: o diagnóstico explica */ }
    }

    override suspend fun diagnose(): Diagnosis {
        Notifier.ensureChannel(ctx)
        val notifications = if (NotificationManagerCompat.from(ctx).areNotificationsEnabled()) "granted" else "denied"
        val exact = when {
            Build.VERSION.SDK_INT < 31 -> "não se aplica"
            alarms.canScheduleExactAlarms() -> "granted"
            else -> "denied"
        }
        val channel = if (Build.VERSION.SDK_INT < 26) "não se aplica"
        else ctx.getSystemService(android.app.NotificationManager::class.java).getNotificationChannel(CHANNEL)?.let { "importância ${it.importance}" } ?: "não existe"
        val nowMs = System.currentTimeMillis()
        val pending = registry.all.mapNotNull { (k, v) ->
            val at = v as? Long ?: return@mapNotNull null
            if (at < nowMs - 60_000) null else ScheduledAlarm(k.toInt(), LocalDateTime.ofInstant(Instant.ofEpochMilli(at), zone))
        }
        return Diagnosis(true, notifications, exact, channel, pending)
    }

    override suspend fun test(seconds: Int) {
        arm(AlarmSpec(TEST_ID, now().plusSeconds(seconds.toLong()), "Aviso de teste: se você está vendo isto, os avisos estão chegando."))
    }
}
