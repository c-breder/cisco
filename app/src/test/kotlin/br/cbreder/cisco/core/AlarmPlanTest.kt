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

    @Test fun insistenciaComecaDepoisDaHoraComOsTextosDaTarefa() {
        val plan = AlarmPlan.forTask(task(dt(2026, 11, 14, 11)), nag = true, nagFrom = null, now = now)
        assertEquals(NAG_COUNT + 1, plan.size)
        val first = plan.first { it.id == nagId(7, 1) }
        assertEquals(dt(2026, 11, 14, 11, 2), first.at) // 2 min depois da hora
        assertEquals("Já passou na farmácia?", first.body)
        val last = plan.first { it.id == nagId(7, NAG_COUNT) }
        assertEquals(dt(2026, 11, 14, 11).plusMinutes(NAG_OFFSETS_MIN.last().toLong()), last.at)
        assertTrue(plan.any { it.id == 7 })
    }

    @Test fun insistenciaContaDoLembreteSemRespostaEPulaOQueJaPassou() {
        // tocou às 9:00 e ninguém respondeu: só sobram os avisos que ainda não passaram (a partir das 10:00)
        val t = task(dt(2026, 11, 15, 9), repeat = Repeat.Daily)
        val plan = AlarmPlan.forTask(t, nag = true, nagFrom = dt(2026, 11, 14, 9), now = now)
        val nags = plan.filter { it.id != 7 }
        assertTrue(nags.all { it.at.isAfter(now) })
        assertTrue(nags.size < NAG_COUNT)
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
        assertTrue(nagId(7, NAG_COUNT) in AlarmPlan.nagIds(7))
        assertEquals(listOf(7, SNOOZE_OFFSET + 7), AlarmPlan.mainIds(7))
        assertTrue(AlarmPlan.nagIds(7).all { isNag(it) && taskIdOf(it) == 7 })
        assertFalse(isNag(7))
    }
}
