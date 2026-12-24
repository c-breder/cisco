package br.cbreder.cisco.core

import java.io.File
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StateJsonTest : BrainTestBase() {
    private val json = StateJson(ZoneId.of("America/Sao_Paulo"))

    @Test fun ciclaSemPerderNada() = run {
        brain.state.userName = "Carol"
        say("1h passar na farmácia")
        say("comprar pilhas")
        say("tomar remédio todo dia às 8h")
        say("sim")
        say("tomei")
        say("risca a 1")
        say("erro")
        val first = json.toJson(brain.state)
        val back = json.fromJson(first)
        assertEquals(first, json.toJson(back))
        assertEquals(brain.state.tasks.size, back.tasks.size)
        assertEquals(brain.state.messages.size, back.messages.size)
        assertEquals(brain.state.dailyLog, back.dailyLog)
        assertEquals(brain.state.pending, back.pending)
    }

    @Test fun lerOFormatoDoAppWeb() {
        // trecho do localStorage "estagiario.v1" do app web (datas em UTC; São Paulo = UTC-3)
        val old = """{"version":1,"tasks":[{"id":1,"text":"Passar na farmácia","due":"2026-11-14T14:00:00.000Z","repeat":null,"done":false,
          "createdAt":"2026-11-14T13:00:00.000Z","alerts":{"first":"Lembra de passar na farmácia.","nags":["Já passou na farmácia?"]},"awaiting":"2026-11-14T14:00:00.000Z"},
          {"id":2,"text":"Tomar remédio","due":"2026-11-15T11:00:00.000Z","repeat":{"kind":"weekly","weekday":1},"done":false,"createdAt":"2026-11-14T13:00:00.000Z","daily":{"key":"tdah","slot":"2026-11-15:2"}}],
          "messages":[{"from":"me","text":"oi","ts":"2026-11-14T13:00:00.000Z"},{"from":"bot","text":"Oi!","ts":"2026-11-14T13:00:01.000Z","actions":[{"label":"Feito","say":"feito 1"}],"detail":"x","made":{"task":1}}],
          "nextId":3,"pending":{"kind":"ask_when","taskId":1,"soft":true},"lastFiredId":null,"onboarded":true,"userName":"Carol","nameAsked":true,"setup":"battery",
          "history":[{"kind":"scheduled","key":"passar farmacia","at":"2026-11-14T13:00:00.000Z","due":"2026-11-14T14:00:00.000Z"}],
          "notes":[{"id":5,"text":"Pneu aro 15","createdAt":"2026-11-14T13:00:00.000Z"}],
          "dailyLog":[{"key":"tdah","slot":"2026-11-14:1","answer":"skipped","at":"2026-11-14T13:00:00.000Z"}],
          "learned":[{"key":"risca a {0}","right":"apaga a {0}","example":"risca a 1","at":"2026-11-14T13:00:00.000Z"}],"cleanup20261117":true}"""
        val s = json.fromJson(old)
        assertEquals(2, s.tasks.size)
        assertEquals(dt(2026, 11, 14, 11, 0), s.tasks[0].due) // 14:00Z = 11:00 em São Paulo
        assertEquals(dt(2026, 11, 14, 11, 0), s.tasks[0].awaiting)
        assertEquals(Repeat.Weekly(1), s.tasks[1].repeat)
        assertEquals(DailyRef("tdah", "2026-11-15:2"), s.tasks[1].daily)
        assertEquals(Pending.AskWhen(1, true), s.pending)
        assertNull(s.lastFiredId)
        assertEquals("Carol", s.userName)
        assertEquals(SetupStep.BATTERY, s.setup)
        assertEquals(Made(task = 1), s.messages[1].made)
        assertEquals("feito 1", s.messages[1].actions!![0].say)
        assertEquals(DailyAnswer.SKIPPED, s.dailyLog[0].answer)
        assertEquals("apaga a {0}", s.learned[0].right)
        assertTrue(s.cleanup20261117)
        assertEquals(5, s.notes[0].id)
    }

    @Test fun lerACopiaQueOJarvisGuarda() {
        val copy = """{"sentAt":"2026-11-14T13:00:00.000Z","state":{"version":1,"tasks":[{"id":1,"text":"Pagar luz","due":null,"repeat":null,"done":false,"createdAt":"2026-11-14T13:00:00.000Z"}],"messages":[],"nextId":2,"pending":null,"lastFiredId":null}}"""
        assertEquals("Pagar luz", json.fromJson(copy).tasks[0].text)
    }

    @Test fun arquivoSalvaECarregaEOBrainContinua() = run {
        val dir = File.createTempFile("cisco", "").also { it.delete(); it.mkdirs() }
        val file = File(dir, "estado.json")
        val storage = FileStorage(file, json)
        val b = newBrain(storage)
        b.state.userName = ""
        b.state.dailyAsked = true
        b.start()
        b.handle("comprar pão amanhã às 7h")
        assertTrue(file.exists())
        assertTrue(!File(dir, "estado.json.tmp").exists())
        val again = newBrain(FileStorage(file, json))
        again.start()
        assertEquals("Comprar pão", again.state.tasks[0].text)
        assertNotNull(again.state.tasks[0].alerts)
    }

    @Test fun arquivoCorrompidoNaoDerrubaOApp() {
        val file = File.createTempFile("cisco", ".json").also { it.writeText("{ isso não é json") }
        assertNull(FileStorage(file, json).load())
    }
}
