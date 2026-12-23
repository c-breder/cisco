package br.cbreder.cisco.core

import java.io.File

// Guarda a memória num arquivo JSON (o mesmo formato do app web). Grava num temporário e troca de nome,
// para uma queda de energia no meio nunca deixar o arquivo pela metade.
class FileStorage(private val file: File, private val json: StateJson = StateJson()) : Storage {
    override fun load(): State? {
        if (!file.exists()) return null
        return try {
            json.fromJson(file.readText())
        } catch (e: Exception) {
            null
        }
    }

    override fun save(state: State) {
        if (state.messages.size > MAX_MESSAGES) state.messages = state.messages.takeLast(MAX_MESSAGES).toMutableList()
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.toJson(state))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
