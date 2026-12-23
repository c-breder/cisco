package br.cbreder.cisco.core

// Jeito de falar do Cisco: seu nome, respostas curtas e os textos dos avisos de cada tarefa.
// Os avisos são escritos na hora de anotar e ficam guardados na tarefa (funcionam sem rede). Port de src/persona.ts.

data class TaskAlerts(
    val first: String, // na hora
    val nags: List<String>, // insistência, um por minuto (repete a lista)
)

// "Carol, " ou "" (sem nome, nunca usa palavra com gênero como "cara/caro")
private fun vocative(name: String?) = if (!name.isNullOrEmpty()) "$name, " else ""

// Pretérito para "você": passar -> passou, beber -> bebeu, abrir -> abriu
private val IRREGULAR = mapOf(
    "ir" to "foi", "ser" to "foi", "fazer" to "fez", "ter" to "teve", "estar" to "esteve", "por" to "pôs", "pôr" to "pôs",
    "ver" to "viu", "vir" to "veio", "dar" to "deu", "trazer" to "trouxe", "dizer" to "disse", "ler" to "leu",
    "poder" to "pôde", "saber" to "soube", "querer" to "quis", "ouvir" to "ouviu", "sair" to "saiu", "cair" to "caiu",
    "pedir" to "pediu", "dormir" to "dormiu", "ficar" to "ficou",
)

fun pastTense(verb: String): String? {
    val v = verb.lowercase()
    IRREGULAR[v]?.let { return it }
    if (!(v has "^[a-zà-ú]{3,}$")) return null
    return when {
        v.endsWith("ar") -> v.dropLast(2) + "ou"
        v.endsWith("er") -> v.dropLast(2) + "eu"
        v.endsWith("ir") -> v.dropLast(2) + "iu"
        else -> null
    }
}

// Palavras que terminam como verbo mas não são
private val NOT_VERBS = ("mar lar bar par dor cor amor lugar mulher colher senhor doutor professor motor flor melhor pior " +
    "maior menor computador celular favor valor").split(" ").toSet()

data class SplitTask(val verb: String?, val rest: String)

// "passar na farmácia" -> verb "passar", rest "na farmácia"; "Reunião com a Ana" -> sem verbo
fun splitTask(text: String): SplitTask {
    val parts = text.trim().split(rx("\\s+"))
    val first = parts.first()
    val f = fold(first)
    val isVerb = f.length >= 2 && (f has "(ar|er|ir|or)$") && f !in NOT_VERBS
    return if (isVerb) SplitTask(first.lowercase(), parts.drop(1).joinToString(" ")) else SplitTask(null, text.trim())
}

// O "assunto" para chamar curto: "na farmácia" -> "a farmácia"; pessoa ("pra Ana") e o resto -> null
private val ARTICLE = mapOf(
    "na" to "a", "da" to "a", "à" to "a", "pra" to "a", "no" to "o", "do" to "o", "ao" to "o", "pro" to "o",
    "nas" to "as", "das" to "as", "às" to "as", "pras" to "as", "nos" to "os", "dos" to "os", "aos" to "os", "pros" to "os",
    "a" to "a", "o" to "o", "as" to "as", "os" to "os",
)

fun subjectOf(rest: String): String? {
    val m = rest.trim() matchOf """^(\S+)\s+(.+)$""" ?: return null
    val article = ARTICLE[m.groupValues[1].lowercase()]
    if (article == null || m.groupValues[2] has "^[A-ZÀ-Ú]") return null // "pra Ana": nome de pessoa, melhor não
    return "$article ${m.groupValues[2]}"
}

fun alertsFor(text: String, name: String? = null): TaskAlerts {
    val v = vocative(name)
    if (text == TIMER) {
        return TaskAlerts(
            first = if (!name.isNullOrEmpty()) "Psiu, $name! Vem aqui." else "Psiu! Vem aqui.",
            nags = listOf("Psiu!", if (!name.isNullOrEmpty()) "$name, vem aqui!" else "Ei, vem aqui!", "Ô, tô te chamando!", "Psiu, olha aqui!"),
        )
    }
    val task = lowerFirst(text)
    val (verb, rest) = splitTask(text)
    val past = verb?.let { pastTense(it) }
    val subject = if (verb != null) subjectOf(rest) else null
    if (verb != null) {
        val nags = listOf(
            if (past != null) "Já $past${if (rest.isNotEmpty()) " $rest" else ""}?" else "Já deu pra $task?",
            if (subject != null) "Psiu, $subject!" else "Psiu: $task!",
            "${upperFirst(v)}não esquece de $task.",
            if (subject != null) "E $subject?" else "E aí, $task?",
            "Ô, tô esperando: $task. Me fala \"feito\" quando fizer.",
        )
        return TaskAlerts(upperFirst("${v}lembra de $task."), nags.map(::upperFirst))
    }
    // não começa com verbo: "Reunião com a Ana"
    return TaskAlerts(
        first = upperFirst("${v}tá na hora: $task."),
        nags = listOf("E aí, $task?", "Psiu: $task!", "${upperFirst(v)}não esquece: $task.", "Ô, tô esperando: $task. Me fala \"feito\".").map(::upperFirst),
    )
}

// Respostas curtas
fun confirm(name: String?, pick: (List<String>) -> String): String =
    if (!name.isNullOrEmpty()) pick(listOf("Claro, $name!", "Pode deixar, $name!", "Combinado, $name!", "Deixa comigo, $name!"))
    else pick(listOf("Claro!", "Pode deixar!", "Combinado!", "Deixa comigo!"))

// Nome dito na conversa: "me chama de Carol", "meu nome é Ana Paula", "Carol" -> "Carol"; não parece nome -> null
fun nameFrom(text: String): String? {
    val t = text.trim()
        .replace(Regex("[.!?]+$"), "")
        .replace(Regex("^(pode\\s+)?(me\\s+)?(cham[ae]r?|chama)\\s+(de\\s+)?", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^(meu\\s+nome\\s+(é|e|eh)\\s+|eu\\s+sou\\s+(a\\s+|o\\s+)?|sou\\s+(a\\s+|o\\s+)?|é\\s+|e\\s+)", RegexOption.IGNORE_CASE), "")
        .trim()
    if (t.isEmpty() || t has "\\d" || t.split(rx("\\s+")).size > 3) return null
    return t.split(rx("\\s+")).joinToString(" ") { upperFirst(it.lowercase()) }
}
