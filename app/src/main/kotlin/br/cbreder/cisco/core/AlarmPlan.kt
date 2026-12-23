package br.cbreder.cisco.core

// Decide QUAIS avisos o Android precisa ter agendados para uma tarefa (sem falar com o Android).
// Port da lógica de src/reminders.ts (NativeReminders): aviso principal, repetidos depois da hora e alarme de despertador das doses.

import java.time.LocalDateTime

const val NAG_MAX_CANCEL = 99 // k vai de 1 até 99 (o próximo dígito já seria outra tarefa, por causa do *100)

fun nagId(taskId: Int, k: Int) = NAG_BASE + taskId * 100 + k

// Um aviso a agendar. repeat != null: ao tocar, o receptor agenda o próximo (diário ou semanal) sozinho.
data class AlarmSpec(
    val id: Int, // também é o id da notificação (taskIdOf(id) devolve a tarefa)
    val at: LocalDateTime,
    val body: String,
    val repeat: Repeat? = null,
    val hour: Int = at.hour,
    val minute: Int = at.minute,
)

object AlarmPlan {
    // Avisos de uma tarefa com hora. Vazio se está feita ou sem hora.
    // nag: depois da hora, repete o aviso até você responder; nagFrom: de onde contar (lembrete de hoje ainda sem resposta)
    fun forTask(task: Task, nag: Boolean, nagFrom: LocalDateTime?, now: LocalDateTime): List<AlarmSpec> {
        val due = task.due
        if (task.done || due == null) return emptyList()
        val body = task.alerts?.first ?: alertText(task.text, task.id)
        val out = mutableListOf<AlarmSpec>()
        if (nag) out += nags(task, nagFrom ?: due, now)
        val repeat = task.repeat
        if (repeat != null) {
            out += AlarmSpec(task.id, nextOccurrence(repeat, due.hour, due.minute, now), body, repeat)
        } else if (due.isAfter(now)) {
            out += AlarmSpec(task.id, due, body)
        }
        return out
    }

    // "Adiar": um aviso avulso, sem mexer na recorrência
    fun once(task: Task, at: LocalDateTime, nag: Boolean, now: LocalDateTime): List<AlarmSpec> {
        val body = task.alerts?.first ?: alertText(task.text, task.id)
        return (if (nag) nags(task, at, now) else emptyList()) + AlarmSpec(SNOOZE_OFFSET + task.id, at, body)
    }

    // Os avisos repetidos depois da hora (só os que ainda não passaram)
    private fun nags(task: Task, from: LocalDateTime, now: LocalDateTime): List<AlarmSpec> {
        val texts = task.alerts?.nags?.takeIf { it.isNotEmpty() }
        return (1..NAG_COUNT).mapNotNull { k ->
            val at = from.plusMinutes(NAG_OFFSETS_MIN[k - 1].toLong())
            if (!at.isAfter(now)) null else AlarmSpec(nagId(task.id, k), at, texts?.get((k - 1) % texts.size) ?: nagText(task.text, k))
        }
    }

    // Só as doses ganham o alarme de despertador (imune ao "balde de uso" do Android)
    fun criticalAt(task: Task, now: LocalDateTime): LocalDateTime? =
        if (task.daily != null && task.repeat == null && !task.done && task.due?.isAfter(now) == true) task.due else null

    fun nagIds(taskId: Int): List<Int> = (1..NAG_MAX_CANCEL).map { nagId(taskId, it) }
    fun mainIds(taskId: Int): List<Int> = listOf(taskId, SNOOZE_OFFSET + taskId)
}
