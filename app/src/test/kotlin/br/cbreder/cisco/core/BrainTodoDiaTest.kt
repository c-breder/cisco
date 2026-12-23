package br.cbreder.cisco.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun assertContains(text: String, part: String) = assertTrue("esperava conter <$part> em <$text>", part in text)
private fun assertNotContains(text: String, part: String) = assertFalse("não esperava <$part> em <$text>", part in text)

class TarefaDeTodoDiaTest : BrainTestBase() {
    private fun at(d: Int, h: Int, min: Int = 0) = dt(2026, 11, d, h, min)
    private suspend fun abrir(): List<String> {
        val before = brain.messages.size
        brain.start()
        return brain.messages.drop(before).filter { it.from == Sender.BOT }.map { it.text }
    }

    @Test fun ciscoNoComecoNaoEntraNoNome() = run {
        brain.state.userName = "Carol"
        assertEquals(
            "Claro, Carol!\n[todo dia às 08:00 · tomar o remedio]\nEsse é o remédio de TDAH da manhã?",
            say("Cisco me lembre de tomar o remedio todo dia as 8h"),
        )
        assertContains(say("Cisco, comprar pão amanhã às 9h"), "· comprar pão]")
    }

    @Test fun lembreteTocaETomeiMarcaEssaTarefaNaoADoseDeTdah() = run {
        say("me lembre de tomar o remedio todo dia as 8h")
        val t = brain.state.tasks[0]
        clock = at(15, 8)
        brain.onFired(t.id)
        assertEquals(clock, t.awaiting)
        assertEquals("Boa! Próxima vez: todo dia às 08:00.\n[feito · tomar o remedio]", say("tomei"))
        assertNull(t.awaiting)
        assertFalse(t.done) // continua todo dia
        assertEquals(0, brain.state.dailyLog.size)
    }

    @Test fun outrasFormasDeDizerQueFez() = run {
        for (reply in listOf("tomei o remedio", "já tomei", "sim, tomei", "Tomei o remédio")) {
            say("tomar o remedio todo dia às 8h")
            val t = brain.state.tasks.last()
            clock = at(15, 8)
            brain.onFired(t.id)
            assertContains(say(reply), "Próxima vez")
            brain.state.tasks = mutableListOf()
            clock = at(14, 10)
        }
    }

    @Test fun tomeiBanhoNaoFechaOLembreteDoRemedio() = run {
        say("tomar o remedio todo dia às 8h")
        val t = brain.state.tasks[0]
        clock = at(15, 8)
        brain.onFired(t.id)
        say("tomei banho")
        assertNotNull(t.awaiting)
    }

    @Test fun outrosVerbosPasseiLigueiBebiFiz() = run {
        val cases = listOf(
            "passar na farmácia às 15h" to "passei", "ligar pra mãe às 15h" to "liguei", "beber água às 15h" to "bebi",
            "fazer a janta às 15h" to "fiz", "pagar a luz às 15h" to "paguei",
        )
        for ((task, said) in cases) {
            brain.state.tasks = mutableListOf()
            clock = at(14, 10)
            say(task)
            val t = brain.state.tasks[0]
            clock = at(14, 15)
            brain.onFired(t.id)
            assertNotContains(say(said), "não entendi")
            assertTrue(t.done)
        }
    }

    @Test fun lembreteTocouComOAppFechadoPerguntaEContinuaPerguntandoAteResponder() = run {
        say("me lembre de tomar o remedio todo dia as 8h")
        val t = brain.state.tasks[0]
        clock = at(15, 8, 30)
        val first = abrir()
        assertContains(first.joinToString("\n"), "Já tomou o remedio?")
        assertEquals(at(15, 8), t.awaiting)
        assertFalse("Já tomou o remedio?" in abrir()) // a pergunta ainda está na tela
        say("oi")
        say("lista")
        say("o que tenho amanhã?")
        clock = at(15, 9, 30)
        assertContains(abrir().joinToString("\n"), "Já tomou o remedio?") // voltou ao app: pergunta de novo
        say("tomei")
        clock = at(15, 11)
        assertNotContains(abrir().joinToString("\n"), "Já tomou o remedio?")
    }

    @Test fun insistenciaNoCelularContaAPartirDoLembreteSemResposta() = run {
        say("tomar o remedio todo dia às 8h")
        val t = brain.state.tasks[0]
        clock = at(15, 8, 20)
        brain.start()
        assertEquals(at(15, 8), t.awaiting)
        assertTrue(t.id in rem.nagged)
    }

    @Test fun seAUltimaPerguntaFoiADoseDeTdahTomeiVaiParaEla() = run {
        say("tomar vitamina todo dia às 8h")
        val t = brain.state.tasks[0]
        clock = at(15, 8)
        brain.onFired(t.id)
        clock = at(15, 11)
        brain.start() // cumprimento + pergunta do TDAH
        assertContains(say("tomei"), "remédio de TDAH")
        assertNotNull(t.awaiting)
    }
}

class RemedioLigadoAoTdahTest : BrainTestBase() {
    private fun at(d: Int, h: Int, min: Int = 0) = dt(2026, 11, d, h, min)
    private suspend fun abrir(): String {
        val before = brain.messages.size
        brain.start()
        return brain.messages.drop(before).filter { it.from == Sender.BOT }.joinToString("\n") { it.text }
    }

    @Test fun aFraseExataTodoDiTenhoQueEAPerguntaDoTdah() = run {
        brain.state.userName = "Carol"
        val reply = say("cisco tenho que tomar remedio todo di as 8h")
        assertEquals("Claro, Carol!\n[todo dia às 08:00 · tomar remedio]\nEsse é o remédio de TDAH da manhã?", reply)
        assertEquals(listOf("Sim", "Não, é outro"), brain.messages.last().actions!!.map { it.label })
        assertContains(say("sim"), "conto como a dose da manhã do remédio de TDAH")
        assertEquals("tdah", brain.state.tasks[0].dailyLink)
    }

    @Test fun naoDeixaComoLembreteSeparado() = run {
        say("tomar remédio de pressão todo dia às 8h")
        assertEquals("Tá bom, fica como um lembrete separado.", say("não, é outro"))
        assertNull(brain.state.tasks[0].dailyLink)
    }

    @Test fun seAFraseJaDizTdahLigaSemPerguntar() = run {
        assertContains(say("tomar o remédio de TDAH todo dia às 8h"), "conto como a dose da manhã")
        assertEquals("tdah", brain.state.tasks[0].dailyLink)
    }

    @Test fun remedioANoitePerguntaADoseDaNoiteOutrasTarefasNaoPerguntam() = run {
        assertContains(say("tomar remédio todo dia às 21h"), "Esse é o remédio de TDAH da noite?")
        brain.state.pending = null
        assertNotContains(say("beber água todo dia às 8h"), "TDAH")
        assertNotContains(say("tomar remédio amanhã às 8h"), "TDAH") // só uma vez, não é de todo dia
    }

    @Test fun lembreteDas8hTocaTomeiContaADoseDaManha() = run {
        say("tenho que tomar remedio todo dia as 8h")
        say("sim")
        val t = brain.state.tasks[0]
        clock = at(15, 8)
        brain.onFired(t.id)
        assertEquals("Boa! Te lembro da próxima às 13:00.\n[08:00 · remédio de TDAH da manhã · próxima 13:00]", say("tomei"))
        val last = brain.state.dailyLog.last()
        assertEquals("tdah", last.key)
        assertEquals("2026-11-15:1", last.slot)
        assertEquals(DailyAnswer.TAKEN, last.answer)
        assertNull(t.awaiting)
        assertFalse(t.done)
        assertEquals(16, t.due!!.dayOfMonth) // amanhã às 8h de novo
    }

    @Test fun terceiraDoseDepoisDas21hNaoEMarcada() = run {
        clock = at(15, 8, 30)
        say("tomei") // 1ª dose
        clock = at(15, 17, 55) // 2ª dose: a 3ª seria 22:55, passa do limite das 21h
        assertContains(say("tomei"), "Essa era a última de hoje. Te lembro amanhã às 08:00")
        val next = brain.state.tasks.last { it.daily != null }
        assertEquals(16, next.due!!.dayOfMonth)
        assertEquals(8, next.due!!.hour)
    }

    @Test fun terceiraDoseAteAs21hAindaEMarcada() = run {
        clock = at(15, 8, 30)
        say("tomei")
        clock = at(15, 15, 55) // 2ª dose: a 3ª seria 20:55, ainda cabe
        assertContains(say("tomei"), "Te lembro da próxima às 20:55")
    }

    @Test fun segundaDoseTardeAindaEMarcada() = run {
        clock = at(15, 17, 55) // 1ª dose do dia: a 2ª vale 22:55 (o limite é só da 3ª)
        assertContains(say("tomei"), "Te lembro da próxima às 22:55")
    }

    @Test fun antesDas8hNaoPerguntaADoseDaManhaDepoisPerguntaUmaVezSo() = run {
        say("tenho que tomar remedio todo dia as 8h")
        say("sim")
        clock = at(15, 7)
        assertEquals("Bom dia!\nHoje ainda tem: 08:00 tomar remedio.", abrir()) // o lembrete das 8h ainda vai tocar
        clock = at(15, 9, 30) // tocou com o app fechado e ninguém respondeu
        assertEquals("Bom dia! Já tomou o remédio de TDAH da manhã?", abrir())
    }

    @Test fun tomouPelaPerguntaDoTdahOLembreteParaDeInsistir() = run {
        say("tenho que tomar remedio todo dia as 8h")
        say("sim")
        val t = brain.state.tasks[0]
        clock = at(15, 8)
        brain.onFired(t.id)
        say("tomei o remédio de TDAH")
        assertNull(t.awaiting)
    }
}

class ErrosDoHistoricoTest : BrainTestBase() {
    private fun texts() = brain.messages.map { it.text }
    private fun ids() = brain.state.tasks.map { it.id }

    @Test fun todasAsManhasAs8hMeLembreDoMeuRemedio() = run {
        brain.state.userName = "Carol"
        assertContains(say("Todas as manhãs as 8h me lembre do meu remédio"), "[todo dia às 08:00 · meu remédio]")
        assertEquals(Repeat.Daily, brain.state.tasks[0].repeat)
    }

    @Test fun todaNoiteETodasAsTardesSemHoraUsamAHoraDoPeriodo() = run {
        assertContains(say("toda noite tomar vitamina"), "[todo dia às 20:00 · tomar vitamina]")
        assertContains(say("todas as tardes beber água"), "[todo dia às 15:00 · beber água]")
    }

    @Test fun apagueEssaUltimaTarefa() = run {
        say("ligar pra mãe amanhã às 10h")
        say("comprar pão amanhã às 9h")
        assertContains(say("Apague essa última tarefa"), "comprar pão")
        assertEquals(listOf("Ligar pra mãe"), brain.state.tasks.map { it.text })
    }

    @Test fun apagaIssoLogoDepoisDeGuardarSemHoraApagaAAnotacao() = run {
        say("comprar pilhas")
        assertContains(say("apaga isso"), "esqueci: \"Comprar pilhas\"")
        assertEquals(0, brain.state.notes.size)
    }

    @Test fun deQualMais25ApagaO25() = run {
        say("ligar pra mãe amanhã às 10h")
        say("ligar pro pai amanhã às 11h")
        val a = ids()[0]
        assertNotContains(say("Apague"), "De qual") // sem dizer qual: a última de que falamos
        say("ligar pro pai amanhã às 11h")
        assertContains(say("apaga ligar"), "De qual você tá falando?")
        assertContains(say(a.toString()), "ligar pra mãe")
        assertEquals(0, brain.state.notes.size)
        assertFalse(a in ids())
    }

    @Test fun numeroSozinhoSemPerguntaPerguntaOQueFazerNaoGuarda() = run {
        assertContains(say("25"), "\"apaga 25\"")
        assertEquals(0, brain.state.notes.size)
    }

    @Test fun apagueA26AchaAAnotacao() = run {
        say("comprar pilhas")
        val n = brain.state.notes[0].id
        assertContains(say("Apague a $n"), "esqueci")
        assertEquals(0, brain.state.notes.size)
    }

    @Test fun apagarMensagem27ApagaOItem27() = run {
        say("tomar remédio todo dia às 8h")
        brain.state.pending = null
        val remedio = brain.state.tasks[0].id
        say("Cisco me lembre de mandar mensagem professor as 9h")
        say("Apagar mensagem $remedio")
        assertEquals(listOf("Mandar mensagem professor"), brain.state.tasks.map { it.text })
    }

    @Test fun erroDesfazATarefaApagadaPorEngano() = run {
        brain.state.userName = "Carol"
        say("tomar remédio todo dia às 8h")
        brain.state.pending = null
        say("mandar mensagem professor amanhã às 9h")
        val before = brain.state.tasks.map { it.text }
        say("Apagar mensagem professor") // apagou a errada (de propósito, para testar o "erro")
        assertEquals(1, brain.state.tasks.size)
        val reply = say("Erro")
        assertContains(reply, "Desfiz o que eu tinha feito com \"Apagar mensagem professor\"")
        assertEquals(before, brain.state.tasks.map { it.text })
        assertFalse("Apagar mensagem professor" in texts()) // a conversa errada saiu da tela
        assertFalse("Erro" in texts())
        val mistake = brain.state.mistakes.last()
        assertEquals("Apagar mensagem professor", mistake.said)
        assertContains(mistake.did.joinToString(" "), "mandar mensagem professor")
        assertEquals(0, brain.state.notes.size) // "Erro" não vira anotação
        assertEquals("você: Apagar mensagem professor", mistake.recent.last())
        assertContains(mistake.recent.joinToString(" "), "mandar mensagem professor amanhã às 9h")
    }

    @Test fun erroDepoisDeCriarTarefaErradaElaSomeEOAvisoECancelado() = run {
        say("Todas as manhãs as 8h me lembre do meu remédio")
        val id = brain.state.tasks[0].id
        say("erro")
        assertEquals(0, brain.state.tasks.size)
        assertNull(rem.scheduled[id])
    }

    @Test fun erroSemNadaParaDesfazer() = run {
        brain.state.undo = null
        assertContains(say("erro"), "Não tenho nada pra desfazer")
    }

    @Test fun tarefaSemVerboRemedioTomeiFecha() = run {
        say("Remédio todo dia as 8h")
        say("não, é outro")
        val t = brain.state.tasks[0]
        clock = dt(2026, 11, 15, 8, 0)
        brain.onFired(t.id)
        assertContains(say("tomei"), "Próxima vez")
        assertNull(t.awaiting)
    }
}

class AprenderComOErroTest : BrainTestBase() {
    @Test fun erroComoVoceQueriaDizerAprendeNaProximaEntendeSozinho() = run {
        brain.state.userName = "Carol"
        say("ligar pra mãe amanhã às 10h")
        say("pagar a luz amanhã às 9h")
        val luz = brain.state.tasks.find { it.text == "Pagar a luz" }!!.id
        val mae = brain.state.tasks.find { it.text == "Ligar pra mãe" }!!.id
        say("risca a $mae") // o Cisco não conhece "risca": guarda como anotação
        assertContains(say("erro"), "Como você queria dizer?")
        val asked = say("apaga a $mae")
        assertContains(asked, "Entendo \"risca a $mae\" como \"apaga a $mae\"") // pergunta antes de aprender
        val taught = say("sim, aprende")
        assertContains(taught, "Aprendi: quando você disser \"risca a $mae\", vou entender \"apaga a $mae\".")
        assertEquals(listOf(luz), brain.state.tasks.map { it.id })
        // agora com outro número: o molde vale
        val r = say("risca a $luz")
        assertContains(r, "pagar a luz")
        assertEquals(0, brain.state.tasks.size)
        assertEquals("entendi como: \"apaga a $luz\"", brain.messages.find { it.text == "risca a $luz" }!!.detail)
    }

    @Test fun aFraseDaCorrecaoAindaNaoEntendidaNaoViraCorrecao() = run {
        say("xpto 3")
        say("erro")
        say("blá blá?")
        assertEquals(0, brain.state.learned.size)
    }

    @Test fun naoConfirmarACorrecaoNaoAprendeNada() = run {
        say("xpto 3")
        say("erro")
        val asked = say("apaga 3")
        assertContains(asked, "Entendo \"xpto 3\" como \"apaga 3\"")
        assertEquals("Tá bom, não vou aprender isso como correção.", say("não, deixa"))
        assertEquals(0, brain.state.learned.size)
    }

    @Test fun correcaoAprendidaErradaDaPraApagarSoEla() = run {
        say("bota remédio pra 8h") // vira tarefa
        say("erro")
        say("comprar pão amanhã") // pergunta antes de aprender
        say("sim, aprende") // confirma mesmo sendo a correção errada
        assertEquals(1, brain.state.learned.size)
        assertContains(say("esquece a correção 1"), "esqueci: quando você dizia \"bota remédio pra 8h\"")
        assertEquals(0, brain.state.learned.size)
    }

    @Test fun oQueVoceAprendeuMostraNumeradasEEsqueceAsCorrecoesApagaTodas() = run {
        say("risca a 1")
        say("erro")
        say("apaga a 1")
        say("sim, aprende")
        assertContains(say("o que você aprendeu?"), "1. \"risca a 1\" = \"apaga a N\"")
        assertContains(say("esquece as correções"), "esqueci as correções")
        assertEquals(0, brain.state.learned.size)
    }
}

class ArrumacaoDe17Test : BrainTestBase() {
    @Test fun zeraTarefasAnotacoesCorrecoesMantemHabitosEAgendaAProximaDose() = run {
        clock = dt(2026, 11, 17, 9, 0) // 09:00, a dose das 8h já "passou"
        val dirtyState = brain.state.deepCopy().also {
            it.cleanup20261117 = false
            it.tasks = mutableListOf(Task(99, "lixo", null, null, false, clock))
            it.notes = mutableListOf(Note(1, "nota perdida", clock))
            it.learned = mutableListOf(Learned("lista", "erro no remedio", "Lista", clock))
            it.history = mutableListOf(HabitEvent.Created("remedio", clock))
            it.dailyLog = mutableListOf(DailyEntry("tdah", "2026-11-17:1", DailyAnswer.TAKEN, dt(2026, 11, 17, 14, 0))) // lixo de hoje, hora errada
        }
        val b = newBrain(MemoryStorage(dirtyState))
        val replies = b.start().joinToString("\n")
        assertContains(replies, "Arrumei a bagunça de ontem")
        assertContains(replies, "próxima às 13:00") // 8h + 5h, não a hora em que abriu o app
        assertEquals(1, b.state.tasks.size) // a tarefa "lixo" sumiu; só sobra a da próxima dose
        assertEquals(DailyRef("tdah", "2026-11-17:2"), b.state.tasks[0].daily)
        assertEquals(dt(2026, 11, 17, 13, 0), b.state.tasks[0].due)
        assertEquals(0, b.state.notes.size)
        assertEquals(0, b.state.learned.size)
        assertEquals(1, b.state.history.size) // hábitos preservados
        assertTrue(b.state.cleanup20261117)
        // abrir de novo não repete a arrumação
        assertNotContains(b.start().joinToString("\n"), "Arrumei a bagunça")
    }
}

// No celular, cada agendamento demora (conversa com o Android). Tocar no botão da notificação abre o app,
// e o start() reagenda tudo ao mesmo tempo que o "Feito" cancela: sem fila, o reagendamento terminava
// depois do cancelamento e deixava a insistência tocando com a tarefa já feita.
private class SlowReminders(private val scope: CoroutineScope) : FakeReminders() {
    var during: ((Int) -> Deferred<*>?)? = null
    var clicked: Deferred<*>? = null

    override suspend fun schedule(task: Task, nag: Boolean, nagFrom: java.time.LocalDateTime?) {
        cancel(task.id)
        if (task.done || task.due == null) return
        val click = during
        if (click != null) {
            // o clique chega bem no meio do agendamento desta tarefa
            clicked = click(task.id)
            if (clicked != null) during = null
        }
        delay(5) // Android ainda gravando o aviso
        scheduled[task.id] = task.due
        if (nag) nagged.add(task.id)
    }
}

class FeitoEnquantoOAppAbreTest : BrainTestBase() {
    @Test fun tarefaComumFeitoPelaNotificacaoNoMeioDoStartNaoDeixaInsistencia() = runBlocking {
        val slow = SlowReminders(this)
        val b = Brain(MemoryStorage(), slow, { clock }, { 0.0 })
        b.state.userName = ""
        b.start()
        b.handle("me lembra de ligar pra Ana às 10:30")
        val t = b.state.tasks.last()
        clock = dt(2026, 11, 14, 10, 31) // tocou com o app fechado
        slow.during = { id -> if (id == t.id) async { b.onAction(t.id, NotificationAction.DONE) } else null }
        b.start() // abriu o app pelo botão da notificação
        slow.clicked?.await()
        assertTrue(t.done)
        assertFalse(t.id in slow.nagged)
        assertNull(slow.scheduled[t.id])
    }

    @Test fun remedioTomeiNoMeioDoStartNaoDeixaADoseInsistindo() = runBlocking {
        val slow = SlowReminders(this)
        val b = Brain(MemoryStorage(), slow, { clock }, { 0.0 })
        b.state.userName = ""
        b.start()
        clock = dt(2026, 11, 15, 9, 0)
        b.start()
        b.handle("me lembre do remédio de TDAH em 10 minutos")
        val dose = b.state.tasks.last()
        clock = dt(2026, 11, 15, 9, 12) // o lembrete de 10 min tocou com o app fechado
        slow.during = { id -> if (id == dose.id) async { b.onAction(dose.id, NotificationAction.DONE) } else null }
        b.start()
        slow.clicked?.await()
        assertTrue(dose.done)
        assertFalse(dose.id in slow.nagged)
    }
}
