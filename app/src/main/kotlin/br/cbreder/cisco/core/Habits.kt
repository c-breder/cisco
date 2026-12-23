package br.cbreder.cisco.core

// Aprendizado por contagem: guarda o que acontece com as tarefas e acha os seus hábitos.
// Tudo fica no celular, junto com as tarefas. "esquece o que aprendeu" apaga este histórico. Port de src/habits.ts.

import java.time.LocalDate
import java.time.LocalDateTime

sealed interface HabitEvent {
    val key: String
    val at: LocalDateTime

    data class Created(override val key: String, override val at: LocalDateTime) : HabitEvent
    data class Scheduled(override val key: String, override val at: LocalDateTime, val due: LocalDateTime) : HabitEvent // você disse a hora
    data class Snoozed(override val key: String, override val at: LocalDateTime, val delayMin: Int) : HabitEvent // adiou X minutos
    data class Done(override val key: String, override val at: LocalDateTime) : HabitEvent
}

const val MAX_EVENTS = 1000
private val STOP = "de da do das dos pra pro para o a os as com no na nos nas me meu minha um uma e em ao que".split(" ").toSet()

// "Ligar pra Ana" e "ligar pra ana" viram a mesma chave: "ligar ana"
fun taskKey(text: String): String =
    fold(text).split(rx("[^a-z0-9]+")).filter { it.isNotEmpty() && it !in STOP }.take(3).joinToString(" ")

fun record(history: MutableList<HabitEvent>, event: HabitEvent) {
    if (event.key.isEmpty()) return
    history.add(event)
    if (history.size > MAX_EVENTS) history.subList(0, history.size - MAX_EVENTS).clear()
}

private fun median(values: List<Int>): Int = values.sorted()[(values.size - 1) / 2]
private fun minutesOfDay(d: LocalDateTime) = d.hour * 60 + d.minute

data class PreferredTime(val hour: Int, val minute: Int, val count: Int)

// Hora que você costuma escolher para esta tarefa (precisa de pelo menos 2 vezes)
fun preferredTime(history: List<HabitEvent>, key: String): PreferredTime? {
    val times = history.filterIsInstance<HabitEvent.Scheduled>().filter { it.key == key }.takeLast(10).map { minutesOfDay(it.due) }
    if (times.size < 2) return null
    val m = Math.round(median(times) / 5.0).toInt() * 5
    return PreferredTime(m / 60 % 24, m % 60, times.size)
}

data class SnoozeHabit(val delayMin: Int, val count: Int)

// Você costuma adiar esta tarefa? (3 vezes ou mais nos últimos 30 dias)
fun snoozeHabit(history: List<HabitEvent>, key: String, now: LocalDateTime): SnoozeHabit? {
    val since = now.minusDays(30)
    val delays = history.filterIsInstance<HabitEvent.Snoozed>().filter { it.key == key && !it.at.isBefore(since) }.map { it.delayMin }
    if (delays.size < 3) return null
    return SnoozeHabit(maxOf(5, Math.round(median(delays) / 5.0).toInt() * 5), delays.size)
}

data class RecurrenceHabit(val repeat: Repeat, val days: Int)

// Você anota isto toda hora? (3 dias diferentes nos últimos 14 dias) -> sugere repetir
fun recurrenceHabit(history: List<HabitEvent>, key: String, now: LocalDateTime): RecurrenceHabit? {
    val since = now.minusDays(14)
    val days = LinkedHashMap<LocalDate, LocalDate>()
    for (e in history) {
        if (e !is HabitEvent.Created || e.key != key || e.at.isBefore(since)) continue
        days[e.at.toLocalDate()] = e.at.toLocalDate()
    }
    if (days.size < 3) return null
    val weekdays = days.values.map { it.dayOfWeek.value % 7 }.toSet()
    val repeat: Repeat = if (weekdays.size == 1) Repeat.Weekly(weekdays.first()) else Repeat.Daily
    return RecurrenceHabit(repeat, days.size)
}

// Resumo para "o que você aprendeu?"
fun summary(history: List<HabitEvent>, now: LocalDateTime, label: (String) -> String): List<String> {
    val keys = history.map { it.key }.distinct()
    val lines = mutableListOf<String>()
    fun pad(n: Int) = n.toString().padStart(2, '0')
    for (key in keys) {
        preferredTime(history, key)?.let { lines.add("- ${label(key)}: você costuma marcar pras ${pad(it.hour)}:${pad(it.minute)} (${it.count} vezes).") }
        snoozeHabit(history, key, now)?.let { lines.add("- ${label(key)}: você costuma adiar uns ${it.delayMin} minutos (${it.count} vezes no último mês).") }
        recurrenceHabit(history, key, now)?.let { lines.add("- ${label(key)}: anotou em ${it.days} dias diferentes nas últimas 2 semanas.") }
    }
    return lines
}
