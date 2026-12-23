package br.cbreder.cisco.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.cbreder.cisco.core.AlarmSpec
import br.cbreder.cisco.core.Repeat
import br.cbreder.cisco.core.isNag
import br.cbreder.cisco.core.nextOccurrence
import br.cbreder.cisco.core.taskIdOf
import java.time.LocalDateTime

// Chega na hora certa: mostra o aviso e, se for diário/semanal, já deixa o próximo agendado.
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, -1)
        if (id < 0) return
        val body = intent.getStringExtra(EXTRA_BODY) ?: "Hora de uma tarefa."
        Notifier.show(context, id, body)

        val reminders = (context.applicationContext as br.cbreder.cisco.CiscoApp).reminders
        val repeat = when (intent.getStringExtra(EXTRA_REPEAT)) {
            "daily" -> Repeat.Daily
            "weekly" -> Repeat.Weekly(intent.getIntExtra(EXTRA_WEEKDAY, 0))
            else -> null
        }
        if (repeat != null) {
            val hour = intent.getIntExtra(EXTRA_HOUR, 8)
            val minute = intent.getIntExtra(EXTRA_MINUTE, 0)
            reminders.arm(AlarmSpec(id, nextOccurrence(repeat, hour, minute, LocalDateTime.now().plusMinutes(1)), body, repeat, hour, minute))
        } else {
            reminders.forget(id)
        }
        ReminderEvents.onFired?.invoke(taskIdOf(id), isNag(id))
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_BODY = "body"
        const val EXTRA_REPEAT = "repeat"
        const val EXTRA_WEEKDAY = "weekday"
        const val EXTRA_HOUR = "hour"
        const val EXTRA_MINUTE = "minute"
    }
}

// Não precisa fazer nada ao disparar: só existir já tira o app do modo parado na hora certa
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {}
}
