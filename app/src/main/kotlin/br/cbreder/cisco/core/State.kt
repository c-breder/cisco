package br.cbreder.cisco.core

// Memória do estagiário: tarefas e conversa, guardadas só no aparelho. Port de src/store.ts.
// Todos os horários são locais (LocalDateTime); a conversão para epoch fica nas bordas (alarmes, backup).

import java.time.LocalDateTime

// Lembrete de uma coisa diária ("me lembre em 10 minutos" do remédio)
data class DailyRef(val key: String, val slot: String)

data class Task(
    var id: Int,
    var text: String,
    var due: LocalDateTime?, // próxima vez em que deve lembrar
    var repeat: Repeat?,
    var done: Boolean,
    var createdAt: LocalDateTime,
    var firedAt: LocalDateTime? = null, // quando o último lembrete saiu
    var doneAt: LocalDateTime? = null,
    var alerts: TaskAlerts? = null, // textos dos avisos, escritos ao anotar ("Já passou na farmácia?")
    var daily: DailyRef? = null,
    var awaiting: LocalDateTime? = null, // o lembrete dessa hora tocou e você ainda não disse que fez (o Cisco insiste)
    var dailyLink: String? = null, // tarefa de todo dia que é uma dose de uma coisa diária ("tdah"): "tomei" conta a dose
)

enum class DailyAnswer { TAKEN, NOT, SKIPPED }

// Resposta a uma coisa diária: "tomei", "ainda não tomei" ou "não vou tomar essa dose hoje"
data class DailyEntry(
    val key: String,
    val slot: String, // "2026-11-15:2" (dia:número da dose, não o nome do período)
    val answer: DailyAnswer,
    val at: LocalDateTime,
)

enum class Sender { ME, BOT }

data class ChatAction(val label: String, val say: String) // tocar no botão = escrever "say"

data class Made(val task: Int? = null, val note: Int? = null) // o que a mensagem sua criou ("apagar última mensagem" desfaz)

class ChatMessage(
    val from: Sender,
    val text: String,
    val ts: LocalDateTime,
    val actions: List<ChatAction>? = null, // botões embaixo do balão
    var detail: String? = null, // linha pequena embaixo do balão: o que ele entendeu ("17:00 · passar na farmácia")
    var made: Made? = null,
) {
    fun copy() = ChatMessage(from, text, ts, actions, detail, made)
}

data class Note(val id: Int, val text: String, val createdAt: LocalDateTime)

// Foto do estado antes de uma mensagem sua, para "erro" desfazer o que o Cisco fez com ela
class UndoPoint(
    val index: Int, // posição da sua mensagem na conversa
    val said: String,
    val tasks: List<Task>,
    val notes: List<Note>,
    val dailyLog: List<DailyEntry>,
    val lastTaskId: Int?,
    val lastFiredId: Int?,
    val learned: List<Learned>,
    val correctionFor: String?,
)

// Um erro de interpretação: o que você disse e o que o Cisco fez
data class Mistake(
    val at: LocalDateTime,
    val said: String,
    val did: List<String>, // respostas do Cisco (com o recibo)
    val recent: List<String>, // as ~10 mensagens antes do erro, pra quem revisar entender o contexto
)

class Diagnosed(val text: String, val at: LocalDateTime)

class State {
    var version = 1
    var tasks: MutableList<Task> = mutableListOf()
    var messages: MutableList<ChatMessage> = mutableListOf()
    var nextId = 1
    var pending: Pending? = null
    var lastFiredId: Int? = null
    var lastTaskId: Int? = null // última tarefa de que falamos ("muda pra 14h" sem dizer qual)
    var history: MutableList<HabitEvent> = mutableListOf() // o que aconteceu com as tarefas (aprendizado por contagem)
    var onboarded = false // já se apresentou na primeira vez
    var userName: String? = null // como você quer que eu te chame ("" = sem nome; null = ainda não sei)
    var nameAsked = false
    var setup: SetupStep? = null // configuração guiada: em que etapa está (null = nunca começou)
    var notes: MutableList<Note> = mutableListOf() // "guarde na memória": sem lembrete, só quando perguntar
    var lastUndatedDay: String? = null // AAAA-MM-DD em que as tarefas sem hora já foram lembradas
    var lastSeenAt: LocalDateTime? = null // última vez que você abriu o app ou escreveu (cumprimento depois de 2 horas)
    var dailyLog: MutableList<DailyEntry> = mutableListOf() // respostas sobre as coisas diárias (máx. 300)
    var undo: UndoPoint? = null // como tudo estava antes da última mensagem sua ("erro" volta para cá)
    var mistakes: MutableList<Mistake> = mutableListOf() // o que entendi errado: você escreveu "erro" (máx. 100)
    var learned: MutableList<Learned> = mutableListOf() // correções que você ensinou depois de "erro"
    var correctionFor: String? = null // depois de "erro": a frase que entendi errado (a próxima mensagem ensina o certo)
    var dailyConfigs: MutableList<DailyConfig> = mutableListOf() // rotinas de todo dia que você configurou
    var dailyAsked = false // já perguntei se você tem rotinas de todo dia (volta a false ao resetar)
    var cleanup20261117 = false // já rodou a arrumação única da bagunça de 17/11
    var lastDiagnosis: Diagnosed? = null // texto do último "diagnóstico", mandado pro jarvis na hora

    // Cópia independente (o que a memória em RAM e o "erro" precisam; o original usava structuredClone)
    fun deepCopy(): State = State().also { c ->
        c.version = version
        c.tasks = tasks.map { it.copy() }.toMutableList()
        c.messages = messages.map { it.copy() }.toMutableList()
        c.nextId = nextId
        c.pending = pending
        c.lastFiredId = lastFiredId
        c.lastTaskId = lastTaskId
        c.history = history.toMutableList()
        c.onboarded = onboarded
        c.userName = userName
        c.nameAsked = nameAsked
        c.setup = setup
        c.notes = notes.toMutableList()
        c.lastUndatedDay = lastUndatedDay
        c.lastSeenAt = lastSeenAt
        c.dailyLog = dailyLog.toMutableList()
        c.undo = undo
        c.mistakes = mistakes.toMutableList()
        c.learned = learned.toMutableList()
        c.correctionFor = correctionFor
        c.dailyConfigs = dailyConfigs.toMutableList()
        c.dailyAsked = dailyAsked
        c.cleanup20261117 = cleanup20261117
        c.lastDiagnosis = lastDiagnosis
    }
}

// cleanup20261117: true porque uma instalação nova nunca teve a bagunça de 17/11 pra arrumar
fun emptyState(): State = State().also { it.cleanup20261117 = true }

const val MAX_MESSAGES = 500 // conversa antiga é descartada; as tarefas ficam

interface Storage {
    fun load(): State?
    fun save(state: State)
}

class MemoryStorage(var state: State? = null) : Storage {
    override fun load(): State? = state?.deepCopy()
    override fun save(state: State) {
        if (state.messages.size > MAX_MESSAGES) state.messages = state.messages.takeLast(MAX_MESSAGES).toMutableList()
        this.state = state.deepCopy()
    }
}
