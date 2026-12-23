package br.cbreder.cisco.core

// Entende "quando" em português, por regras (sem IA, offline).
// Recebe o texto e o "agora"; devolve a tarefa limpa e a data/recorrência encontradas.
// Port de src/parser.ts do Cisco web. Horários são locais (LocalDateTime).

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

sealed interface Repeat {
    data object Daily : Repeat
    data class Weekly(val weekday: Int) : Repeat // 0 = domingo ... 6 = sábado
}

data class ParseResult(
    val task: String, // texto da tarefa, sem as expressões de tempo
    val due: LocalDateTime?, // próxima vez em que deve lembrar
    val repeat: Repeat?,
    val defaultTime: Boolean, // true se a hora não foi dita e foi usada a padrão (9h)
    val found: Boolean, // achou alguma expressão de tempo
    val relativeMs: Long?, // "daqui a 5 min": tempo contado a partir da mensagem (temporizador)
)

const val DEFAULT_HOUR = 9
private val PERIOD_HOURS = mapOf("manha" to 9, "tarde" to 15, "noite" to 20)
private val WEEKDAYS = listOf("domingo", "segunda", "terca", "quarta", "quinta", "sexta", "sabado")
private val NUMBER_WORDS = mapOf(
    "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6,
    "sete" to 7, "oito" to 8, "nove" to 9, "dez" to 10, "quinze" to 15, "vinte" to 20, "trinta" to 30, "quarenta" to 40,
)

// Tira acentos mantendo o mesmo tamanho do texto (para cortar o original nas mesmas posições)
private val FOLD = mapOf(
    'á' to 'a', 'à' to 'a', 'â' to 'a', 'ã' to 'a', 'ä' to 'a', 'é' to 'e', 'ê' to 'e', 'è' to 'e',
    'í' to 'i', 'î' to 'i', 'ó' to 'o', 'ô' to 'o', 'õ' to 'o', 'ò' to 'o', 'ú' to 'u', 'ü' to 'u', 'û' to 'u', 'ç' to 'c',
)

fun fold(text: String): String {
    val out = StringBuilder(text.length)
    for (ch in text) {
        val low = ch.lowercaseChar()
        out.append(FOLD[low] ?: low)
    }
    return out.toString()
}

private fun toNumber(word: String): Int? =
    if (word.isNotEmpty() && word.all { it in '0'..'9' }) word.toIntOrNull() else NUMBER_WORDS[word]

private data class Span(val start: Int, val end: Int)

// Temporizador: "daqui a 5 minutos", "daqui 5 min", "em 10 min", "5 minutos", "1h30", "1 hora e meia", "30 segundos"
private const val REL_PREFIX = """(da?(?:qu|k)i(?:\s+a)?|em|dentro\s+de|timer\s+(?:de\s+)?)"""
private const val REL_UNIT = """(segundos?|segs?|minutos?|mins?|horas?|hrs?|hs|h\s+horas?|h|dias?)""" // "1h hora": erro comum de digitação
private val REL = Regex(
    """(?<![\w:/])(?:$REL_PREFIX\s*)?(\d+|[a-z]+)\s*$REL_UNIT?(?:\s*(?:e\s+)?(meia|\d+)\s*(minutos?|mins?|segundos?|segs?)?)?(?![\w:/])"""
)

private fun unitMs(u: String): Long = when {
    u.startsWith("s") -> 1000L
    u.startsWith("m") -> 60_000L
    u.startsWith("d") -> 86_400_000L
    else -> 3_600_000L
}

// No começo da frase: "1h", "1h hora", "1 hora", "2 horas", "1h30", "1h e 30 min" (sem "às")
private val LEADING_HOURS =
    Regex("""^(\d|um|uma|dois|duas|tres|quatro)\s*(?:h(?:\s+horas?)?|horas?|hrs?)(?:\s*(?:e\s+)?(\d{1,2})\s*(?:min(?:utos?)?)?)?(?=[\s,.:;-]|$)""")

private data class Relative(val ms: Long, val start: Int, val end: Int)

// Devolve a duração em ms e o trecho, ou null
private fun findRelative(text: String): Relative? {
    var from = 0
    while (from <= text.length) {
        val m = REL.find(text, from) ?: return null
        // se o trecho não servir, tenta de novo a partir da letra seguinte (a palavra pode ter "engolido" o número)
        from = m.range.first + 1
        val whole = m.value
        val prefix = m.groups[1]?.value
        val num = m.groups[2]!!.value
        val unit = m.groups[3]?.value
        val extra = m.groups[4]?.value
        val extraUnit = m.groups[5]?.value
        val n = toNumber(num)
        if (n == null || n == 0) continue
        var ms: Long
        if (unit == null) {
            // "daqui a 5" sem unidade = minutos; só com "daqui" e número em algarismos
            if (prefix == null || !prefix.startsWith("d") || !num.all { it in '0'..'9' } || extra != null) continue
            ms = n * 60_000L
        } else {
            // sem "daqui"/"em": só minutos e segundos ("5 minutos"); "15h" e "2 dias" soltos são outra coisa
            if (prefix == null && !(unit.startsWith("s") || unit.startsWith("m"))) continue
            ms = n * unitMs(unit)
            if (extra == "meia") {
                ms += unitMs(unit) / 2
            } else if (extra != null) {
                val sub = when {
                    extraUnit != null -> unitMs(extraUnit)
                    unit.startsWith("h") -> 60_000L
                    unit.startsWith("m") -> 1000L
                    else -> 0L
                }
                if (sub == 0L || sub >= unitMs(unit)) continue
                ms += extra.toLong() * sub
            }
        }
        return Relative(ms, m.range.first, m.range.first + whole.length)
    }
    return null
}

// "5 minutos", "1 hora e 30 minutos", "30 segundos"
fun formatDuration(ms: Long): String {
    val parts = mutableListOf<String>()
    val units = listOf(
        Triple(86_400_000L, "dia", "dias"), Triple(3_600_000L, "hora", "horas"),
        Triple(60_000L, "minuto", "minutos"), Triple(1000L, "segundo", "segundos"),
    )
    var rest = Math.round(ms / 1000.0) * 1000
    for ((size, one, many) in units) {
        val n = rest / size
        if (n > 0) parts.add("$n ${if (n == 1L) one else many}")
        rest -= n * size
    }
    return when {
        parts.size > 1 -> parts.dropLast(1).joinToString(", ") + " e " + parts.last()
        parts.size == 1 -> parts[0]
        else -> "0 minutos"
    }
}

private const val WD = """(segunda|terca|quarta|quinta|sexta|sabado|domingo)(?:[- ]feira)?s?"""

// JS "new Date(y, m, d)" deixa o dia/mês estourar para o seguinte; aqui também.
private fun rollDate(year: Int, month0: Int, day: Int): LocalDate =
    LocalDate.of(year, 1, 1).plusMonths(month0.toLong()).plusDays(day - 1L)

private val DOW0 = { d: LocalDate -> d.dayOfWeek.value % 7 } // domingo = 0

fun parseWhen(input: String, now: LocalDateTime): ParseResult {
    val original = input.trim()
    val text = fold(original)
    val cut = mutableListOf<Span>()
    fun take(m: MatchResult) { cut.add(Span(m.range.first, m.range.last + 1)) }
    fun find(re: Regex): MatchResult? = re.find(text)?.also { take(it) }

    var repeat: Repeat? = null
    var date: LocalDate? = null // dia quando há data
    var deltaMs: Long? = null // "daqui a N minutos"
    var hour: Int? = null
    var minute = 0

    // --- recorrência: "todo dia", "todos os dias", "toda segunda", "todas as sextas"
    // (também com erro de digitação ou abreviado: "todo di", "td dia", "tds os dias", e "diariamente")
    var periodHour: Int? = null // "todas as manhãs" sem hora: a hora do período
    var m = find(Regex("""\b(?:tod[oa]s?|tds?)\s+(?:as\s+|os\s+|a\s+)?(manhas?|tardes?|noites?)\b"""))
    if (m != null) {
        repeat = Repeat.Daily
        periodHour = PERIOD_HOURS[m.groupValues[1].removeSuffix("s")]
    } else {
        m = find(Regex("""\b(?:tod[oa]s?|tds?)\s+(?:os\s+|as\s+|o\s+|a\s+)?(?:(dias?|di)|$WD)\b"""))
        if (m != null) {
            repeat = if (m.groups[1] != null) Repeat.Daily else Repeat.Weekly(WEEKDAYS.indexOf(m.groupValues[2]))
        } else if (find(Regex("""\bdiariamente\b""")) != null) {
            repeat = Repeat.Daily
        }
    }

    // --- relativo, contado a partir da mensagem: "daqui a 2 horas", "daqui 5 min", "em 30 minutos", "daqui a meia hora"
    m = find(Regex("""\b(?:da?(?:qu|k)i(?:\s+a)?|em|dentro\s+de|timer\s+(?:de\s+)?)?\s*meia\s+hora\b"""))
    val leading = if (m == null) LEADING_HOURS.find(text) else null
    if (m != null) {
        deltaMs = 30 * 60_000L
    } else if (leading != null && (toNumber(leading.groupValues[1]) ?: 99) <= 4) {
        // "1h passar na farmácia", "1h hora ...", "2 horas ...", "1h30 ...": no começo, até 4 horas, é tempo (não relógio)
        val extra = leading.groups[2]?.value?.toLong() ?: 0L
        deltaMs = toNumber(leading.groupValues[1])!! * 3_600_000L + extra * 60_000L
        take(leading)
    } else {
        val rel = findRelative(text)
        if (rel != null) {
            deltaMs = rel.ms
            cut.add(Span(rel.start, rel.end))
        }
    }

    // --- dias: "depois de amanhã", "amanhã", "hoje"
    val today = now.toLocalDate()
    if (repeat == null && deltaMs == null) {
        if (find(Regex("""\bdepois\s+de\s+amanha\b""")) != null) date = today.plusDays(2)
        else if (find(Regex("""\bamanha\b""")) != null) date = today.plusDays(1)
        else if (find(Regex("""\bhoje\b""")) != null) date = today
    }

    // --- dia da semana: "na sexta", "segunda-feira", "próximo sábado"
    if (repeat == null && date == null && deltaMs == null) {
        m = find(Regex("""\b(?:(?:na|no|nesta|neste|nessa|nesse)\s+)?(?:(proxim[oa])\s+)?$WD\b"""))
        if (m != null) {
            val target = WEEKDAYS.indexOf(m.groupValues[2])
            var diff = (target - DOW0(today) + 7) % 7
            if (diff == 0) diff = 7 // "na segunda" dito numa segunda = a próxima
            date = today.plusDays(diff.toLong())
        }
    }

    // --- datas: "20/11", "20/11/2026", "dia 20"
    if (repeat == null && date == null && deltaMs == null) {
        m = find(Regex("""\b(?:(?:no\s+)?dia\s+)?(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?\b"""))
        if (m != null) {
            val day = m.groupValues[1].toInt()
            val month = m.groupValues[2].toInt() - 1
            val yearText = m.groups[3]?.value
            var year = if (yearText != null) (if (yearText.length == 2) "20$yearText" else yearText).toInt() else today.year
            var d = rollDate(year, month, day)
            if (yearText == null && d < today) d = rollDate(++year, month, day)
            date = d
        } else {
            m = find(Regex("""\b(?:no\s+)?dia\s+(\d{1,2})\b"""))
            if (m != null) {
                val day = m.groupValues[1].toInt()
                var d = rollDate(today.year, today.monthValue - 1, day)
                if (d < today) d = rollDate(today.year, today.monthValue, day)
                date = d
            }
        }
    }

    // --- hora: "às 15h", "15:30", "15h30", "às 9", "8 da noite", "meio-dia", "meia-noite"
    if (deltaMs == null) {
        if (find(Regex("""\b(?:ao\s+)?meio[- ]dia\b""")) != null) {
            hour = 12
        } else if (find(Regex("""\b(?:a\s+)?meia[- ]noite\b""")) != null) {
            hour = 0
        } else {
            m = find(Regex("""\b(?:as\s+|a\s+|pelas\s+|pela\s+)?(\d{1,2})(?:h(\d{2})?|:(\d{2}))(?:\s*(?:hs|horas|h))?(?:\s+(?:da|de)\s+(manha|tarde|noite))?(?![\d/])"""))
            val hasMinutes = m != null // só a primeira forma tem minutos
            if (m == null) m = find(Regex("""\b(?:as|pelas)\s+(\d{1,2})(?:\s*horas?)?(?:\s+(?:da|de)\s+(manha|tarde|noite))?\b"""))
            if (m == null) m = find(Regex("""^(\d{1,2})\s+horas?(?:\s+(?:da|de)\s+(manha|tarde|noite))?\b""")) // "6 horas acordar" (até 4 já virou tempo)
            if (m != null) {
                var h = m.groupValues[1].toInt()
                minute = if (hasMinutes) (m.groups[2]?.value ?: m.groups[3]?.value ?: "0").toInt() else 0
                val period = if (hasMinutes) m.groups[4]?.value else m.groups[2]?.value
                if (period != null && period != "manha" && h < 12) h += 12
                if (h > 23 || minute > 59) {
                    hour = null
                    minute = 0
                    cut.removeAt(cut.lastIndex)
                } else {
                    hour = h
                }
            }
        }
        // período sozinho: "de manhã", "à tarde", "à noite"
        val pm = Regex("""\b(?:de|a|pela|na|nesta)\s+(manha|tarde|noite)\b""").find(text)
        if (pm != null && cut.none { pm.range.first >= it.start && pm.range.first < it.end }) {
            take(pm)
            if (hour == null) hour = PERIOD_HOURS[pm.groupValues[1]]
        }
    }

    val found = cut.isNotEmpty()
    var due: LocalDateTime? = null
    var defaultTime = false

    if (deltaMs != null) {
        due = now.plus(deltaMs, ChronoUnit.MILLIS)
    } else if (repeat != null) {
        if (hour == null && periodHour != null) hour = periodHour
        if (hour == null) {
            hour = DEFAULT_HOUR
            defaultTime = true
        }
        due = nextOccurrence(repeat, hour, minute, now)
    } else if (date != null) {
        if (hour == null) {
            hour = DEFAULT_HOUR
            defaultTime = true
        }
        due = LocalDateTime.of(date, LocalTime.of(hour, minute))
    } else if (hour != null) {
        due = LocalDateTime.of(today, LocalTime.of(hour, minute))
        if (!due.isAfter(now)) due = due.plusDays(1) // já passou hoje = amanhã
    }

    return ParseResult(cleanTask(original, cut), due, repeat, defaultTime, found, deltaMs)
}

fun nextOccurrence(repeat: Repeat, hour: Int, minute: Int, after: LocalDateTime): LocalDateTime {
    val base = LocalDateTime.of(after.toLocalDate(), LocalTime.of(hour, minute))
    return when (repeat) {
        Repeat.Daily -> if (base.isAfter(after)) base else base.plusDays(1)
        is Repeat.Weekly -> {
            var diff = (repeat.weekday - base.dayOfWeek.value % 7 + 7) % 7
            if (diff == 0 && !base.isAfter(after)) diff = 7
            base.plusDays(diff.toLong())
        }
    }
}

// Remove as expressões de tempo e as frases de abertura ("me lembra de", "anota que"...)
private val LEAD = Regex(
    """^(?:(?:por\s+favor|pfv|pf)[,\s]+)?(?:me\s+)?(?:lembr(?:ar|a|e)(?:-me)?|cham(?:ar|a|e)(?:-me)?|avis(?:ar|a|e)(?:-me)?|cutuc(?:ar|a|e)|anot(?:ar|a|e)|n[aã]o\s+(?:me\s+)?deix(?:a|e)\s+esquecer|n[aã]o\s+esquecer)\s*(?:de\s+|que\s+|da\s+|do\s+|:\s*)?""",
    RegexOption.IGNORE_CASE,
)

private fun cleanTask(original: String, cut: List<Span>): String {
    val chars = original.toCharArray()
    for (span in cut) for (i in span.start until minOf(span.end, chars.size)) chars[i] = ' '
    var task = String(chars).replace(Regex("""\s+"""), " ").trim()
    task = task.replace(LEAD, "").trim()
    // "tenho que tomar remédio" -> "tomar remédio" (o nome fica só com o que fazer)
    task = task.replace(Regex("""^(?:eu\s+)?(?:tenho|tem|preciso|precisa|devo|deve)\s+(?:que\s+|de\s+)?(?=\S)""", RegexOption.IGNORE_CASE), "").trim()
    task = task.replace(Regex("""^(?:de|que|para|pra)\s+""", RegexOption.IGNORE_CASE), "")
    task = task.replace(Regex("""\s+(?:de|às|as|à|a|na|no|para|pra|e|em|,)\s*$""", RegexOption.IGNORE_CASE), "")
    task = task.replace(Regex("""^[\s,.:;-]+|[\s,.:;-]+$"""), "")
    return task.replaceFirstChar { it.uppercase() }
}
