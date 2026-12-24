package br.cbreder.cisco.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun assertContains(text: String, part: String) = assertTrue("esperava conter <$part> em <$text>", part in text)
private fun assertNotContains(text: String, part: String) = assertFalse("não esperava <$part> em <$text>", part in text)

class ConversaTest : BrainTestBase() {
    @Test fun exemploDaFarmacia() = run {
        brain.state.userName = "Carol"
        assertEquals("Claro, Carol!\n[hoje às 11:00 (daqui a 1 hora) · passar na farmácia]", say("1h hora passar na farmácia"))
        val t = brain.state.tasks[0]
        assertEquals("Passar na farmácia", t.text)
        assertEquals(dt(2026, 11, 14, 11, 0), rem.scheduled[1])
        assertEquals("Carol, lembra de passar na farmácia.", t.alerts!!.first)
        assertEquals(listOf("Já passou na farmácia?", "Psiu, a farmácia!"), t.alerts!!.nags.take(2))
    }

    @Test fun comHoraRespostaCurtaERecibo() = run {
        assertEquals("Claro!\n[amanhã às 10:00 · ligar pro dentista]", say("me lembra de ligar pro dentista amanhã às 10h"))
        assertEquals(dt(2026, 11, 15, 10), rem.scheduled[1])
    }

    @Test fun daquiCincoMinutosETemporizador() = run {
        assertEquals("Claro!\n[hoje às 10:05 (daqui a 5 minutos) · beber água]", say("Me lembra de beber água daqui 5 minutos"))
        assertEquals(dt(2026, 11, 14, 10, 5), rem.scheduled[1])
    }

    @Test fun soOTempoViraTemporizador() = run {
        assertEquals("Claro!\n[hoje às 10:05 (daqui a 5 minutos) · te chamo]", say("5 minutos"))
        clock = dt(2026, 11, 14, 10, 5)
        assertEquals("Psiu! Vem aqui.", brain.onFired(1))
    }

    @Test fun soOTempoComTarefaTocandoAdiaElaENaoCriaTemporizador() = run {
        say("passar na farmácia às 10h30")
        val t = brain.state.tasks[0]
        clock = dt(2026, 11, 14, 10, 30)
        brain.onFired(t.id) // tocou, fica "awaiting"
        assertNotNull(t.awaiting)
        assertContains(say("30 minutos"), "passar na farmácia")
        assertEquals(1, brain.state.tasks.size) // não criou um "Temporizador" separado
        assertEquals(dt(2026, 11, 14, 11, 0), t.due)
        assertNull(t.awaiting)
    }

    @Test fun semHoraSoGuardaNaMemoria() = run {
        assertEquals("", say("comprar ração do gato"))
        val mine = brain.messages.last()
        assertEquals(Sender.ME, mine.from)
        assertEquals("guardado na memória", mine.detail)
        assertEquals(0, brain.state.tasks.size)
        assertEquals(listOf("Comprar ração do gato"), brain.state.notes.map { it.text })
        assertEquals(0, rem.scheduled.size)
        assertContains(say("o que você sabe sobre ração?"), "Comprar ração do gato")
        assertContains(say("lista"), "Guardado na memória:\n1. Comprar ração do gato")
    }

    @Test fun semHoraELogoDepoisAHoraVaiParaAMesmaTarefa() = run {
        say("beber água")
        assertEquals("Claro!\n[hoje às 14:16 · beber água]", say("Tem hora sim 14:16"))
        assertEquals(1, brain.state.tasks.size)
        assertEquals(0, brain.state.notes.size) // saiu da memória: virou lembrete
        assertNull(brain.messages.find { it.text == "beber água" }!!.detail)
    }

    @Test fun semHoraELogoDepoisOutroPedido() = run {
        say("comprar pilhas")
        assertContains(say("ligar pra Ana amanhã às 9h"), "ligar pra Ana")
        assertEquals(1, brain.state.tasks.size)
        assertEquals(listOf("Comprar pilhas"), brain.state.notes.map { it.text })
    }

    @Test fun tarefasSemHoraAntigasSaoLembradasUmaVezPorDia() = run {
        brain.state.tasks.add(Task(1, "comprar pilhas", null, null, false, clock))
        brain.state.nextId = 2
        assertNotContains(say("lista"), "antes que eu esqueça") // mesmo dia
        clock = dt(2026, 11, 15, 8, 0)
        assertContains(say("bom dia"), "antes que eu esqueça: comprar pilhas ainda tá pendente")
        assertNotContains(say("lista"), "antes que eu esqueça") // só uma vez por dia
        clock = dt(2026, 11, 16, 9, 0)
        assertContains(say("oi"), "comprar pilhas ainda tá pendente")
        assertContains(say("sim"), "Risquei da lista: comprar pilhas")
        clock = dt(2026, 11, 17, 9, 0)
        assertNotContains(say("oi"), "antes que eu esqueça")
    }

    @Test fun horaQueJaPassou() = run { assertContains(say("reunião hoje às 8h"), "já passou") }

    @Test fun listaMostraNumeroEHora() = run {
        say("pagar luz hoje às 15h")
        say("dentista amanhã às 10h")
        assertEquals("Pra hoje você tem:\n1. Pagar luz (hoje às 15:00)", say("o que tenho hoje?"))
        assertContains(say("lista"), "2. Dentista (amanhã às 10:00)")
    }

    @Test fun feitoAdiaEApagaPeloNomePeloNumeroOuPelaUltima() = run {
        say("pagar luz hoje às 15h")
        assertContains(say("muda pra amanhã às 14h"), "amanhã às 14:00")
        assertEquals(dt(2026, 11, 15, 14), rem.scheduled[1])
        assertContains(say("adia 1 30 min"), "[10:30 (daqui a 30 minutos) · pagar luz]")
        assertContains(say("feito pagar luz"), "Risquei da lista: pagar luz")
        assertNull(rem.scheduled[1])
        say("outra coisa amanhã às 9h")
        assertContains(say("apaga outra coisa"), "outra coisa")
        assertNull(brain.state.tasks.find { it.id == 2 })
    }

    @Test fun sinonimosNovos() = run {
        say("pagar luz hoje às 15h")
        assertContains(say("retira pagar luz"), "pagar luz")
        assertNull(brain.state.tasks.find { it.id == 1 })
        say("passar na farmácia amanhã às 9h")
        assertContains(say("elimina passar na farmácia"), "farmácia")
        say("ligar pro banco hoje às 15h")
        assertContains(say("altera pra amanhã às 10h"), "amanhã às 10:00")
        assertContains(say("mostra minhas tarefas"), "Ligar pro banco")
    }

    @Test fun feitoSemDizerQualComVariasParecidasPergunta() = run {
        say("ligar pra Ana amanhã às 9h")
        say("ligar pro banco amanhã às 10h")
        assertContains(say("feito ligar"), "De qual você tá falando?")
    }

    @Test fun lembreteComOAppAbertoEFeitoSemDizerQual() = run {
        say("tirar o bolo daqui a 30 minutos")
        clock = dt(2026, 11, 14, 10, 30)
        assertEquals("Lembra de tirar o bolo.", brain.onFired(1))
        assertEquals(listOf("Feito", "Adiar 10 min"), brain.messages.last().actions!!.map { it.label })
        assertContains(say("feito"), "tirar o bolo")
    }

    @Test fun botoesDaNotificacao() = run {
        say("ligar pro banco daqui a 5 minutos")
        clock = dt(2026, 11, 14, 10, 5)
        brain.onAction(1, NotificationAction.SNOOZE)
        assertContains(brain.messages.last().detail!!, "10:15")
        assertContains(brain.onAction(1, NotificationAction.DONE)!!, "ligar pro banco")
        assertTrue(brain.state.tasks[0].done)
    }

    @Test fun recorrenteFeitoNaoEncerra() = run {
        assertContains(say("tomar remédio todo dia às 8h"), "[todo dia às 08:00 · tomar remédio]")
        assertContains(say("feito 1"), "Próxima vez: todo dia às 08:00")
        assertFalse(brain.state.tasks[0].done)
    }

    @Test fun aoAbrirAvisaOQueVenceuComOAppFechado() = run {
        say("ligar pra mãe hoje às 11h")
        clock = dt(2026, 11, 14, 12, 0)
        val again = newBrain(store)
        assertContains(again.start().joinToString("\n"), "Passou a hora de ligar pra mãe (era hoje às 11:00)")
    }

    @Test fun memoriaContinuaDepoisDeFechar() = run {
        say("comprar pão amanhã às 7h")
        val again = newBrain(store)
        again.start()
        assertEquals("Comprar pão", again.state.tasks[0].text)
    }

    @Test fun simSozinhoNaoViraTarefa() = run {
        assertContains(say("sim"), "não entendi")
        assertEquals(0, brain.state.tasks.size)
    }
}

class ApresentacaoTest : BrainTestBase() {
    @Test fun naPrimeiraVezExplicaEOUmaSoVez() = run {
        val first = brain.messages.joinToString("\n") { it.text }
        assertContains(first, "Eu sou o Cisco, seu estagiário")
        assertContains(first, "como você falaria com uma pessoa")
        assertContains(first, "Como eu te aviso")
        assertContains(first, "Tudo fica neste celular")
        val again = newBrain(store)
        assertEquals(emptyList<String>(), again.start())
    }

    @Test fun quemJaUsavaVeAApresentacaoUmaVez() = run {
        val old = MemoryStorage(brain.state.deepCopy().also { it.onboarded = false })
        val updated = newBrain(old)
        assertEquals(5, updated.start().size)
    }

    @Test fun comoUsarRepete() = run { assertContains(say("como usar?"), "Eu sou o Cisco") }
}

class DiagnosticoTest : BrainTestBase() {
    @Test fun tudoAgendado() = run {
        say("pagar luz hoje às 15h")
        val r = say("diagnóstico")
        assertContains(r, "Permissão de notificação: liberada")
        assertContains(r, "Todos estão agendados certinho")
    }

    @Test fun lembreteSumiuDoAndroidAvisaEAgendaDeNovo() = run {
        say("pagar luz hoje às 15h")
        rem.pendingIds = emptyList() // o sistema apagou os alarmes
        rem.scheduled.clear()
        assertContains(say("por que não avisou?"), "Sumiram do Android: pagar luz")
        assertEquals(dt(2026, 11, 14, 15), rem.scheduled[1])
    }

    @Test fun testeManda1Minuto() = run {
        assertContains(say("teste"), "daqui a 1 minuto (10:01)")
        assertEquals(60, rem.tested)
    }

    @Test fun conectadoAoJarvisMandaODiagnosticoNaHora() = run {
        val remote = FakeRemote()
        val connected = newBrain(MemoryStorage(), remote = remote)
        connected.state.userName = ""
        connected.state.dailyAsked = true
        connected.start()
        connected.handle("pagar luz hoje às 15h")
        val reply = connected.handle("diagnóstico")[0]
        assertContains(reply, "mandei uma cópia disso pro jarvis agora")
        assertEquals(1, remote.pushed.size)
        assertContains(remote.pushed[0].lastDiagnosis!!.text, "Permissão de notificação: liberada")
    }

    @Test fun semJarvisDiagnosticoNormal() = run { assertNotContains(say("diagnóstico"), "mandei uma cópia") }

    @Test fun frasesDaFotoPedemDiagnostico() = run {
        for (phrase in listOf("Porque não me avisou", "Porque não me avisou?", "Você não me notificou", "por que não avisou?", "não chegou o aviso", "pq não me lembrou")) {
            assertContains(say(phrase), "Diagnóstico dos avisos")
            assertEquals(0, brain.state.tasks.size)
        }
    }

    @Test fun perguntaSemHoraNaoViraTarefaPedidoComInterrogacaoVira() = run {
        assertContains(say("cadê meu lembrete?"), "não entendi a pergunta")
        assertEquals("", say("pode me lembrar de ligar pra Ana?")) // sem hora: guardado
        assertEquals(listOf("Ligar pra Ana"), brain.state.notes.map { it.text })
    }
}

class ConfiguracaoGuiadaTest : BrainTestBase() {
    private fun lastActions(b: Brain) = b.messages.last().actions?.map { it.label } ?: emptyList()

    @Test fun aoInstalarApresentaPerguntaONomePedeABateriaESegueSozinho() = run {
        val phone = FakePhone(xiaomi = true, batteryOk = false, notificationsOk = true)
        val b = newBrain(MemoryStorage(), phone)
        b.state.dailyAsked = true
        val first = b.start().joinToString("\n")
        assertContains(first, "Eu sou o Cisco")
        assertContains(first, "como você quer que eu te chame?")
        assertNotContains(first, "liberações") // o nome vem antes
        val afterName = b.handle("Carol").joinToString("\n")
        assertContains(afterName, "Prazer, Carol!")
        assertContains(afterName, "preciso de umas liberações")
        assertEquals(listOf("Liberar bateria", "Pular"), lastActions(b))

        b.handle("liberar bateria")
        assertEquals(listOf("battery"), phone.opened)
        phone.batteryOk = true // ela tocou em "Permitir"
        assertContains(b.start().joinToString("\n"), "Início automático") // voltou ao app: segue sozinho

        b.handle("abrir início automático")
        assertTrue("autostart" in phone.opened)
        assertContains(b.handle("liguei").joinToString(), "Notificações flutuantes")
        assertContains(b.handle("pular").joinToString(), "cadeado")
        assertContains(b.handle("liguei").joinToString(), "Tudo pronto")
        assertEquals(listOf("Testar aviso"), lastActions(b))
        assertEquals(emptyList<String>(), b.start()) // não repete
    }

    @Test fun celularQueNaoEXiaomiEJaLiberadoSoConfirma() = run {
        val phone = FakePhone(xiaomi = false, batteryOk = true, notificationsOk = true)
        val b = newBrain(MemoryStorage(), phone)
        b.start()
        assertContains(b.handle("me chama de Ana").joinToString("\n"), "Tudo pronto")
    }

    @Test fun notificacoesBloqueadasVemPrimeiroEPermissoesRecomeca() = run {
        val phone = FakePhone(xiaomi = true, batteryOk = true, notificationsOk = false)
        val b = newBrain(MemoryStorage(), phone)
        b.start()
        assertContains(b.handle("pular").joinToString("\n"), "as notificações estão bloqueadas") // "pular" = sem nome
        phone.notificationsOk = true
        assertContains(b.start().joinToString("\n"), "Início automático")
        assertContains(b.handle("permissões").joinToString("\n"), "Início automático")
    }

    @Test fun noNavegadorNaoTemConfiguracao() = run { assertContains(say("permissões"), "só no celular") }
}
