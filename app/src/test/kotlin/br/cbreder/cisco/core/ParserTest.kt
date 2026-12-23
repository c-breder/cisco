package br.cbreder.cisco.core

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// "Agora" fixo: sábado, 14/11/2026, 10:00 (horário local)
private val NOW = LocalDateTime.of(2026, 11, 14, 10, 0)
private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) = LocalDateTime.of(y, mo, d, h, mi)
private fun p(text: String) = parseWhen(text, NOW)

class ParserTest {
    // --- datas e horas
    @Test fun amanhaAs10() {
        val r = p("me lembra de ligar pro dentista amanhã às 10h")
        assertEquals("Ligar pro dentista", r.task)
        assertEquals(at(2026, 11, 15, 10), r.due)
    }
    @Test fun hojeAs1530() {
        val r = p("reunião com a Ana hoje às 15:30")
        assertEquals("Reunião com a Ana", r.task)
        assertEquals(at(2026, 11, 14, 15, 30), r.due)
    }
    @Test fun depoisDeAmanhaSemHoraUsa9h() {
        val r = p("pagar a conta de luz depois de amanhã")
        assertEquals("Pagar a conta de luz", r.task)
        assertEquals(at(2026, 11, 16, 9), r.due)
        assertTrue(r.defaultTime)
    }
    @Test fun diaDaSemana() {
        val r = p("comprar pão na segunda às 8h")
        assertEquals("Comprar pão", r.task)
        assertEquals(at(2026, 11, 16, 8), r.due)
    }
    @Test fun sexta() = assertEquals(at(2026, 11, 20, 9), p("lavar o carro sexta").due)
    @Test fun sabadoDitoNumSabadoEOProximo() = assertEquals(at(2026, 11, 21, 9), p("feira no sábado").due)
    @Test fun data2011() {
        val r = p("aniversário da Bia 20/11")
        assertEquals("Aniversário da Bia", r.task)
        assertEquals(at(2026, 11, 20, 9), r.due)
    }
    @Test fun dataQueJaPassouVaiParaOAnoSeguinte() = assertEquals(at(2027, 3, 10, 9), p("renovar documento 10/03").due)
    @Test fun dia20() = assertEquals(at(2026, 11, 20, 9), p("pagar aluguel dia 20 às 9h").due)
    @Test fun dia5JaPassouMesQueVem() = assertEquals(at(2026, 12, 5, 9), p("pagar internet dia 5").due)
    @Test fun daquiA2Horas() {
        val r = p("tirar o bolo do forno daqui a 2 horas")
        assertEquals("Tirar o bolo do forno", r.task)
        assertEquals(at(2026, 11, 14, 12), r.due)
    }
    @Test fun daquiSemOAEGrafiasAbreviadas() {
        val r = p("beber água daqui 5 minutos")
        assertEquals("Beber água", r.task)
        assertEquals(at(2026, 11, 14, 10, 5), r.due)
        assertEquals(at(2026, 11, 14, 10, 10), p("beber água daki a 10 min").due)
        assertEquals(at(2026, 11, 14, 11), p("beber água dqui 1 hora").due)
    }
    @Test fun temporizadorVariasFormas() {
        assertEquals(at(2026, 11, 14, 10, 5), p("beber água 5 minutos").due)
        assertEquals(at(2026, 11, 14, 10, 5), p("beber água daqui a 5").due)
        assertEquals(at(2026, 11, 14, 11, 30), p("beber água daqui a 1h30").due)
        assertEquals(at(2026, 11, 14, 11, 30), p("beber água daqui a 1 hora e meia").due)
        assertEquals(at(2026, 11, 14, 11, 20), p("beber água daqui a 1 hora e 20 minutos").due)
        assertEquals(at(2026, 11, 14, 12), p("beber água daqui a 2 hrs").due)
        assertEquals(at(2026, 11, 14, 10, 0).plusSeconds(30), p("beber água daqui a 30 segundos").due)
        assertEquals(at(2026, 11, 14, 14, 16), p("beber água 14h16").due) // hora, não temporizador
    }
    @Test fun em30Minutos() = assertEquals(at(2026, 11, 14, 10, 30), p("ligar de volta em 30 minutos").due)
    @Test fun daquiAMeiaHora() = assertEquals(at(2026, 11, 14, 10, 30), p("beber água daqui a meia hora").due)
    @Test fun numeroPorExtenso() = assertEquals(at(2026, 11, 14, 12), p("estender roupa daqui a duas horas").due)
    @Test fun soHoraQueJaPassouHojeVaiParaAmanha() = assertEquals(at(2026, 11, 15, 8), p("tomar remédio às 8h").due)
    @Test fun soHoraQueAindaVemHoje() = assertEquals(at(2026, 11, 14, 22), p("tomar remédio às 22h").due)
    @Test fun oitoDaNoite() = assertEquals(at(2026, 11, 15, 20), p("ligar pra mãe amanhã às 8 da noite").due)
    @Test fun amanhaDeManha() {
        val r = p("levar o lixo amanhã de manhã")
        assertEquals("Levar o lixo", r.task)
        assertEquals(at(2026, 11, 15, 9), r.due)
        assertFalse(r.defaultTime)
    }
    @Test fun hojeATarde() = assertEquals(at(2026, 11, 14, 15), p("responder e-mail hoje à tarde").due)
    @Test fun meioDia() = assertEquals(at(2026, 11, 15, 12), p("almoço com o Pedro amanhã ao meio-dia").due)

    // --- recorrência
    @Test fun todoDiaAs8h() {
        val r = p("tomar remédio todo dia às 8h")
        assertEquals("Tomar remédio", r.task)
        assertEquals(Repeat.Daily, r.repeat)
        assertEquals(at(2026, 11, 15, 8), r.due)
    }
    @Test fun todaSegunda() {
        val r = p("aula de inglês toda segunda às 19h")
        assertEquals(Repeat.Weekly(1), r.repeat)
        assertEquals(at(2026, 11, 16, 19), r.due)
    }
    @Test fun todasAsSextas() = assertEquals(at(2026, 11, 20, 14), p("faxina todas as sextas às 14h").due)
    @Test fun todoSabadoAindaHoje() = assertEquals(at(2026, 11, 14, 14), p("feira todo sábado às 14h").due)

    // --- sem data
    @Test fun naoAchaTempo() {
        val r = p("comprar leite")
        assertFalse(r.found)
        assertNull(r.due)
        assertEquals("Comprar leite", r.task)
    }
    @Test fun tiraAsFrasesDeAbertura() {
        assertEquals("Comprar ração", p("anota que preciso comprar ração").task)
        assertEquals("Buscar o terno", p("não me deixa esquecer de buscar o terno amanhã").task)
    }
    @Test fun numeroQueNaoEHoraNaoViraHora() {
        val r = p("comprar 2 litros de leite")
        assertNull(r.due)
        assertEquals("Comprar 2 litros de leite", r.task)
    }

    @Test fun meLembrarDeNaoDeixaORSobrando() {
        val agora = LocalDateTime.of(2026, 11, 15, 20, 0)
        assertEquals("Lembrar a Malu", parseWhen("me lembrar de lembrar a Malu amanhã", agora).task)
        assertEquals("Pagar a luz", parseWhen("avisar de pagar a luz amanhã", agora).task)
    }

    // --- 1h no começo (README: "1h passar na farmácia")
    @Test fun umaHoraNoComecoETempo() {
        val r = p("1h passar na farmácia")
        assertEquals("Passar na farmácia", r.task)
        assertEquals(at(2026, 11, 14, 11), r.due)
        assertEquals(3_600_000L, r.relativeMs)
    }

    @Test fun formatDurationJunta() {
        assertEquals("5 minutos", formatDuration(300_000))
        assertEquals("1 hora e 30 minutos", formatDuration(5_400_000))
        assertEquals("1 dia, 2 horas e 5 minutos", formatDuration(86_400_000L + 7_200_000L + 300_000L))
    }
}
