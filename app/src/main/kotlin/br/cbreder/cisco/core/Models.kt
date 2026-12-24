package br.cbreder.cisco.core

import java.time.LocalDateTime

// Partes da memória do Cisco que o interpretador precisa conhecer. (Port parcial de src/store.ts; o resto entra com o Brain.)

// Etapas da configuração guiada (permissões para os avisos chegarem)
enum class SetupStep { NOTIFICATIONS, BATTERY, AUTOSTART, FLOATING, RECENTS, DONE }

enum class DailyStep { ASK, NAME, COUNT, FIRST, INTERVAL, MORE }

enum class WhichAction { DELETE, DONE }

// Pergunta em aberto (null = nenhuma)
sealed interface Pending {
    // o estagiário quer saber quando lembrar de uma tarefa; soft: acabou de anotar sem hora e,
    // se a próxima mensagem não for a hora, não comenta nada
    data class AskWhen(val taskId: Int, val soft: Boolean = false) : Pending
    // "como você quer que eu te chame?"
    data object AskName : Pending
    // sugestão a partir dos hábitos, esperando "sim" ou "não"
    data class Suggest(val taskId: Int, val due: LocalDateTime? = null, val repeat: Repeat? = null) : Pending
    // "já tomou o remédio da tarde?", esperando tomei / não tomei / me lembre
    data class Daily(val key: String, val slot: String) : Pending
    // acabou de guardar algo sem hora: se a próxima mensagem for só a hora, vira lembrete
    data class NoteWhen(val noteId: Int) : Pending
    // "Esse é o remédio de TDAH da manhã?" depois de anotar um remédio de todo dia
    data class LinkDaily(val taskId: Int, val key: String) : Pending
    // configurando as rotinas de todo dia (primeira abertura, "rotina diária" ou depois de resetar): pergunta a pergunta
    data class DailySetup(val step: DailyStep, val task: String? = null, val doses: Int = 1, val hour: Int = 0, val minute: Int = 0) : Pending
    // "De qual você tá falando?": a próxima mensagem (número ou nome) diz qual
    data class Which(val action: WhichAction) : Pending
    // depois de "erro": "era isso que você quis dizer, ou é outro assunto?" — só aprende se confirmar
    data class ConfirmLearn(val wrong: String, val right: String) : Pending
}
