package br.cbreder.cisco.core

// Texto dos avisos (notificação): chama como uma pessoa chamaria, nunca repete o pedido ("me chame") ao pé da letra.
// Port de src/alerts.ts.

const val TIMER = "Temporizador" // tarefa sem texto: "me chama daqui 5 min", "5 minutos"

// Aviso repetido de 2 em 2 minutos, sem limite, até você dizer "feito". Cada aviso agenda o seguinte quando toca
// (ver AlarmReceiver), então só há um alarme de insistência pendente por tarefa.
const val NAG_EVERY_MIN = 2L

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
