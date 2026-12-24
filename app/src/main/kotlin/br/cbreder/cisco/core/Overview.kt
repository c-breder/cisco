package br.cbreder.cisco.core

import java.time.LocalDateTime

// O que a página "Tarefas" mostra: as rotinas de todo dia e os lembretes, já organizados para a tela.

enum class TaskGroup(val title: String) {
    OVERDUE("Atrasados"),
    TODAY("Hoje"),
    TOMORROW("Amanhã"),
    LATER("Depois"),
    UNDATED("Sem hora"),
}

class TaskRow(
    val id: Int,
    val text: String, // "Passar na farmácia"
    val whenText: String, // "hoje às 17:00 (daqui a 1 hora)", "todo dia às 08:00" ou "sem hora"
    val whenInput: String, // o que aparece no campo de edição ("amanhã às 9h" fica vazio se não tem hora)
    val group: TaskGroup,
    val repeats: Boolean,
    val timer: Boolean,
)

class RoutineRow(
    val config: DailyConfig,
    val key: String,
    val times: List<String>, // "08:00", "13:00"...
    val lastCut: Boolean, // a última dose passaria das 21h e não é marcada
    val takenToday: Int,
)

class Overview(val routines: List<RoutineRow>, val tasks: List<TaskRow>)

// Horários de cada dose de uma rotina: 1º aviso + intervalo. A última não passa das 21h (cut = true se foi cortada).
fun routineTimes(c: DailyConfig): Pair<List<String>, Boolean> {
    val minutes = (0 until c.doses).map { c.firstHour * 60 + c.firstMinute + it * (c.intervalHours ?: 0) * 60 }
    val cut = c.doses > 1 && minutes.last() > LAST_DOSE_HOUR * 60
    val shown = (if (cut) minutes.dropLast(1) else minutes).map { hhmm(LocalDateTime.of(2000, 1, 1, (it / 60) % 24, it % 60)) }
    return shown to cut
}

fun joinTimes(times: List<String>): String =
    if (times.size <= 1) times.firstOrNull().orEmpty() else times.dropLast(1).joinToString(", ") + " e " + times.last()
