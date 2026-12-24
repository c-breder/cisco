package br.cbreder.cisco.core

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaTest {
    @Test fun pretéritoParaVocê() {
        val verbos = listOf("passar", "beber", "abrir", "ir", "fazer", "pôr", "ver")
        assertEquals(listOf("passou", "bebeu", "abriu", "foi", "fez", "pôs", "viu"), verbos.map { pastTense(it) })
    }
    @Test fun assuntoCurto() {
        assertEquals("a farmácia", subjectOf("na farmácia"))
        assertEquals("o banco", subjectOf("ao banco"))
        assertNull(subjectOf("pra Ana")) // pessoa: não chama "Psiu, a Ana!"
        assertNull(subjectOf("pão"))
    }
    @Test fun avisosSemNomeNaoUsamPalavraComGênero() {
        val a = alertsFor("Passar na farmácia")
        assertEquals("Lembra de passar na farmácia.", a.first)
        assertTrue(!Regex("\\bcar[ao]\\b", RegexOption.IGNORE_CASE).containsMatchIn(a.nags.joinToString(" ")))
        assertEquals("Já passou na farmácia?", a.nags[0])
        assertEquals("Psiu, a farmácia!", a.nags[1])
    }
    @Test fun avisosComNomeETemporizador() {
        assertEquals("Carol, lembra de passar na farmácia.", alertsFor("Passar na farmácia", "Carol").first)
        assertEquals("Psiu, Carol! Vem aqui.", alertsFor(TIMER, "Carol").first)
        assertEquals("Tá na hora: reunião com a Ana.", alertsFor("Reunião com a Ana").first)
    }
    @Test fun nomeDitoDeVáriosJeitos() {
        assertEquals("Carol", nameFrom("me chama de carol"))
        assertEquals("Ana Paula", nameFrom("meu nome é ana paula"))
        assertNull(nameFrom("uma frase comprida demais para ser nome"))
    }
    @Test fun textosDosAvisos() {
        assertEquals("Psiu! Hora de passar na farmácia.", alertText("Passar na farmácia", 0))
        assertEquals("Ei, vem aqui!", alertText(TIMER, 1))
        assertEquals("Psiu, ainda tô esperando: passar na farmácia. Já fez? Toque em \"Feito\".", nagText("Passar na farmácia", 1))
        assertEquals(2L, NAG_EVERY_MIN)
    }
}

class DailyTest {
    private val now = LocalDateTime.of(2026, 11, 14, 15, 0)
    @Test fun tomeiAsDuasDaTardeVira14h() = assertEquals(Taken.At(LocalDateTime.of(2026, 11, 14, 14, 0)), takenAt("as 2", now))
    @Test fun horaQueNaoChegouEFuturo() = assertEquals(Taken.Future, takenAt("as 22h", now))
    @Test fun haDuasHoras() = assertEquals(Taken.At(LocalDateTime.of(2026, 11, 14, 13, 0)), takenAt("ha 2 horas", now))
    @Test fun semHoraENull() = assertNull(takenAt("", now))
    @Test fun periodos() {
        assertEquals(Period.MORNING, periodOf(LocalDateTime.of(2026, 11, 14, 5, 0)))
        assertEquals(Period.AFTERNOON, periodOf(LocalDateTime.of(2026, 11, 14, 12, 0)))
        assertEquals(Period.NIGHT, periodOf(LocalDateTime.of(2026, 11, 14, 4, 59)))
        assertEquals("2026-11-13", slotDay(LocalDateTime.of(2026, 11, 14, 3, 0)))
    }
}

class RulesTest {
    private val now = LocalDateTime.of(2026, 11, 14, 16, 0)
    private fun ctx(
        pending: Pending? = null,
        actions: List<String> = emptyList(),
        firedId: Int? = null,
        fired: FiredTask? = null,
        setup: SetupStep? = null,
    ) = RulesContext(now, pending, setup, actions, firedId, fired, daily = listOf(TDAH.toCheck()))
    private fun i(text: String, c: RulesContext = ctx()) = interpret(text, c)

    @Test fun exemploDaFarmáciaViraTarefaComTempoRelativo() {
        val r = i("1h hora passar na farmácia")
        assertTrue(r is Intent.TaskNew)
        r as Intent.TaskNew
        assertEquals("Passar na farmácia", r.`when`.task)
        assertEquals(3_600_000L, r.`when`.relativeMs)
    }
    @Test fun tiposDeMensagem() {
        assertTrue(i("guarde na memória o pneu é aro 15") is Intent.NoteSave)
        assertEquals(Intent.Diagnose, i("por que não me avisou?"))
        assertEquals(Intent.QuestionUnknown, i("cadê o lembrete?"))
        assertEquals(Intent.TaskDone("farmácia"), i("feito farmácia"))
        assertEquals(Intent.TaskSnooze(null, "10 min"), i("adia 10 min"))
        assertEquals(Intent.NameSet("Carol"), i("me chama de Carol"))
    }
    @Test fun guardarNaMemória() {
        assertEquals(Intent.NoteSave("o pneu é aro 15"), i("guarde na memória o pneu é aro 15"))
        assertEquals(Intent.NoteSave("o código do portão é 1234"), i("o código do portão é 1234, guarde na memória"))
        assertTrue(i("guarda a roupa amanhã às 10h") is Intent.TaskNew) // tem hora e não fala em memória
    }
    @Test fun listasEComandosCurtos() {
        assertEquals(Intent.ListTasks(ListScope.TODAY), i("hoje"))
        assertEquals(Intent.ListTasks(ListScope.TOMORROW), i("amanhã"))
        assertEquals(Intent.ListTasks(ListScope.WEEK), i("lista da semana"))
        assertEquals(Intent.Help, i("ajuda"))
        assertEquals(Intent.Test, i("teste"))
        assertEquals(Intent.Mistake, i("erro"))
        assertEquals(Intent.NumberAlone(7), i("7"))
        assertEquals(Intent.ChatDeleteLast, i("apagar última mensagem"))
        assertEquals(Intent.ChatClearAsk, i("limpar conversa"))
        assertEquals(Intent.Greet("Bom dia"), i("bom dia"))
        assertEquals(Intent.TaskDelete("comprar pão"), i("apaga comprar pão"))
        assertEquals(Intent.TaskDelete("3"), i("apaga 3"))
        assertEquals(Intent.TaskSnooze(3, "30 min"), i("adia 3 30 min"))
    }
    @Test fun jarvis() {
        assertEquals(Intent.RemoteConnect("jarvis.tail1234.ts.net:8443"), i("conectar jarvis jarvis.tail1234.ts.net:8443"))
        assertEquals(Intent.RemoteStatus, i("jarvis"))
        assertEquals(Intent.RemoteDisconnect, i("desconectar jarvis"))
        assertEquals(Intent.RemotePairHelp, i("cisco-parear"))
    }
    @Test fun lembrarDaMemória() {
        assertEquals(Intent.NoteRecall("código do portão"), i("o que você sabe sobre código do portão?"))
        assertEquals(Intent.NoteList, i("memória"))
    }
    @Test fun remédioDeTdah() {
        assertEquals(Intent.DailyTaken("tdah", ""), i("tomei"))
        assertEquals(Intent.DailyTaken("tdah", " o remedio de tdah as 14h"), i("tomei o remédio de TDAH às 14h"))
        assertEquals(Intent.DailyNotTaken("tdah"), i("não tomei o remédio de TDAH"))
        assertEquals(Intent.DailySkip("tdah"), i("não vou tomar essa dose hoje"))
        assertEquals(Intent.DailyRemind("tdah", " em 10 minutos"), i("me lembra do remédio de TDAH em 10 minutos"))
        assertTrue(i("tomei banho") !is Intent.DailyTaken) // "tomei banho" não é remédio
    }
    @Test fun sóValeQuandoFoiAPergunta() {
        val pending = Pending.Daily("tdah", "2026-11-14:2")
        val ask = listOf("tomei remedio de tdah")
        assertEquals(Intent.DailyTaken("tdah"), i("sim", ctx(pending, ask)))
        assertEquals(Intent.DailyNotTaken("tdah"), i("ainda não", ctx(pending, ask)))
        assertTrue(i("sim", ctx(pending)) !is Intent.DailyTaken)
    }
    @Test fun simDepoisDeUmLembreteConclui() {
        val fired = FiredTask("Passar na farmácia", daily = false)
        assertEquals(Intent.TaskDoneLastFired, i("sim", ctx(firedId = 5, fired = fired)))
        assertEquals(Intent.TaskDoneLastFired, i("passei", ctx(firedId = 5, fired = fired)))
        assertEquals(Intent.TaskDoneLastFired, i("já passei na farmácia", ctx(firedId = 5, fired = fired)))
        assertEquals(Intent.TaskDoneLastFired, i("fiz", ctx(firedId = 5, fired = FiredTask("Reunião", false))))
        assertTrue(i("passei", ctx()) !is Intent.TaskDoneLastFired)
    }
    @Test fun respostaAQuando() {
        val c = ctx(Pending.AskWhen(4))
        val r = i("tem hora sim, 14:16", c)
        assertTrue(r is Intent.TaskWhen)
        assertEquals(4, (r as Intent.TaskWhen).taskId)
        assertEquals(Intent.TaskKeepUndated(4), i("só anota", c))
    }
    @Test fun horaLogoDepoisDeGuardarSemHora() {
        val r = i("às 14h", ctx(Pending.NoteWhen(2)))
        assertTrue(r is Intent.NoteWhen)
        assertEquals(2, (r as Intent.NoteWhen).noteId)
    }
    @Test fun respostasAPerguntasEmAberto() {
        assertEquals(Intent.SuggestAccept, i("sim", ctx(Pending.Suggest(1))))
        assertEquals(Intent.SuggestReject, i("não", ctx(Pending.Suggest(1))))
        assertEquals(Intent.LearnConfirm, i("sim", ctx(Pending.ConfirmLearn("a", "b"))))
        assertEquals(Intent.LearnCancel, i("não", ctx(Pending.ConfirmLearn("a", "b"))))
        assertEquals(Intent.TaskDelete("3"), i("3", ctx(Pending.Which(WhichAction.DELETE))))
        assertEquals(Intent.TaskDone("a farmácia"), i("a farmácia", ctx(Pending.Which(WhichAction.DONE))))
        assertEquals(Intent.DailyLink(8, "tdah"), i("sim", ctx(Pending.LinkDaily(8, "tdah"), listOf("não, é outro"))))
        assertEquals(Intent.DailyUnlink(8), i("não", ctx(Pending.LinkDaily(8, "tdah"), listOf("não, é outro"))))
        assertEquals(Intent.NameSet("Ester"), i("Ester", ctx(Pending.AskName)))
        assertTrue(i("comprar pão", ctx(Pending.AskName)) is Intent.TaskNew)
    }
    @Test fun confirmarLimparEResetar() {
        assertEquals(Intent.ChatClearConfirm, i("sim", ctx(actions = listOf("confirmar limpar conversa"))))
        assertEquals(Intent.ChatClearCancel, i("não", ctx(actions = listOf("confirmar limpar conversa"))))
        assertEquals(Intent.ResetAsk, i("resetar cisco"))
        assertEquals(Intent.ResetConfirm, i("confirmar resetar cisco"))
    }
    @Test fun semEntenderEQuaseNada() {
        assertEquals(Intent.Unknown, i("ok"))
        val t = i("5 minutos") as Intent.TaskNew // só o tempo: temporizador sem nome
        assertEquals(300_000L, t.`when`.relativeMs)
        assertNotNull(t)
    }
    @Test fun configuraçãoGuiada() {
        assertEquals(Intent.SetupStart, i("permissões"))
        assertEquals(Intent.SetupNext, i("liguei", ctx(setup = SetupStep.BATTERY)))
        assertTrue(i("liguei") !is Intent.SetupNext)
    }
}
