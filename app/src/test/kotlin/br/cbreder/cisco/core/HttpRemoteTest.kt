package br.cbreder.cisco.core

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Jarvis de mentira: um servidor HTTP de verdade na própria máquina
class HttpRemoteTest {
    private lateinit var server: HttpServer
    private lateinit var base: String
    private var pairStatus = 200
    private var memoryStatus = 200
    private var memoryDelayMs = 0L
    private val received = mutableListOf<Pair<String?, String>>() // (Authorization, corpo)

    @Before fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/pair") { ex ->
            ex.requestBody.readBytes()
            val body = if (pairStatus == 200) """{"token":"segredo123"}""" else "{}"
            ex.sendResponseHeaders(pairStatus, body.length.toLong()); ex.responseBody.use { it.write(body.toByteArray()) }
        }
        server.createContext("/v1/memory") { ex ->
            val text = ex.requestBody.readBytes().decodeToString()
            received.add(ex.requestHeaders.getFirst("Authorization") to text)
            if (memoryDelayMs > 0) Thread.sleep(memoryDelayMs)
            ex.sendResponseHeaders(memoryStatus, -1); ex.close()
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun down() = server.stop(0)

    private fun remote(scope: kotlinx.coroutines.CoroutineScope, store: KeyValue = MapKeyValue(), delay: Long = 30, timeout: Int = 2000) =
        HttpRemote(store, scope, StateJson(ZoneId.of("UTC")), delay, timeout, 2000)

    @Test fun parearGuardaAChaveEMandaACopia() = runBlocking {
        val r = remote(this)
        assertNull(r.info().url)
        assertNull(r.connect(base))
        assertEquals(base, r.info().url)
        val state = emptyState().also { it.userName = "Carol"; it.tasks.add(Task(1, "Passar na farmácia", null, null, false, dt(2026, 11, 14, 10))) }
        r.push(state)
        r.flush()
        assertEquals(1, received.size)
        assertEquals("Bearer segredo123", received[0].first)
        val body = JSONObject(received[0].second)
        assertNotNull(body.getString("sentAt"))
        assertEquals("Passar na farmácia", body.getJSONObject("state").getJSONArray("tasks").getJSONObject(0).getString("text"))
        assertNotNull(r.info().lastPush)
        assertNull(r.info().lastError)
    }

    @Test fun variasMudancasSeguidasViramUmaCopiaSo() = runBlocking {
        val r = remote(this, delay = 80)
        r.connect(base)
        val state = emptyState()
        repeat(3) { r.push(state) }
        kotlinx.coroutines.delay(400)
        assertEquals(1, received.size)
    }

    @Test fun jarvisNaoEstaEsperandoPareamento() = runBlocking {
        pairStatus = 403
        val problem = remote(this).connect(base)
        assertTrue(problem!!.contains("sudo cisco-parear"))
    }

    @Test fun chaveRecusadaPedeParaConectarDeNovo() = runBlocking {
        val r = remote(this)
        r.connect(base)
        memoryStatus = 401
        r.push(emptyState()); r.flush()
        assertEquals("o jarvis não reconheceu a chave; conecte de novo", r.info().lastError)
    }

    @Test fun erroDoServidorFicaAnotado() = runBlocking {
        val r = remote(this)
        r.connect(base)
        memoryStatus = 500
        r.push(emptyState()); r.flush()
        assertEquals("o jarvis respondeu erro 500", r.info().lastError)
    }

    @Test fun jarvisLentoDaTempoLimite() = runBlocking {
        val r = remote(this, timeout = 300)
        r.connect(base)
        memoryDelayMs = 1500
        r.push(emptyState()); r.flush()
        assertTrue(r.info().lastError!!.startsWith("o jarvis não respondeu em"))
    }

    @Test fun jarvisDesligadoDizQueNaoAchou() = runBlocking {
        val r = remote(this)
        val problem = r.connect("http://127.0.0.1:1")
        assertTrue(problem!!.startsWith("não achei o jarvis nesse endereço"))
    }

    @Test fun desconectarApagaAChaveENaoManda() = runBlocking {
        val store = MapKeyValue()
        val r = remote(this, store)
        r.connect(base)
        r.disconnect()
        assertNull(store.get("cisco.jarvis"))
        r.push(emptyState()); r.flush()
        assertEquals(0, received.size)
    }

    @Test fun urlsAceitas() {
        assertEquals("https://jarvis.tail1234.ts.net:8443", normalizeUrl("jarvis.tail1234.ts.net:8443"))
        assertEquals("https://jarvis.tail1234.ts.net:8443", normalizeUrl("https://jarvis.tail1234.ts.net:8443/."))
        assertEquals("http://localhost:8080", normalizeUrl("http://localhost:8080"))
        assertNull(normalizeUrl("http://jarvis.exemplo")) // http só no próprio computador
        assertNull(normalizeUrl("https://jarvis.exemplo/caminho"))
        assertNull(normalizeUrl(""))
    }
}
