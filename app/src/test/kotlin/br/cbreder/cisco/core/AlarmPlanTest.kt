package br.cbreder.cisco.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmPlanTest {
    private val now = dt(2026, 11, 14, 10, 0)
    private fun task(due: java.time.LocalDateTime?, repeat: Repeat? = null, daily: DailyRef? = null) =
        Task(7, "Passar na farmácia", due, repeat, false, now, alerts = alertsFor("Passar na farmácia"), daily = daily)

    @Test fun tarefaComumTemUmAvisoNaHora() {
        val plan = AlarmPlan.forTask(task(dt(2026, 11, 14, 11)), nag = false, nagFrom = null, now = now)
        assertEquals(listOf(AlarmSpec(7, dt(2026, 11, 14, 11), "Lembra de passar na farmácia.")), plan)
    }

    @Test fun avisoPrincipalLevaOsTextosDaInsistencia() {
        val plan = AlarmPlan.forTask(task(dt(2026, 11, 14, 11)), nag = true, nagFrom = null, now = now)
        assertEquals(1, plan.size) // a insistência só começa quando o principal tocar
        assertEquals(7, plan[0].id)
        assertEquals(task(null).alerts!!.nags.size, plan[0].nags.size)
        assertEquals("Já passou na farmácia?", plan[0].nags[0])
        assertTrue(AlarmPlan.forTask(task(dt(2026, 11, 14, 11)), nag = false, nagFrom = null, now = now)[0].nags.isEmpty())
    }

    @Test fun cadaAvisoRepetidoAgendaOSeguinteDe2Em2Minutos() {
        val texts = listOf("a", "b", "c")
        val first = AlarmPlan.nextNag(7, 0, texts, dt(2026, 11, 14, 11, 2))
        assertEquals(nagId(7, 1), first.id)
        assertEquals("a", first.body)
        assertEquals(nagId(7, 3), AlarmPlan.nextNag(7, 2, texts, now).id)
        assertEquals(nagId(7, 1), AlarmPlan.nextNag(7, 3, texts, now).id) // volta ao primeiro texto, sem fim
        assertTrue(first.nags == texts)
        assertEquals(2L, NAG_EVERY_MIN)
    }

    @Test fun semRespostaDepoisDaHoraRetomaNoProximoMultiploDe2Minutos() {
        // tocou às 9:00 e ninguém respondeu; agora são 10:00 e 30 s: o próximo aviso é às 10:02
        val t = task(dt(2026, 11, 15, 9), repeat = Repeat.Daily)
        val plan = AlarmPlan.forTask(t, nag = true, nagFrom = dt(2026, 11, 14, 9), now = now.plusSeconds(30))
        val nag = plan.single { it.id != 7 }
        assertEquals(dt(2026, 11, 14, 10, 2), nag.at)
        assertTrue(plan.any { it.id == 7 && it.repeat == Repeat.Daily })
        assertEquals(dt(2026, 11, 14, 10, 2), AlarmPlan.nextNagAt(dt(2026, 11, 14, 9), now.plusSeconds(30)))
    }

    @Test fun diarioAgendaAProximaOcorrenciaERepete() {
        val plan = AlarmPlan.forTask(task(dt(2026, 11, 14, 8), repeat = Repeat.Daily), false, null, now)
        assertEquals(1, plan.size)
        assertEquals(dt(2026, 11, 15, 8), plan[0].at)
        assertEquals(Repeat.Daily, plan[0].repeat)
    }

    @Test fun semanalAgendaOProximoDiaDaSemana() {
        val plan = AlarmPlan.forTask(task(dt(2026, 11, 9, 19), repeat = Repeat.Weekly(1)), false, null, now) // segunda 19h
        assertEquals(dt(2026, 11, 16, 19), plan[0].at)
    }

    @Test fun feitaOuSemHoraOuPassadaNaoAgendaNada() {
        assertTrue(AlarmPlan.forTask(task(null), true, null, now).isEmpty())
        assertTrue(AlarmPlan.forTask(task(dt(2026, 11, 14, 9)), false, null, now).isEmpty())
        val done = task(dt(2026, 11, 14, 11)).also { it.done = true }
        assertTrue(AlarmPlan.forTask(done, true, null, now).isEmpty())
    }

    @Test fun adiarUsaOIdDeAdiarENaoMexeNaRecorrencia() {
        val plan = AlarmPlan.once(task(dt(2026, 11, 15, 8), Repeat.Daily), dt(2026, 11, 14, 10, 10), nag = false, now = now)
        assertEquals(listOf(SNOOZE_OFFSET + 7), plan.map { it.id })
        assertNull(plan[0].repeat)
        assertEquals(7, taskIdOf(plan[0].id))
    }

    @Test fun soAsDosesGanhamOAlarmeDeDespertador() {
        val dose = task(dt(2026, 11, 14, 14), daily = DailyRef("tdah", "2026-11-14:2"))
        assertEquals(dt(2026, 11, 14, 14), AlarmPlan.criticalAt(dose, now))
        assertNull(AlarmPlan.criticalAt(task(dt(2026, 11, 14, 14)), now))
        assertNull(AlarmPlan.criticalAt(dose.copy(due = dt(2026, 11, 14, 9)), now))
    }

    @Test fun idsDeCancelamentoCobremTudo() {
        assertEquals(99, AlarmPlan.nagIds(7).size)
        assertTrue(nagId(7, NAG_MAX_CANCEL) in AlarmPlan.nagIds(7))
        assertEquals(listOf(7, SNOOZE_OFFSET + 7), AlarmPlan.mainIds(7))
        assertTrue(AlarmPlan.nagIds(7).all { isNag(it) && taskIdOf(it) == 7 })
        assertFalse(isNag(7))
    }
}
