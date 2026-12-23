package br.cbreder.cisco.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun assertContains(text: String, part: String) = assertTrue("esperava conter <$part> em <$text>", part in text)
private fun assertNotContains(text: String, part: String) = assertFalse("não esperava <$part> em <$text>", part in text)

class MemoriaTest : BrainTestBase() {
    @Test fun guardarNoFimDaFrase() = run {
        val r = say("Notificação chegou guarde na memória")
        assertContains(r, "Guardado: \"Notificação chegou\"")
        assertEquals(0, brain.state.tasks.size)
        assertEquals(0, rem.scheduled.size)
    }

    @Test fun formasDeGuardar() = run {
        say("guarde na memória: a senha do wi-fi fica atrás do roteador")
        say("guarda que o pneu é aro 15")
        say("só guarde o número do sapato da Ana é 36")
        say("código do portão 4321, guarde")
        assertEquals(
            listOf("A senha do wi-fi fica atrás do roteador", "O pneu é aro 15", "O número do sapato da Ana é 36", "Código do portão 4321"),
            brain.state.notes.map { it.text },
        )
        assertEquals(0, brain.state.tasks.size)
    }

    @Test fun lembraQuandoPergunta() = run {
        say("guarde na memória: a senha do wi-fi fica atrás do roteador")
        say("guarda que o pneu é aro 15")
        assertContains(say("o que você sabe sobre o wi-fi?"), "\"A senha do wi-fi fica atrás do roteador\"")
        assertContains(say("você lembra do pneu?"), "aro 15")
        assertContains(say("o que você sabe sobre carro?"), "Não tenho nada guardado sobre \"carro\"")
        val all = say("memória")
        assertContains(all, "Isso é o que tenho guardado:")
        assertContains(all, "O pneu é aro 15")
    }

    @Test fun naoCobraNoDiaSeguinte() = run {
        say("guarde na memória o pneu é aro 15")
        clock = dt(2026, 11, 15, 8, 0)
        assertNotContains(say("bom dia"), "pendente")
    }

    @Test fun guardeIssoGuardaAMensagemAnterior() = run {
        say("o pneu é aro 15")
        assertContains(say("guarde isso na memória"), "Guardado: \"o pneu é aro 15\"")
        assertEquals(0, brain.state.tasks.size)
        assertEquals(1, brain.state.notes.size) // não guarda duas vezes
    }

    @Test fun guardarComHoraESemMemoriaContinuaSendoTarefa() = run {
        assertContains(say("guardar as roupas amanhã às 10h"), "[amanhã às 10:00 · guardar as roupas]")
        assertContains(say("guarda a roupa amanhã às 11h"), "[amanhã às 11:00 · guarda a roupa]")
        assertEquals(0, brain.state.notes.size)
    }

    @Test fun meLembraDeContinuaSendoLembrete() = run {
        assertContains(say("me lembra de ligar pra Ana amanhã às 9h"), "ligar pra Ana")
        assertEquals(0, brain.state.notes.size)
    }

    @Test fun apagaAnotacao() = run {
        say("guarde na memória o código do portão é 4321")
        assertContains(say("esquece o código do portão"), "Pronto, esqueci")
        assertEquals(0, brain.state.notes.size)
    }
}

class LimparConversaTest : BrainTestBase() {
    @Test fun perguntaAntesESimApagaSoAsMensagens() = run {
        say("pagar luz amanhã às 9h")
        say("guarde na memória o pneu é aro 15")
        say("tomar água todo dia às 10h")
        val historyBefore = brain.state.history.size
        assertContains(say("limpar conversa"), "Quer que eu apague as mensagens")
        assertEquals(listOf("Sim, limpar", "Não"), brain.messages.last().actions!!.map { it.label })
        assertContains(say("sim"), "Pronto, limpei a conversa")
        assertEquals(1, brain.messages.size)
        assertEquals(2, brain.state.tasks.size)
        assertEquals(1, brain.state.notes.size)
        assertEquals(historyBefore, brain.state.history.size)
        assertContains(say("o que você sabe sobre o pneu?"), "aro 15")
    }

    @Test fun naoMantem() = run {
        say("apaga a conversa")
        assertContains(say("não"), "deixei a conversa como estava")
        assertTrue(brain.messages.size > 3)
    }

    @Test fun botaoFuncionaMesmoDepoisDeOutraMensagem() = run {
        say("limpar conversa")
        assertContains(say("confirmar limpar conversa"), "limpei")
    }

    @Test fun naoReapareceAApresentacaoDepoisDeLimpar() = run {
        say("limpar conversa")
        say("sim")
        val again = newBrain(store)
        assertEquals(emptyList<String>(), again.start())
    }
}

class ResetarCiscoTest : BrainTestBase() {
    @Test fun perguntaAntesMantemOsHabitosLimpaOResto() = run {
        say("pagar luz amanhã às 9h")
        say("guarde na memória o pneu é aro 15")
        say("tomar água todo dia às 10h") // gera um evento no history (hábitos)
        val historyBefore = brain.state.history.size
        assertTrue(historyBefore > 0)
        assertContains(say("resetar cisco"), "Quer mesmo limpar tudo")
        assertEquals(listOf("Sim, resetar", "Não"), brain.messages.last().actions!!.map { it.label })
        assertContains(say("sim"), "Pronto, limpei tudo")
        assertEquals(0, brain.state.tasks.size)
        assertEquals(0, brain.state.notes.size)
        assertEquals(0, brain.state.dailyLog.size)
        assertEquals(0, brain.state.learned.size)
        assertEquals(historyBefore, brain.state.history.size) // hábitos continuam
    }

    @Test fun naoMantemTudoComoEstava() = run {
        say("pagar luz amanhã às 9h")
        say("resetar cisco")
        assertContains(say("não"), "não mexi em nada")
        assertEquals(1, brain.state.tasks.size)
    }

    @Test fun depoisDoResetUmaDoseNovaRecomecaAContagem() = run {
        say("resetar cisco")
        say("sim")
        assertContains(say("tomei o remédio de TDAH"), "próxima às")
        assertEquals(1, brain.state.tasks.count { it.daily != null })
    }
}

class InsistirTest : BrainTestBase() {
    @Test fun tarefaComHoraInsisteFeitoPara() = run {
        say("beber água daqui 5 minutos")
        assertTrue(1 in rem.nagged)
        clock = dt(2026, 11, 14, 10, 5)
        brain.onFired(1)
        assertNull(brain.onFired(1, true)) // aviso repetido não enche a conversa
        say("feito")
        assertFalse(1 in rem.nagged)
    }

    @Test fun meChamaDaqui5MinEhTemporizador() = run {
        assertEquals("Claro!\n[hoje às 10:05 (daqui a 5 minutos) · te chamo]", say("me chama daqui 5 minutos"))
        assertEquals("Temporizador", brain.state.tasks[0].text)
        assertContains(say("me avisa daqui 10 min pra tirar o bolo"), "tirar o bolo")
    }

    @Test fun soAs12MaisProximasInsistem() = run {
        for (h in 1..14) say("tarefa $h amanhã às ${h + 6}h")
        brain.start() // reagenda tudo, como ao abrir o app
        assertEquals(12, rem.nagged.size)
        assertFalse(14 in rem.nagged)
    }

    @Test fun recorrenteFeitoParaDeInsistirEAgendaAProxima() = run {
        say("tomar remédio todo dia às 8h")
        clock = dt(2026, 11, 15, 8, 0)
        brain.onFired(1)
        say("feito")
        assertEquals(dt(2026, 11, 16, 8), rem.scheduled[1])
    }
}

class SeuNomeTest : BrainTestBase() {
    @Test fun perguntaNaPrimeiraVezEUsaNasRespostasENosAvisos() = run {
        val b = newBrain()
        assertContains(b.start().joinToString("\n"), "como você quer que eu te chame?")
        assertContains(b.handle("meu nome é ana paula").joinToString("\n"), "Prazer, Ana Paula!")
        assertEquals("Claro, Ana Paula!", b.handle("1h passar na farmácia").joinToString())
        assertEquals("Ana Paula, lembra de passar na farmácia.", b.state.tasks[0].alerts!!.first)
    }

    @Test fun tarefaCurtaLogoDepoisDaPerguntaNaoViraNome() = run {
        val b = newBrain()
        b.start()
        b.handle("comprar pão")
        assertNull(b.state.userName)
        assertEquals("Comprar pão", b.state.notes[0].text)
    }

    @Test fun quemJaUsavaEPerguntadoUmaVezDepoisDeAtualizar() = run {
        val old = MemoryStorage(brain.state.deepCopy().also { it.userName = null; it.nameAsked = false })
        val b = newBrain(old)
        assertContains(b.start().joinToString("\n"), "ainda não sei o seu nome")
        assertEquals(emptyList<String>(), b.start())
    }

    @Test fun meChamaDeXTrocaONomeEAtualizaOsAvisos() = run {
        say("1h passar na farmácia")
        assertContains(say("me chama de Carol"), "te chamo de Carol")
        assertEquals("Carol, lembra de passar na farmácia.", brain.state.tasks[0].alerts!!.first)
    }

    @Test fun meChamaDaqui5MinContinuaTemporizador() = run {
        say("me chama daqui 5 min")
        assertEquals("", brain.state.userName)
        assertEquals("Temporizador", brain.state.tasks[0].text)
    }
}

class RemedioAoAbrirTest : BrainTestBase() {
    // Abre o app (ou volta para ele) e devolve o que o Cisco disse
    private suspend fun abrir(): String {
        val before = brain.messages.size
        brain.start()
        return brain.messages.drop(before).filter { it.from == Sender.BOT }.joinToString("\n") { it.text }
    }
    private fun nextDay(h: Int, min: Int = 0) = dt(2026, 11, 15, h, min)

    @Test fun primeiraVezNoDiaCumprimentaEPerguntaComOs4Botoes() = run {
        clock = nextDay(9)
        assertEquals("Bom dia! Já tomou o remédio de TDAH da manhã?", abrir())
        assertEquals(listOf("Tomei", "Não tomei", "Não vou tomar hoje", "Me lembre em 10 minutos"), brain.messages.last().actions!!.map { it.label })
    }

    @Test fun comNomeUsaONomeNoCumprimento() = run {
        brain.state.userName = "Carol"
        clock = nextDay(19)
        assertEquals("Boa noite, Carol! Já tomou o remédio de TDAH da noite?", abrir())
    }

    @Test fun tomeiNaoPerguntaDeNovoADepoisDe2HorasAPerguntaDaTarde() = run {
        clock = nextDay(9)
        abrir()
        assertEquals("Boa! Te lembro da próxima às 14:00.\n[09:00 · remédio de TDAH da manhã · próxima 14:00]", say("tomei o remédio de TDAH"))
        clock = nextDay(11, 30) // 2h30 depois, ainda de manhã: só cumprimenta (e lembra da dose da tarde)
        assertEquals("Bom dia!\nHoje ainda tem: 14:00 tomar o remédio de TDAH.", abrir())
        clock = nextDay(14)
        assertEquals("Boa tarde! Já tomou o remédio de TDAH da tarde?", abrir())
    }

    @Test fun voltarEmMenosDe2HorasNaoCumprimentaDeNovo() = run {
        clock = dt(2026, 11, 14, 11, 0) // abriu às 10:00 (apresentação)
        assertEquals("", abrir())
        clock = dt(2026, 11, 14, 13, 1) // 2h01 depois: pergunta
        assertEquals("Boa tarde! Já tomou o remédio de TDAH da tarde?", abrir())
    }

    @Test fun conversarTambemContaEscreveuHaPoucoNaoCumprimenta() = run {
        clock = dt(2026, 11, 14, 11, 50)
        say("lista")
        clock = dt(2026, 11, 14, 12, 30)
        assertEquals("", abrir())
    }

    @Test fun simENaoSoltosRespondemAPergunta() = run {
        clock = nextDay(9)
        abrir()
        assertEquals("Boa! Te lembro da próxima às 14:00.\n[09:00 · remédio de TDAH da manhã · próxima 14:00]", say("sim"))
        clock = nextDay(14)
        abrir()
        assertContains(say("ainda não"), "Então toma agora")
    }

    @Test fun naoTomeiPerguntaDeNovoNaProximaVolta() = run {
        clock = nextDay(9)
        abrir()
        assertEquals("Então toma agora que eu fico de olho. Quando voltar aqui, eu pergunto de novo.", say("não tomei o remédio de TDAH"))
        clock = nextDay(9, 20)
        assertEquals("E o remédio de TDAH da manhã, já tomou?", abrir())
        assertEquals("Boa! Te lembro da próxima às 14:20.\n[09:20 · remédio de TDAH da manhã · próxima 14:20]", say("tomei"))
        clock = nextDay(9, 40)
        assertEquals("", abrir())
    }

    @Test fun naoVouTomarHojePulaADoseELiberaAProxima() = run {
        clock = nextDay(9)
        abrir()
        assertEquals(">:/\n[pulou · remédio de TDAH da manhã · próxima 14:00]", say("não vou tomar o remédio de TDAH hoje"))
        val last = brain.state.dailyLog.last()
        assertEquals("tdah", last.key)
        assertEquals("2026-11-15:1", last.slot)
        assertEquals(DailyAnswer.SKIPPED, last.answer)
        clock = nextDay(9, 20)
        assertEquals("", abrir()) // não insiste sobre a dose pulada
        clock = nextDay(14)
        assertEquals("Boa tarde! Já tomou o remédio de TDAH da tarde?", abrir()) // a próxima pergunta normalmente
    }

    @Test fun naoVouTomarEssaDoseEscritoSemONomeCompletoReconhece() = run {
        clock = dt(2026, 11, 15, 8, 0)
        say("tomei") // 1ª, às 8h
        clock = dt(2026, 11, 15, 13, 16)
        say("tomei") // 2ª
        clock = dt(2026, 11, 15, 15, 1)
        assertContains(say("Não vou tomar essa dose hoje"), ">:/")
        assertEquals(DailyAnswer.SKIPPED, brain.state.dailyLog.last().answer)
        assertEquals("tdah", brain.state.dailyLog.last().key)
    }

    @Test fun naoVouTomarNaUltimaDoseAgendaA1aDeAmanhaAs8h() = run {
        clock = dt(2026, 11, 15, 8, 0)
        say("tomei") // 1ª
        clock = dt(2026, 11, 15, 13, 0)
        say("tomei") // 2ª
        clock = dt(2026, 11, 15, 18, 0)
        assertEquals(">:/\n[pulou · remédio de TDAH da noite · próxima 08:00]", say("não vou tomar o remédio de TDAH hoje"))
        val pending = brain.state.tasks.filter { it.daily != null && !it.done }
        assertEquals(1, pending.size)
        assertEquals(DailyRef("tdah", "2026-11-16:1"), pending[0].daily)
        assertEquals(dt(2026, 11, 16, 8, 0), pending[0].due)
    }

    @Test fun meLembreEm10MinutosFeitoNeleContaComoTomei() = run {
        clock = nextDay(9)
        abrir()
        val reply = say("me lembre do remédio de TDAH em 10 minutos")
        assertContains(reply, "09:10 (daqui a 10 minutos) · tomar o remédio de TDAH")
        val t = brain.state.tasks.last()
        assertEquals(DailyRef("tdah", "2026-11-15:1"), t.daily)
        assertEquals(dt(2026, 11, 15, 9, 10), rem.scheduled[t.id])
        // voltou antes do aviso: não pergunta de novo
        clock = nextDay(9, 5)
        assertEquals("", abrir())
        clock = nextDay(9, 10)
        brain.onFired(t.id)
        assertEquals("Boa! Te lembro da próxima às 14:10.\n[09:10 · remédio de TDAH da manhã · próxima 14:10]", say("feito ${t.id}"))
        assertTrue(t.done)
        assertNull(rem.scheduled[t.id])
        clock = nextDay(9, 40)
        assertEquals("", abrir())
    }

    @Test fun tocarEmMeLembreDuasVezesNaoCriaDoisLembretes() = run {
        clock = nextDay(9)
        abrir()
        say("me lembre do remédio de TDAH em 10 minutos")
        say("me lembre do remédio de TDAH em 10 minutos")
        assertEquals(1, brain.state.tasks.count { it.daily != null && !it.done })
    }

    @Test fun tomeiPeloBotaoAntesDoLembreteTocarOLembreteECancelado() = run {
        clock = nextDay(9)
        abrir()
        say("me lembre do remédio de TDAH em 10 minutos")
        val t = brain.state.tasks.last()
        say("tomei o remédio de TDAH")
        assertTrue(t.done)
        assertNull(rem.scheduled[t.id])
    }

    @Test fun madrugadaAindaContaProDiaAnterior() = run {
        clock = dt(2026, 11, 14, 20, 0)
        abrir()
        say("tomei") // 1ª dose às 20h; a próxima (5h depois) cai à 1h, já no relógio do dia 15
        clock = dt(2026, 11, 15, 1, 0)
        assertEquals("Boa noite! Já tomou o remédio de TDAH da noite?", abrir())
        assertEquals(Pending.Daily("tdah", "2026-11-14:2"), brain.state.pending)
    }

    @Test fun outrasFrasesComRemedioContinuamSendoTarefa() = run {
        clock = nextDay(9)
        abrir()
        assertContains(say("me lembra de comprar remédio amanhã às 10h"), "comprar remédio")
        assertNull(brain.state.tasks.last().daily)
    }
}

class RemedioProximaDoseTest : BrainTestBase() {
    private fun at(h: Int, min: Int = 0) = dt(2026, 11, 15, h, min)
    private fun nextDose() = brain.state.tasks.filter { it.daily != null && !it.done }

    @Test fun tomeiAs8hContandoAs9() = run {
        clock = at(9)
        assertEquals("Boa! Te lembro da próxima às 13:00.\n[08:00 · remédio de TDAH da manhã · próxima 13:00]", say("tomei o remédio às 8h"))
        val t = nextDose()[0]
        assertEquals(DailyRef("tdah", "2026-11-15:2"), t.daily)
        assertEquals(at(13), rem.scheduled[t.id])
        assertTrue(t.id in rem.nagged) // insiste como os outros lembretes
    }

    @Test fun naoTomeiSemRespostaPorMaisDe6HorasPulaSozinha() = run {
        clock = at(8)
        say("tomei") // 1ª
        clock = at(13)
        say("tomei") // 2ª
        clock = at(18)
        brain.start() // abre o app: a dose 3, que já tocou, é perguntada de verdade (fica pending)
        say("não tomei") // "não tomei" não libera a próxima
        clock = dt(2026, 11, 16, 1, 0) // 7 horas depois, ainda sem resposta
        val replies = brain.start()
        assertContains(replies.joinToString("\n"), "pulei essa dose sozinho")
        val t = nextDose()[0]
        assertEquals(DailyRef("tdah", "2026-11-16:1"), t.daily)
        assertEquals(dt(2026, 11, 16, 8, 0), rem.scheduled[t.id])
        assertEquals(DailyAnswer.SKIPPED, brain.state.dailyLog.filter { it.slot == "2026-11-15:3" }.last().answer)
    }

    @Test fun outrasFormasDeDizerAHora() = run {
        clock = at(10)
        assertContains(say("tomei há 2 horas"), "próxima às 13:00")
        brain.state.dailyLog = mutableListOf()
        assertContains(say("tomei faz 30 min"), "próxima às 14:30")
        brain.state.dailyLog = mutableListOf()
        assertContains(say("já tomei o remédio de TDAH 9:15"), "próxima às 14:15")
        assertEquals(1, nextDose().size) // trocou o lembrete, não somou
    }

    @Test fun tomeiAs2As15hE14h() = run {
        clock = at(15)
        assertEquals("Boa! Te lembro da próxima às 19:00.\n[14:00 · remédio de TDAH da tarde · próxima 19:00]", say("tomei às 2"))
    }

    @Test fun horaQueAindaNaoChegouPerguntaDeNovo() = run {
        clock = at(9)
        assertContains(say("tomei às 11h"), "ainda não deu essa hora")
        assertEquals(0, brain.state.dailyLog.size)
    }

    @Test fun oLembreteTocaFeitoContaADoseDaTardeEMarcaADaNoite() = run {
        clock = at(8)
        say("tomei")
        val t = nextDose()[0]
        clock = at(13)
        val before = brain.messages.size
        brain.onFired(t.id)
        assertEquals(before, brain.messages.size) // quem pergunta é a saudação; o aviso cru não duplica no chat
        assertEquals("Boa! Te lembro da próxima às 18:00.\n[13:00 · remédio de TDAH da tarde · próxima 18:00]", say("feito ${t.id}"))
        assertEquals("2026-11-15:3", nextDose()[0].daily!!.slot)
    }

    @Test fun escreverTomeiQuandoOLembreteTocouValeParaADoseDele() = run {
        clock = at(8)
        say("tomei")
        val t = nextDose()[0]
        clock = at(13, 5)
        assertContains(say("tomei"), "próxima às 18:05")
        assertTrue(t.done)
        assertNull(rem.scheduled[t.id])
    }

    @Test fun tomouA2aDoseAdiantadaContaComoA2a() = run {
        clock = at(7)
        say("tomei")
        clock = at(11, 45) // o lembrete da 2ª dose era só às 12:00; ela tomou antes
        val reply = say("tomei")
        assertContains(reply, "Boa! Te lembro da próxima às 16:45.")
        assertContains(reply, "11:45 · remédio de TDAH da manhã · próxima 16:45") // rótulo pela hora de agora
        assertEquals("2026-11-15:3", nextDose()[0].daily!!.slot) // contou como a 2ª, a próxima é a 3ª
    }

    @Test fun abrirOAppAntesDoLembreteDaProximaDoseNaoPergunta() = run {
        clock = at(9)
        brain.start()
        say("tomei")
        clock = at(13, 30) // tarde, mas o lembrete é às 14:00
        val before = brain.messages.size
        brain.start()
        assertEquals(listOf("Boa tarde!", "Hoje ainda tem: 14:00 tomar o remédio de TDAH."), brain.messages.drop(before).map { it.text })
    }

    @Test fun lembreteVenceuComOAppFechadoUmaPerguntaSo() = run {
        clock = at(7)
        say("tomei")
        clock = at(12, 30)
        val before = brain.messages.size
        brain.start()
        assertEquals(listOf("Boa tarde! Já tomou o remédio de TDAH da tarde?"), brain.messages.drop(before).map { it.text })
        assertContains(say("sim"), "próxima às 17:30")
        assertEquals(1, brain.state.tasks.count { it.daily != null && !it.done })
    }

    @Test fun lembreteEsquecidoDeOntemPulaSozinhoEAgendaAProxima() = run {
        clock = at(14)
        say("tomei") // lembrete às 19h
        clock = dt(2026, 11, 16, 9, 0) // muito depois, sem nunca ter respondido o das 19h
        val before = brain.messages.size
        brain.start()
        val texts = brain.messages.drop(before).map { it.text }
        assertContains(texts[0], "pulei essa dose sozinho")
        assertTrue("Bom dia!" in texts)
        val open = brain.state.tasks.filter { it.daily != null && !it.done }
        assertEquals(1, open.size) // a próxima dose, agendada de verdade
        assertEquals(dt(2026, 11, 16, 14, 0), rem.scheduled[open[0].id])
        assertEquals(DailyAnswer.SKIPPED, brain.state.dailyLog.filter { it.slot == "2026-11-15:2" }.last().answer)
    }

    @Test fun depoisDa3aDoseAgendaA1aDeAmanhaAs8h() = run {
        clock = at(8)
        say("tomei") // 1ª
        clock = at(13)
        say("tomei") // 2ª
        clock = at(18)
        assertEquals("Boa! Essa era a última de hoje. Te lembro amanhã às 08:00.\n[18:00 · remédio de TDAH da noite · próxima 08:00]", say("tomei"))
        val d4 = nextDose()[0]
        assertEquals("2026-11-16:1", d4.daily!!.slot)
        assertEquals(dt(2026, 11, 16, 8, 0), d4.due)
    }

    @Test fun doseCedoNaoTerminaODia() = run {
        clock = at(6)
        say("tomei") // 1ª bem cedo
        assertEquals("2026-11-15:2", nextDose()[0].daily!!.slot)
        clock = at(11)
        say("tomei") // 2ª
        assertEquals("2026-11-15:3", nextDose()[0].daily!!.slot)
        clock = at(16)
        assertEquals("Boa! Essa era a última de hoje. Te lembro amanhã às 08:00.\n[16:00 · remédio de TDAH da tarde · próxima 08:00]", say("tomei"))
        assertEquals("2026-11-16:1", nextDose()[0].daily!!.slot)
    }

    @Test fun contouTardeAProximaJaPassouPerguntaDela() = run {
        clock = at(15)
        assertEquals("Boa! A próxima era às 13:00. Já tomou o remédio de TDAH da tarde?\n[08:00 · remédio de TDAH da manhã]", say("tomei às 8h"))
        assertContains(say("sim"), "remédio de TDAH da tarde · próxima 20:00")
    }

    @Test fun tomeiBanhoNaoEORemedio() = run {
        clock = at(9)
        say("tomei banho")
        assertEquals(0, brain.state.dailyLog.size)
    }
}

class ApagarMensagensTest : BrainTestBase() {
    private fun texts() = brain.messages.map { it.text }

    @Test fun apagarUltimaDesfazOQueFoiGuardadoSemHora() = run {
        say("cisco-parar")
        assertEquals(1, brain.state.notes.size)
        assertEquals(emptyList<String>(), brain.handle("apagar última mensagem"))
        assertEquals(0, brain.state.notes.size)
        assertFalse("cisco-parar" in texts())
        assertFalse("apagar última mensagem" in texts())
    }

    @Test fun apagarUltimaDesfazUmLembreteEARespostaDele() = run {
        say("1h passar na farmácia")
        val id = brain.state.tasks[0].id
        val before = brain.messages.size
        say("apaga a última mensagem")
        assertEquals(before - 2, brain.messages.size) // a sua e o "Claro!"
        assertEquals(0, brain.state.tasks.size)
        assertNull(rem.scheduled[id])
    }

    @Test fun soApagaAUltimaAsAnterioresContinuam() = run {
        say("comprar pão")
        say("comprar leite")
        say("apagar ultima mensagem")
        assertEquals(listOf("Comprar pão"), brain.state.notes.map { it.text })
    }

    @Test fun segurarODedoNumBalaoApagaSoEle() = run {
        say("1h passar na farmácia")
        val i = brain.messages.indexOfFirst { it.text == "1h passar na farmácia" }
        brain.deleteMessage(i)
        assertFalse("1h passar na farmácia" in texts())
        assertEquals(1, brain.state.tasks.size) // o lembrete continua
        assertFalse("1h passar na farmácia" in store.state!!.messages.map { it.text }) // salvo
    }

    @Test fun apagaComprarPaoContinuaApagandoAAnotacao() = run {
        say("comprar pão")
        say("apaga comprar pão")
        assertEquals(0, brain.state.notes.size)
    }
}

class ResetarDiaEMemoriaTest : BrainTestBase() {
    @Test fun resetarDiaEsqueceAsDosesDeHojeEPerguntaDeNovo() = run {
        clock = dt(2026, 11, 15, 8, 30)
        say("tomei")
        say("pagar luz amanhã às 9h")
        assertEquals(1, brain.state.dailyLog.size)
        assertEquals(1, brain.state.tasks.count { it.daily != null })
        clock = dt(2026, 11, 15, 17, 0)
        assertContains(say("resetar dia"), "Zerei o dia")
        assertEquals(0, brain.state.dailyLog.size)
        assertEquals(0, brain.state.tasks.count { it.daily != null })
        assertEquals(1, brain.state.tasks.size) // a tarefa comum continua
        assertContains(brain.messages.last().text, "Já tomou o remédio de TDAH da tarde?")
    }

    @Test fun apagarMemoriaPedeConfirmacaoENaoApagaSeDisserNao() = run {
        say("pagar luz amanhã às 9h")
        assertContains(say("apagar memória"), "Quer mesmo apagar a memória toda")
        assertEquals(listOf("Sim, apagar tudo", "Não"), brain.messages.last().actions!!.map { it.label })
        assertContains(say("não"), "não apaguei nada")
        assertEquals(1, brain.state.tasks.size)
    }

    @Test fun apagarMemoriaConfirmadoLimpaTudoMasMantemONome() = run {
        brain.state.userName = "Carol"
        say("pagar luz amanhã às 9h")
        say("guarde na memória o pneu é aro 15")
        say("tomei")
        say("apagar memória")
        assertContains(say("sim"), "apaguei a memória toda")
        assertEquals(0, brain.state.tasks.size)
        assertEquals(0, brain.state.notes.size)
        assertEquals(0, brain.state.dailyLog.size)
        assertEquals(0, brain.state.history.size)
        assertEquals("Carol", brain.state.userName)
        assertTrue(brain.state.onboarded)
        assertTrue(brain.state.messages.size <= 2)
    }
}
