package br.cbreder.cisco.core

// Decide QUAIS avisos o Android precisa ter agendados para uma tarefa (sem falar com o Android).
// Port da lógica de src/reminders.ts (NativeReminders): aviso principal, repetidos depois da hora e alarme de despertador das doses.

import java.time.LocalDateTime

const val NAG_MAX_CANCEL = 99 // k vai de 1 até 99 (o próximo dígito já seria outra tarefa, por causa do *100)

fun nagId(taskId: Int, k: Int) = NAG_BASE + taskId * 100 + k

// Um aviso a agendar. repeat != null: ao tocar, o receptor agenda o próximo (diário ou semanal) sozinho.
// nags: os textos da insistência. Se não está vazio, quando este aviso toca o receptor já agenda o primeiro aviso repetido
// (e cada repetido agenda o seguinte), de 2 em 2 minutos, até a tarefa ser dada como feita (que cancela tudo).
data class AlarmSpec(
    val id: Int, // também é o id da notificação (taskIdOf(id) devolve a tarefa)
    val at: LocalDateTime,
    val body: String,
    val repeat: Repeat? = null,
    val hour: Int = at.hour,
    val minute: Int = at.minute,
    val nags: List<String> = emptyList(),
)

object AlarmPlan {
    // Textos dos avisos repetidos: os da tarefa, ou os padrões
    fun nagTexts(task: Task): List<String> = task.alerts?.nags?.takeIf { it.isNotEmpty() } ?: (1..4).map { nagText(task.text, it) }

    // Avisos de uma tarefa com hora. Vazio se está feita ou sem hora.
    // nag: se fica insistindo; nagFrom: de onde contar (lembrete de hoje que já tocou e ainda está sem resposta)
    fun forTask(task: Task, nag: Boolean, nagFrom: LocalDateTime?, now: LocalDateTime): List<AlarmSpec> {
        val due = task.due
        if (task.done || due == null) return emptyList()
        val body = task.alerts?.first ?: alertText(task.text, task.id)
        val texts = if (nag) nagTexts(task) else emptyList()
        val out = mutableListOf<AlarmSpec>()
        // já tocou e está sem resposta: recomeça a insistir (o próximo "feito" cancela); se ainda não tocou, a insistência
        // começa sozinha quando o aviso principal tocar
        if (nag) {
            val from = nagFrom ?: due
            if (!from.isAfter(now)) out += nextNag(task.id, 0, texts, nextNagAt(from, now))
        }
        val repeat = task.repeat
        if (repeat != null) {
            out += AlarmSpec(task.id, nextOccurrence(repeat, due.hour, due.minute, now), body, repeat, nags = texts)
        } else if (due.isAfter(now)) {
            out += AlarmSpec(task.id, due, body, nags = texts)
        }
        return out
    }

    // "Adiar": um aviso avulso, sem mexer na recorrência
    fun once(task: Task, at: LocalDateTime, nag: Boolean, now: LocalDateTime): List<AlarmSpec> {
        val body = task.alerts?.first ?: alertText(task.text, task.id)
        return listOf(AlarmSpec(SNOOZE_OFFSET + task.id, at, body, nags = if (nag) nagTexts(task) else emptyList()))
    }

    // Próxima hora de aviso repetido: de NAG_EVERY_MIN em NAG_EVERY_MIN minutos a partir de `from`, a primeira depois de `now`
    fun nextNagAt(from: LocalDateTime, now: LocalDateTime): LocalDateTime {
        val elapsed = java.time.Duration.between(from, now).toMinutes().coerceAtLeast(0)
        return from.plusMinutes((elapsed / NAG_EVERY_MIN + 1) * NAG_EVERY_MIN)
    }

    // O aviso repetido que vem depois do de número k (0 = o aviso principal): o texto muda de um para o outro
    fun nextNag(taskId: Int, k: Int, texts: List<String>, at: LocalDateTime): AlarmSpec {
        val next = k % texts.size + 1
        return AlarmSpec(nagId(taskId, next), at, texts[next - 1], nags = texts)
    }

    // Só as doses ganham o alarme de despertador (imune ao "balde de uso" do Android)
    fun criticalAt(task: Task, now: LocalDateTime): LocalDateTime? =
        if (task.daily != null && task.repeat == null && !task.done && task.due?.isAfter(now) == true) task.due else null

    fun nagIds(taskId: Int): List<Int> = (1..NAG_MAX_CANCEL).map { nagId(taskId, it) }
    fun mainIds(taskId: Int): List<Int> = listOf(taskId, SNOOZE_OFFSET + taskId)
}
