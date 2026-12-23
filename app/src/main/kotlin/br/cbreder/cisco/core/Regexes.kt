package br.cbreder.cisco.core

// Ajudas para escrever as regras como no TypeScript original (regex compilada uma vez).
private val cache = HashMap<String, Regex>()

internal fun rx(pattern: String): Regex = cache.getOrPut(pattern) { Regex(pattern) }

internal infix fun String.has(pattern: String): Boolean = rx(pattern).containsMatchIn(this)

internal infix fun String.matchOf(pattern: String): MatchResult? = rx(pattern).find(this)
