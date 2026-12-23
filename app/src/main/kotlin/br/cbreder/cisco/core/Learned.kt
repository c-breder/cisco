package br.cbreder.cisco.core

// Correções que você ensina depois de "erro": "quando eu disser X, entenda Y".
// A frase vira um molde: os números saem ({0}, {1}...), então "apagar mensagem 27" -> "apagar 27"
// também vale para "apagar mensagem 30" -> "apagar 30". Comparação sem acento, maiúscula e pontuação. Port de src/learned.ts.

import java.time.LocalDateTime

data class Learned(
    val key: String, // molde da frase que eu entendia errado: "apagar mensagem {0}"
    val right: String, // o que você quis dizer, com os mesmos números como {0}: "apagar {0}"
    val example: String, // a frase original, para mostrar
    val at: LocalDateTime,
)

private fun numbersOf(text: String): List<String> = rx("\\d+").findAll(text).map { it.value }.toList()

// "Cisco, apagar mensagem 27!" -> "apagar mensagem {0}"
fun keyOf(text: String): String {
    var i = 0
    return fold(text)
        .replace(rx("^cisco\\b[\\s,:;!.-]*"), "")
        .replace(rx("\\d+")) { "{${i++}}" }
        .replace(rx("[^a-z0-9{}\\s]"), " ")
        .replace(rx("\\s+"), " ")
        .trim()
}

fun learn(wrong: String, right: String, now: LocalDateTime): Learned {
    val nums = numbersOf(wrong)
    // os números da frase certa que também estavam na errada viram {n}; os outros ficam como estão
    val template = right.trim().replace(rx("\\d+")) { m ->
        val i = nums.indexOf(m.value)
        if (i >= 0) "{$i}" else m.value
    }
    return Learned(keyOf(wrong), template, wrong.trim(), now)
}

// Dois moldes contam como "quase o mesmo" se tiverem no máximo uma palavra de diferença no total
// (uma de enchimento a mais num lado, ou a menos no outro) e pelo menos uma palavra em comum.
// Os números ({0}, {1}...) não contam pra essa comparação.
private fun almostSame(a: String, b: String): Boolean {
    fun words(s: String) = s.split(" ").filter { it.isNotEmpty() && !(it has "^\\{\\d+\\}$") }
    val wa = words(a)
    val setb = words(b).toSet()
    val common = wa.count { it in setb }
    val diff = wa.size + words(b).size - 2 * common
    return common > 0 && diff <= 1
}

// Se a mensagem bate com uma correção (igual ou quase igual), devolve a frase certa; senão, null.
fun applyLearned(list: List<Learned>, text: String): String? {
    val key = keyOf(text)
    if (key.isEmpty()) return null
    val exact = list.asReversed().find { it.key == key } // a correção mais nova vale
    val hit = exact ?: list.asReversed().find { almostSame(it.key, key) } ?: return null
    val nums = numbersOf(text)
    return hit.right.replace(rx("\\{(\\d+)\\}")) { m -> nums.getOrNull(m.groupValues[1].toInt()) ?: "" }
}

// Guarda sem repetir o mesmo molde (a mais nova substitui), no máximo 200
fun remember(list: List<Learned>, item: Learned): List<Learned> = (list.filter { it.key != item.key } + item).takeLast(200)
