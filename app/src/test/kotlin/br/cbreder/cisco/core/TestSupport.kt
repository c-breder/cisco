package br.cbreder.cisco.core

import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Before

// Jarvis falso: só guarda as cópias mandadas, pra conferir se o diagnóstico foi junto
class FakeRemote : Remote {
    val pushed = mutableListOf<State>()
    override fun info() = RemoteInfo(url = "https://jarvis.exemplo:8443")
    override suspend fun connect(url: String): String? = null
    override fun disconnect() {}
    override fun push(state: State) { pushed.add(state) }
    override suspend fun flush() {}
}

// Lembretes falsos: só registram o que seria agendado
open class FakeReminders : Reminders {
    val scheduled = LinkedHashMap<Int, LocalDateTime?>()
    val once = mutableListOf<Pair<Int, LocalDateTime>>()
    val nagged = mutableSetOf<Int>()
    val firstDose = LinkedHashMap<Int, LocalDateTime?>() // alarme diário da 1ª dose (não é tarefa): id -> próxima hora
    var pendingIds: List<Int>? = null // null = tudo que foi agendado
    var tested = 0

    override suspend fun schedule(task: Task, nag: Boolean, nagFrom: LocalDateTime?) {
        if (task.id in FIRST_DOSE_ID until SNOOZE_OFFSET) { firstDose[task.id] = task.due; return }
        scheduled[task.id] = if (task.done) null else task.due
        if (nag && !task.done && task.due != null) nagged.add(task.id) else nagged.remove(task.id)
    }
    override suspend fun scheduleOnce(task: Task, at: LocalDateTime, nag: Boolean) { once.add(task.id to at) }
    override suspend fun cancel(taskId: Int) {
        if (taskId in FIRST_DOSE_ID until SNOOZE_OFFSET) { firstDose.remove(taskId); return }
        scheduled[taskId] = null
        nagged.remove(taskId) // como o de verdade: cancela também a insistência
    }
    override suspend fun cancelNags(taskId: Int) { nagged.remove(taskId) }
    override suspend fun openExactAlarmSettings() {}
    override suspend fun diagnose(): Diagnosis {
        val ids = pendingIds ?: (scheduled.filterValues { it != null }.keys + firstDose.filterValues { it != null }.keys).toList()
        return Diagnosis(true, "granted", "granted", "importância 5", ids.map { ScheduledAlarm(it, null) })
    }
    override suspend fun test(seconds: Int) { tested = seconds }
}

// Celular de mentira: o que está liberado muda conforme o teste
class FakePhone(
    var native: Boolean = true,
    var xiaomi: Boolean = true,
    var batteryOk: Boolean = false,
    var notificationsOk: Boolean = true,
) : SystemSettings {
    val opened = mutableListOf<String>()
    override suspend fun info() = SystemInfo(native, xiaomi, batteryOk, notificationsOk)
    override suspend fun requestBattery() { opened.add("battery") }
    override suspend fun openAutostart() { opened.add("autostart") }
    override suspend fun openNotifications() { opened.add("notifications") }
}

fun dt(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0): LocalDateTime = LocalDateTime.of(y, mo, d, h, mi)

// Rotina que os testes do remédio usam: 3 vezes por dia, 1º aviso às 8h, de 5 em 5 horas (o que o app trazia fixo antes)
val TDAH = DailyConfig("tomar remédio de TDAH", 3, 8, 0, 5, "tdah")

abstract class BrainTestBase {
    var clock: LocalDateTime = dt(2026, 11, 14, 10, 0) // sábado, 14/11/2026, 10:00
    lateinit var rem: FakeReminders
    lateinit var store: MemoryStorage
    lateinit var brain: Brain

    @Before
    fun setUp() = runBlocking<Unit> {
        clock = dt(2026, 11, 14, 10, 0)
        rem = FakeReminders()
        store = MemoryStorage()
        brain = newBrain(store) // random 0: sempre a primeira frase
        brain.state.userName = "" // sem nome: os testes do nome ficam em "seu nome"
        brain.state.dailyConfigs = mutableListOf(TDAH) // as rotinas já configuradas: os testes do remédio partem daqui
        brain.state.dailyAsked = true
        brain.start()
    }

    fun newBrain(storage: Storage = MemoryStorage(), system: SystemSettings = NoSystem, remote: Remote = NoRemote, random: () -> Double = { 0.0 }) =
        Brain(storage, rem, { clock }, random, system, remote)

    // Respostas do Cisco a uma mensagem, com o recibo embaixo do balão entre colchetes
    suspend fun say(text: String): String {
        val before = brain.messages.size
        brain.handle(text)
        val fresh = if (brain.messages.size > before) brain.messages.drop(before) else brain.messages // "limpar conversa" zera
        return fresh.filter { it.from == Sender.BOT }.joinToString("\n") { m -> m.detail?.let { "${m.text}\n[$it]" } ?: m.text }
    }

    fun run(block: suspend () -> Unit) = runBlocking { block() }
}
