package br.cbreder.cisco.core

// Coisas de todo dia que o Cisco pergunta ao abrir o app (remédio de TDAH de manhã, à tarde e à noite).
// Para pôr outra coisa diária, é só acrescentar na lista DAILY. Port de src/daily.ts.

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

enum class Period { MORNING, AFTERNOON, NIGHT }

class DailyCheck(
    val key: String,
    val name: String, // "remédio de TDAH"
    val task: String, // texto do lembrete de "me lembre em 10 minutos"
    val verb: String, // pretérito, primeira pessoa: "tomei" / "não tomei"
    val doses: Int, // quantas doses por dia (ex.: 3); conta por dose, não por nome de período (ver slotDay)
    val question: (LocalDateTime) -> String, // a hora usada é a de agora (ou a do lembrete que tocou), nunca guardada
    val intervalHours: Int? = null, // depois de uma dose, lembra da próxima nesse intervalo (não depois da última do dia)
    val firstHour: Int? = null, // depois da última dose do dia, agenda a 1ª dose de amanhã nessa hora
    val lastHour: Int? = null, // a última dose do dia não passa dessa hora (21 = até 21h00): se ela cairia depois, a de agora é a última e não se marca outra hoje
)

fun periodName(p: Period): String = when (p) {
    Period.MORNING -> "da manhã"
    Period.AFTERNOON -> "da tarde"
    Period.NIGHT -> "da noite"
}

val DAILY: List<DailyCheck> = listOf(
    DailyCheck(
        key = "tdah",
        name = "remédio de TDAH",
        task = "tomar o remédio de TDAH",
        verb = "tomei",
        doses = 3,
        question = { at -> "Já tomou o remédio de TDAH ${periodName(periodOf(at))}?" },
        intervalHours = 5,
        firstHour = 8,
        lastHour = 21,
    ),
)

fun dailyCheck(key: String): DailyCheck? = DAILY.find { it.key == key }

// Dia local no formato AAAA-MM-DD
fun dayKey(d: LocalDate): String = d.toString()

// manhã 5h-11h59, tarde 12h-17h59, noite 18h-4h59
fun periodOf(d: LocalDateTime): Period = when (d.hour) {
    in 5..11 -> Period.MORNING
    in 12..17 -> Period.AFTERNOON
    else -> Period.NIGHT
}

fun greeting(p: Period): String = when (p) {
    Period.MORNING -> "Bom dia"
    Period.AFTERNOON -> "Boa tarde"
    Period.NIGHT -> "Boa noite"
}

// Dia da dose (AAAA-MM-DD). A madrugada (0h-4h59) ainda conta pro dia anterior (bate com a "noite" de antes).
fun slotDay(d: LocalDateTime): String = dayKey(if (d.hour < 5) d.toLocalDate().minusDays(1) else d.toLocalDate())

// Identifica a dose pelo número dela no dia (1ª, 2ª, 3ª...), não pelo nome do período.
// (Com o nome, se a dose da manhã fosse cedo, a conta de X em X horas chegava na 3ª dose ainda de tarde
// e a dose real da noite nunca era perguntada. O nome do período é calculado na hora de perguntar.)
fun doseSlot(day: String, n: Int): String = "$day:$n"
fun slotDayOf(slot: String): String = slot.substringBefore(":")
fun doseNumberOfSlot(slot: String): Int = slot.substringAfter(":").toInt()

// Dia seguinte a "day" (AAAA-MM-DD), numa hora fixa. Usado para agendar a 1ª dose de amanhã
// depois da última dose de hoje (em vez de "intervalHours" depois, que cairia de madrugada).
fun nextDayAt(day: String, hour: Int): LocalDateTime = LocalDateTime.of(LocalDate.parse(day).plusDays(1), LocalTime.of(hour, 0))

// A dose n é a última do dia? Sim se já é a de número `doses`, ou se a próxima (`next`) é a última dose e passaria da hora-limite.
// O limite só cancela a última dose: as anteriores são agendadas normalmente, mesmo tarde.
fun isLastDose(c: DailyCheck, n: Int, next: LocalDateTime): Boolean {
    if (n >= c.doses) return true
    val limit = c.lastHour ?: return false
    if (n + 1 < c.doses) return false
    return next.isAfter(LocalDateTime.of(LocalDate.parse(slotDay(next)), LocalTime.of(limit, 0)))
}

// Quando tomou: uma hora que já passou, ou uma hora que ainda não chegou hoje.
sealed interface Taken {
    data class At(val time: LocalDateTime) : Taken
    data object Future : Taken
}

// Quando tomou, pelo resto da frase depois de "tomei": "às 14h", "8:30", "há 2 horas", "faz 30 min", "agora".
// null = não falou hora (vale agora); Future = hora que ainda não chegou hoje.
fun takenAt(rest: String, now: LocalDateTime): Taken? {
    val ago = rest matchOf """\b(?:ha|faz)\s+(\d+|uma|meia)\s*(h|hr|hrs|hora|horas|min|mins|minuto|minutos)\b"""
    if (ago != null) {
        val n = when (val w = ago.groupValues[1]) { "uma" -> 1.0; "meia" -> 0.5; else -> w.toDouble() }
        val ms = if (ago.groupValues[2].startsWith("h")) n * 3_600_000 else n * 60_000
        return Taken.At(now.minus(ms.toLong(), ChronoUnit.MILLIS))
    }
    val clock = (rest matchOf """(?:^|\s)(?:as\s+|a\s+)?(\d{1,2})(?:\s*(?:h|:)\s*(\d{2})?|\s*horas?\b)""")
        ?: (rest matchOf """(?:^|\s)as\s+(\d{1,2})\b""") // "às 2"
        ?: return null
    val h = clock.groupValues[1].toInt()
    val min = (if (clock.groups.size > 2) clock.groups[2]?.value?.toInt() else null) ?: 0
    if (h > 23 || min > 59) return null
    val soon = now.plusMinutes(5) // relógio do celular um pouco atrasado
    val at = LocalDateTime.of(now.toLocalDate(), LocalTime.of(h, min))
    if (at.isAfter(soon)) return Taken.Future
    // "tomei às 2" às 15h = 14h: entre 2h e 14h, fica a mais recente que já passou
    val pm = at.plusHours(12)
    return Taken.At(if (h < 12 && !pm.isAfter(soon)) pm else at)
}
