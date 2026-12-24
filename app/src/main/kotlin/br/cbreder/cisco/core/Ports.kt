package br.cbreder.cisco.core

// O que o Brain pede ao celular: alarmes, configurações do sistema e a ligação com o jarvis.
// Em produção são implementados com APIs do Android; nos testes, por falsos. Port de reminders.ts, system.ts e remote.ts.

import java.net.URI
import java.time.LocalDateTime

const val SNOOZE_OFFSET = 100_000 // id das notificações de "adiar", para não apagar a recorrência
const val NAG_BASE = 1_000_000 // ids dos avisos repetidos: NAG_BASE + tarefa * 100 + k
const val TEST_ID = 99_999
const val FIRST_DOSE_ID = 90_000 // alarme diário da 1ª dose de cada coisa diária (DAILY): FIRST_DOSE_ID + posição na lista

// De qualquer id de notificação para o número da tarefa
fun taskIdOf(notificationId: Int): Int = when {
    notificationId >= NAG_BASE -> (notificationId - NAG_BASE) / 100
    notificationId >= SNOOZE_OFFSET -> notificationId - SNOOZE_OFFSET
    else -> notificationId
}

fun isNag(notificationId: Int) = notificationId >= NAG_BASE

class ScheduledAlarm(val id: Int, val at: LocalDateTime?)

class Diagnosis(
    val native: Boolean,
    val notifications: String, // "granted", "denied"...
    val exactAlarm: String,
    val channel: String, // importância do canal, ou "não existe"
    val pending: List<ScheduledAlarm>, // o que está agendado no Android
)

interface Reminders {
    // nag: depois da hora, repete o aviso até você responder (de NAG_EVERY_MIN em NAG_EVERY_MIN minutos, sem fim).
    // nagFrom: a hora de onde contar a insistência (lembrete de hoje ainda sem resposta); sem ela, conta da próxima vez.
    suspend fun schedule(task: Task, nag: Boolean = false, nagFrom: LocalDateTime? = null)
    suspend fun scheduleOnce(task: Task, at: LocalDateTime, nag: Boolean = false)
    suspend fun cancelNags(taskId: Int)
    suspend fun cancel(taskId: Int)
    suspend fun openExactAlarmSettings()
    suspend fun diagnose(): Diagnosis // estado do sistema, para o comando "diagnóstico"
    suspend fun test(seconds: Int) // aviso de teste daqui a alguns segundos
}

class SystemInfo(
    val native: Boolean,
    val xiaomi: Boolean, // Xiaomi, Redmi e Poco têm telas próprias (início automático, flutuantes)
    val batteryOk: Boolean,
    val notificationsOk: Boolean,
)

interface SystemSettings {
    suspend fun info(): SystemInfo
    suspend fun requestBattery()
    suspend fun openAutostart()
    suspend fun openNotifications()
}

// Sem celular (testes, computador): nada para liberar
object NoSystem : SystemSettings {
    override suspend fun info() = SystemInfo(native = false, xiaomi = false, batteryOk = true, notificationsOk = true)
    override suspend fun requestBattery() {}
    override suspend fun openAutostart() {}
    override suspend fun openNotifications() {}
}

class RemoteInfo(
    val url: String? = null, // null = não conectado
    val lastPush: LocalDateTime? = null, // última cópia que chegou ao jarvis
    val lastError: String? = null,
)

interface Remote {
    fun info(): RemoteInfo
    suspend fun connect(url: String): String? // null = deu certo; senão, o problema
    fun disconnect()
    fun push(state: State) // agenda a cópia (espera uns segundos para juntar várias mudanças)
    suspend fun flush() // manda agora o que estiver esperando
}

object NoRemote : Remote {
    override fun info() = RemoteInfo()
    override suspend fun connect(url: String): String? = "sem ligação neste aparelho"
    override fun disconnect() {}
    override fun push(state: State) {}
    override suspend fun flush() {}
}

// "jarvis.tail1234.ts.net:8443" -> "https://jarvis.tail1234.ts.net:8443". Só HTTPS (http só no próprio computador).
fun normalizeUrl(input: String): String? {
    var text = input.trim().replace(rx("[.!?,;]+$"), "").replace(rx("/+$"), "")
    if (text.isEmpty()) return null
    if (!(text has "(?i)^[a-z]+://")) text = "https://$text"
    return try {
        val url = URI(text)
        val host = url.host ?: return null
        val local = host == "localhost" || host == "127.0.0.1"
        if (url.scheme != "https" && !(local && url.scheme == "http")) return null
        if ((url.rawPath ?: "").let { it.isNotEmpty() && it != "/" } || url.rawQuery != null || url.rawUserInfo != null) return null
        val port = if (url.port >= 0) ":${url.port}" else ""
        "${url.scheme}://$host$port"
    } catch (e: Exception) {
        null
    }
}
