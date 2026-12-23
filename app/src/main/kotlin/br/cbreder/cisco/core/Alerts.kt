package br.cbreder.cisco.core

// Texto dos avisos (notificação): chama como uma pessoa chamaria, nunca repete o pedido ("me chame") ao pé da letra.
// Port de src/alerts.ts.

const val TIMER = "Temporizador" // tarefa sem texto: "me chama daqui 5 min", "5 minutos"

// Avisos repetidos depois da hora, até você responder: de 2 em 2 minutos nos primeiros 20,
// depois de 5 em 5 até completar 2 horas (30 avisos por tarefa; o Android aceita 500 por app)
val NAG_OFFSETS_MIN: List<Int> = (1..10).map { it * 2 } + (0 until 20).map { 25 + it * 5 }
val NAG_COUNT = NAG_OFFSETS_MIN.size

private val CALLS = listOf("Psiu!", "Ei, vem aqui!", "Ô, chegou a hora!")
private val NAGS = listOf("Psiu, ainda tô esperando", "Ei, vem aqui", "Ô, não esquece", "Psiu, olha aqui")

internal fun lowerFirst(t: String): String =
    if (t.length > 1 && t[1].uppercaseChar() == t[1]) t else t.replaceFirstChar { it.lowercase() }

internal fun upperFirst(t: String): String = t.replaceFirstChar { it.uppercase() }

private fun isVerb(t: String) = rx("(ar|er|ir|or)$").containsMatchIn(fold(t).split(rx("[^a-z]+")).firstOrNull() ?: "")

// Primeiro aviso, na hora
fun alertText(text: String, variant: Int): String {
    val call = CALLS[variant % CALLS.size]
    if (text == TIMER) return call
    return if (isVerb(text)) "$call Hora de ${lowerFirst(text)}." else "$call $text."
}

// Avisos seguintes (k = 1, 2, 3...: o k-ésimo aviso repetido)
fun nagText(text: String, k: Int): String {
    val call = NAGS[(k - 1) % NAGS.size]
    if (text == TIMER) return "$call! Toque em \"Feito\" quando vir."
    return "$call: ${lowerFirst(text)}. Já fez? Toque em \"Feito\"."
}
