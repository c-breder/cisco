package br.cbreder.cisco.core

// Coisas de todo dia que o Cisco pergunta ao abrir o app (remédio de TDAH de manhã, à tarde e à noite).
// Para pôr outra coisa diária, é só acrescentar na lista DAILY. Port de src/daily.ts.

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

enum class Period { MORNING, AFTERNOON, NIGHT }

// Uma rotina de todo dia que você configurou ("tomar remédio de TDAH", 3 vezes, 1º aviso às 8h, de 5 em 5 horas).
// É isto que fica salvo na memória; o DailyCheck abaixo é derivado dela.
data class DailyConfig(
    val task: String, // como você descreveu, começando por um verbo no infinitivo: "tomar remédio de TDAH"
    val doses: Int, // quantas vezes por dia
    val firstHour: Int, // hora do 1º aviso do dia
    val firstMinute: Int = 0,
    val intervalHours: Int? = null, // de quantas em quantas horas são os outros avisos (null se é uma vez só por dia)
    val key: String? = null, // identificador; se faltar, sai do texto da tarefa
)

class DailyCheck(
    val key: String,
    val name: String, // "remédio de TDAH" (o que vem depois do verbo)
    val task: String, // "tomar remédio de TDAH": texto do lembrete
    val verb: String, // pretérito, primeira pessoa: "tomei" / "bebi"
    val doses: Int, // quantas doses por dia (ex.: 3); conta por dose, não por nome de período (ver slotDay)
    val question: (LocalDateTime) -> String, // a hora usada é a de agora (ou a do lembrete que tocou), nunca guardada
    val intervalHours: Int? = null, // depois de uma dose, lembra da próxima nesse intervalo (não depois da última do dia)
    val firstHour: Int? = null, // depois da última dose do dia, agenda a 1ª dose de amanhã nessa hora
    val firstMinute: Int = 0,
    val lastHour: Int? = null, // a última dose do dia não passa dessa hora (21 = até 21h00): se ela cairia depois, a de agora é a última e não se marca outra hoje
) {
    val infinitive: String get() = task.substringBefore(" ")
}

fun periodName(p: Period): String = when (p) {
    Period.MORNING -> "da manhã"
    Period.AFTERNOON -> "da tarde"
    Period.NIGHT -> "da noite"
}

const val LAST_DOSE_HOUR = 21

// Terceira pessoa do pretérito, para a pergunta ("Já tomou ...?"): tomar -> tomou, beber -> bebeu, fazer -> fez
private val IRREGULAR_3 = mapOf(
    "fazer" to "fez", "ir" to "foi", "por" to "pôs", "ter" to "teve", "ver" to "viu", "dar" to "deu", "estar" to "esteve",
    "trazer" to "trouxe", "dizer" to "disse", "poder" to "pôde", "querer" to "quis", "ler" to "leu", "vir" to "veio", "sair" to "saiu", "ser" to "foi",
)

fun thirdPersonPast(verb: String): String {
    val v = fold(verb)
    IRREGULAR_3[v]?.let { return it }
    return when {
        v.endsWith("ar") -> v.dropLast(2) + "ou"
        v.endsWith("er") -> v.dropLast(2) + "eu"
        v.endsWith("ir") -> v.dropLast(2) + "iu"
        else -> v
    }
}

// "tomar remédio de TDAH" tem verbo no infinitivo? (primeira palavra terminando em ar/er/ir/or, com 4+ letras)
fun startsWithInfinitive(text: String): Boolean {
    val first = fold(text.trim().substringBefore(" "))
    return first.length >= 4 && (first.endsWith("ar") || first.endsWith("er") || first.endsWith("ir") || first == "por") && firstPersonPast(first) != null
}

fun DailyConfig.toCheck(): DailyCheck {
    val words = task.trim()
    val inf = words.substringBefore(" ")
    val rest = words.substringAfter(" ", "").trim()
    val name = rest.ifEmpty { words }
    val past3 = thirdPersonPast(inf)
    return DailyCheck(
        key = key ?: fold(words).replace(Regex("[^a-z0-9]+"), "_").trim('_'),
        name = name,
        task = words,
        verb = firstPersonPast(inf) ?: "fiz",
        doses = doses,
        question = { at -> (if (rest.isEmpty()) "Já $past3" else "Já $past3 $rest") + " ${periodName(periodOf(at))}?" },
        intervalHours = intervalHours,
        firstHour = firstHour,
        firstMinute = firstMinute,
        lastHour = LAST_DOSE_HOUR,
    )
}

// Hora do dia escrita por você: "8h", "8:30", "8h30", "às 8", "8 da manhã", "9 da noite"
fun parseClock(text: String): Pair<Int, Int>? {
    val f = fold(text)
    val m = Regex("""(\d{1,2})(?:\s*(?:h|:|horas?)\s*(\d{2})?)?""").find(f) ?: return null
    var h = m.groupValues[1].toInt()
    val min = m.groupValues[2].toIntOrNull() ?: 0
    if (("noite" in f || "tarde" in f) && h in 1..11) h += 12
    if (h > 23 || min > 59) return null
    return h to min
}

// Quantas vezes: "3", "3 vezes", "três", "uma vez"
fun parseCount(text: String): Int? {
    val f = fold(text)
    Regex("""\b(\d{1,2})\b""").find(f)?.let { return it.groupValues[1].toInt().takeIf { n -> n in 1..12 } }
    val words = mapOf("um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6, "sete" to 7, "oito" to 8)
    return f.split(Regex("""\W+""")).firstNotNullOfOrNull { words[it] }
}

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
fun nextDayAt(day: String, hour: Int, minute: Int = 0): LocalDateTime = LocalDateTime.of(LocalDate.parse(day).plusDays(1), LocalTime.of(hour, minute))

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
