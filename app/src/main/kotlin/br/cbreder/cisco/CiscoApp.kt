package br.cbreder.cisco

import android.app.Application
import android.content.Context
import br.cbreder.cisco.android.AndroidReminders
import br.cbreder.cisco.android.AndroidSystem
import br.cbreder.cisco.core.Brain
import br.cbreder.cisco.core.FileStorage
import br.cbreder.cisco.core.HttpRemote
import br.cbreder.cisco.core.KeyValue
import br.cbreder.cisco.core.State
import br.cbreder.cisco.core.StateJson
import br.cbreder.cisco.core.Storage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

// Uma só memória e um só Brain para o app inteiro: a tela, os alarmes e o reinício do celular usam os mesmos.
class CiscoApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val stateFile by lazy { File(filesDir, "estado.json") }

    // Chave do jarvis guardada à parte da memória (fora da cópia que vai pro jarvis)
    private val keyValue by lazy {
        val prefs = getSharedPreferences("cisco_jarvis", Context.MODE_PRIVATE)
        object : KeyValue {
            override fun get(key: String) = prefs.getString(key, null)
            override fun set(key: String, value: String) = prefs.edit().putString(key, value).apply()
            override fun remove(key: String) = prefs.edit().remove(key).apply()
        }
    }

    val remote by lazy { HttpRemote(keyValue, scope) }

    // Depois de cada gravação, a cópia da memória vai pro jarvis (se estiver conectado; espera uns segundos para juntar mudanças)
    val storage: Storage by lazy {
        importLegacy()
        val file = FileStorage(stateFile)
        object : Storage {
            override fun load() = file.load()
            override fun save(state: State) {
                file.save(state)
                remote.push(state)
            }
        }
    }

    val reminders by lazy { AndroidReminders(this) }
    val system by lazy { AndroidSystem(this) }
    val brain by lazy { Brain(storage, reminders, system = system, remote = remote) }

    // Memória do app antigo (web): copie o JSON para files/importar.json (o localStorage "estagiario.v1" ou a memoria.json
    // do jarvis). Só vale se ainda não existe memória neste app; o arquivo é renomeado para não importar duas vezes.
    private fun importLegacy() {
        val incoming = File(filesDir, "importar.json")
        if (!incoming.exists()) return
        try {
            if (!stateFile.exists()) {
                val state = StateJson().fromJson(incoming.readText())
                FileStorage(stateFile).save(state)
            }
            incoming.renameTo(File(filesDir, "importar.json.feito"))
        } catch (e: Exception) {
            incoming.renameTo(File(filesDir, "importar.json.erro"))
        }
    }

    companion object {
        fun from(ctx: Context) = ctx.applicationContext as CiscoApp
    }
}
