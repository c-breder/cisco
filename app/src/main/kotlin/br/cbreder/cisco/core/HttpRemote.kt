package br.cbreder.cisco.core

// Ligação com o jarvis (pelo Tailscale): pareamento e cópia da memória, só do celular para o jarvis.
// O jarvis nunca escreve na memória do celular. A chave fica guardada à parte, fora da memória copiada.
// Servidor: cisco-servidor. Port de createRemote() em src/remote.ts.

import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Onde guardar o endereço e a chave (SharedPreferences no celular; um mapa nos testes)
interface KeyValue {
    fun get(key: String): String?
    fun set(key: String, value: String)
    fun remove(key: String)
}

class MapKeyValue : KeyValue {
    private val map = HashMap<String, String>()
    override fun get(key: String) = map[key]
    override fun set(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
}

private const val KEY = "cisco.jarvis"

class HttpRemote(
    private val store: KeyValue,
    private val scope: CoroutineScope,
    private val json: StateJson = StateJson(),
    private val delayMs: Long = 5_000, // espera uns segundos para juntar várias mudanças numa cópia só
    private val timeoutMs: Int = 10_000,
    private val pairTimeoutMs: Int = 30_000, // no primeiro acesso o tailscale serve ainda busca o certificado HTTPS
    private val zone: ZoneId = ZoneId.systemDefault(),
) : Remote {
    private class Saved(val url: String, val token: String, val lastPush: Long? = null, val lastError: String? = null)

    private var waiting: String? = null
    private var timer: Job? = null

    private fun load(): Saved? = try {
        store.get(KEY)?.let {
            val o = JSONObject(it)
            Saved(o.getString("url"), o.getString("token"), if (o.has("lastPush")) o.getLong("lastPush") else null, if (o.has("lastError")) o.getString("lastError") else null)
        }
    } catch (e: Exception) {
        null
    }

    private fun save(s: Saved) {
        val o = JSONObject().put("url", s.url).put("token", s.token)
        s.lastPush?.let { o.put("lastPush", it) }
        s.lastError?.let { o.put("lastError", it) }
        store.set(KEY, o.toString())
    }

    // O que deu errado, em português, com o detalhe técnico no fim (ajuda a achar a causa)
    private fun networkProblem(e: Exception, seconds: Int): String =
        if (e is SocketTimeoutException) "o jarvis não respondeu em $seconds segundos"
        else "não achei o jarvis nesse endereço (o Tailscale do celular está ligado?) [${e::class.java.simpleName}: ${e.message}]"

    private class Reply(val status: Int, val body: String)

    // Chamada com tempo limite: o jarvis pode estar desligado
    private suspend fun call(url: String, method: String, headers: Map<String, String>, body: String, timeout: Int): Reply = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeout
            c.readTimeout = timeout
            c.requestMethod = method
            c.doOutput = true
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toByteArray()) }
            val status = c.responseCode
            val stream = if (status in 200..299) c.inputStream else c.errorStream
            Reply(status, stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            c.disconnect()
        }
    }

    private suspend fun send(stateJson: String) {
        val saved = load() ?: return
        try {
            val body = """{"sentAt":${JSONObject.quote(Instant.now().toString())},"state":$stateJson}"""
            val res = call("${saved.url}/v1/memory", "PUT", mapOf("Authorization" to "Bearer ${saved.token}", "Content-Type" to "application/json"), body, timeoutMs)
            if (res.status in 200..299) save(Saved(saved.url, saved.token, System.currentTimeMillis(), null))
            else save(Saved(saved.url, saved.token, saved.lastPush, if (res.status == 401) "o jarvis não reconheceu a chave; conecte de novo" else "o jarvis respondeu erro ${res.status}"))
        } catch (e: Exception) {
            save(Saved(saved.url, saved.token, saved.lastPush, networkProblem(e, timeoutMs / 1000)))
        }
    }

    override fun info(): RemoteInfo {
        val s = load() ?: return RemoteInfo()
        return RemoteInfo(s.url, s.lastPush?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }, s.lastError)
    }

    override suspend fun connect(url: String): String? = try {
        val res = call("$url/v1/pair", "POST", mapOf("Content-Type" to "application/json"), """{"device":"celular"}""", pairTimeoutMs)
        when {
            res.status == 403 -> "o jarvis não está esperando pareamento. Rode \"sudo cisco-parear\" no jarvis e tente de novo em até 5 minutos"
            res.status !in 200..299 -> "o jarvis respondeu erro ${res.status}"
            else -> {
                val token = JSONObject(res.body).optString("token", "")
                if (token.isEmpty()) "o jarvis não mandou a chave" else { save(Saved(url, token)); null }
            }
        }
    } catch (e: Exception) {
        networkProblem(e, pairTimeoutMs / 1000)
    }

    override fun disconnect() {
        waiting = null
        timer?.cancel()
        timer = null
        store.remove(KEY)
    }

    override fun push(state: State) {
        if (load() == null) return
        waiting = json.toJson(state) // foto de agora: a memória pode mudar nos próximos segundos
        timer?.cancel()
        timer = scope.launch {
            delay(delayMs)
            flush()
        }
    }

    override suspend fun flush() {
        val job = timer
        timer = null
        if (job != null && job !== kotlinx.coroutines.currentCoroutineContext()[Job]) job.cancel()
        val state = waiting
        waiting = null
        if (state != null) send(state)
    }
}
