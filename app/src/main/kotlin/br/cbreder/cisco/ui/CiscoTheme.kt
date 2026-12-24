package br.cbreder.cisco.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Tokens do visual do Cisco: azul-marinho escuro, com azul vivo nos balões e botões (nada de cinza).
object CiscoColors {
    val Bg = Color(0xFF0A1628)
    val Panel = Color(0xFF0F2240)
    val BubbleBot = Color(0xFF17325C)
    val BubbleMe = Color(0xFF2563EB) // azul do balão de quem escreve e do botão Enviar
    val Text = Color(0xFFEAF2FF)
    val Muted = Color(0xFF9DB6DB)
    val Border = Color(0xFF24467A)
    val Accent = Color(0xFF3B82F6) // contorno dos botões dentro do balão
    val AccentText = Color(0xFF93C5FD) // texto desses botões
    val Warn = Color(0xFFFBBF24) // atrasado / erro de preenchimento (âmbar, 9:1 sobre o fundo)
}

// Raios: balão 16 (com o canto da "ponta" em 4), campo de texto 22, botões em pílula
object CiscoShapes {
    val Bubble = 16.dp
    val BubbleTail = 4.dp
    val Composer = 22.dp
    val Card = 12.dp // cartões da página Tarefas
}
