package br.cbreder.cisco.core

// Datas e horas em português, do jeito que se fala ("amanhã às 09:00", "sexta (20/11) às 14:00"). Port de src/format.ts.

import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

private val WEEKDAY_NAMES = listOf("domingo", "segunda", "terça", "quarta", "quinta", "sexta", "sábado")

private fun pad(n: Int) = n.toString().padStart(2, '0')
fun hhmm(d: LocalDateTime) = "${pad(d.hour)}:${pad(d.minute)}"
private fun ddmm(d: LocalDateTime) = "${pad(d.dayOfMonth)}/${pad(d.monthValue)}"
private fun dow0(d: LocalDateTime) = d.dayOfWeek.value % 7 // domingo = 0

private fun dayDiff(a: LocalDateTime, b: LocalDateTime): Int = ChronoUnit.DAYS.between(b.toLocalDate(), a.toLocalDate()).toInt()

fun formatWhen(due: LocalDateTime, now: LocalDateTime): String {
    val diff = dayDiff(due, now)
    val time = "às ${hhmm(due)}"
    return when {
        diff == 0 -> "hoje $time"
        diff == 1 -> "amanhã $time"
        diff == -1 -> "ontem $time"
        diff in 2..6 -> "${WEEKDAY_NAMES[dow0(due)]} (${ddmm(due)}) $time"
        else -> {
            val year = if (due.year != now.year) "/${due.year}" else ""
            "${ddmm(due)}$year $time"
        }
    }
}

fun formatRepeat(repeat: Repeat, due: LocalDateTime): String = when (repeat) {
    Repeat.Daily -> "todo dia às ${hhmm(due)}"
    is Repeat.Weekly -> {
        val name = WEEKDAY_NAMES[repeat.weekday]
        val every = if (repeat.weekday == 0 || repeat.weekday == 6) "todo" else "toda"
        "$every $name às ${hhmm(due)}"
    }
}
