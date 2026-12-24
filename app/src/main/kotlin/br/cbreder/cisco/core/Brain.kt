package br.cbreder.cisco.core

// O Cisco: recebe a mensagem, pede ao interpretador a intenção e executa (anota, guarda, agenda, responde).
// Quem entende é Rules.kt; quem fala é Persona.kt; quem avisa é Reminders (Ports.kt). Port de src/brain.ts.

import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TWO_HOURS = 2 * 60 * 60_000L
private const val SIX_HOURS = 6 * 3_600_000L

private fun msBetween(from: LocalDateTime, to: LocalDateTime): Long = ChronoUnit.MILLIS.between(from, to)

// "essa", "isso", "a última", "essa última tarefa", "esse lembrete"
private const val LAST_REF =
    """^(?:a\s+|o\s+)?(?:essa|esse|isso|isto|esta|este|ultima|ultimo)(?:\s+(?:ultima|ultimo))?(?:\s+(?:tarefa|lembrete|item|coisa|anotacao|nota|mensagem))?$"""

// Número no meio das palavras de apontar: "27", "mensagem 27", "item 27", "numero 27", "n 27" (senão null)
private val POINTERS = setOf("a", "o", "de", "da", "do", "n", "no", "numero", "item", "tarefa", "mensagem", "lembrete", "nota", "anotacao", "esse", "essa")

private fun numberRef(r: String): Int? {
    val parts = r.replace("#", " ").split(rx("\\s+")).filter { it.isNotEmpty() }
    val nums = parts.filter { it has "^\\d{1,4}$" }
    if (nums.size != 1) return null
    return if (parts.all { (it has "^\\d{1,4}$") || it in POINTERS }) nums[0].toInt() else null
}

// "Beber água" -> "beber água" (sem mexer em siglas como "INSS")
private fun lower(text: String) = lowerFirst(text)
private fun upper(text: String) = upperFirst(text)

// Respostas em que eu não entendi nada: não servem de correção
private fun notUnderstood(i: Intent) =
    i is Intent.Unknown || i is Intent.QuestionUnknown || i is Intent.NumberAlone || i is Intent.Mistake || i is Intent.Help || i is Intent.Thanks || i is Intent.Greet

private fun isDailyIntent(i: Intent) =
    i is Intent.DailyTaken || i is Intent.DailyNotTaken || i is Intent.DailySkip || i is Intent.DailyRemind || i is Intent.DailyLink || i is Intent.DailyUnlink

private fun pendingTaskId(p: Pending?): Int? = when (p) {
    is Pending.AskWhen -> p.taskId
    is Pending.Suggest -> p.taskId
    is Pending.LinkDaily -> p.taskId
    else -> null
}

// Resultado de procurar uma tarefa pela fala: uma, várias (precisa perguntar) ou nenhuma
private sealed interface Found {
    data class One(val task: Task) : Found
    data class Many(val tasks: List<Task>) : Found
    data object None : Found
}

private data class WhenResult(val ok: Boolean, val learned: Boolean, val due: LocalDateTime)

private data class DailyAsk(val c: DailyCheck, val slot: String, val again: Boolean, val at: LocalDateTime)

enum class NotificationAction { DONE, SNOOZE, OPEN }

class Brain(
    private val storage: Storage,
    private val reminders: Reminders,
    private val clock: () -> LocalDateTime = { LocalDateTime.now() },
    private val random: () -> Double = { Math.random() },
    private val system: SystemSettings = NoSystem,
    private val remote: Remote = NoRemote,
) {
    var state: State = storage.load() ?: emptyState()
    private var current: ChatMessage? = null // a sua mensagem que está sendo respondida agora

    // Uma coisa de cada vez: abrir o app, mensagens, botões e avisos que tocam entram nesta fila.
    // No celular, reagendar conversa com o Android e demora; sem a fila, um "Feito" no meio do
    // reagendamento do start() era desfeito por ele (a insistência voltava com a tarefa já feita).
    private val queue = Mutex()

    private suspend fun <T> inQueue(job: suspend () -> T): T = queue.withLock { job() }

    val messages: List<ChatMessage> get() = state.messages

    private fun now() = clock()

    private fun save() = storage.save(state)

    private fun say(text: String, actions: List<ChatAction>? = null, detail: String? = null): String {
        state.messages.add(ChatMessage(Sender.BOT, text, now(), actions, detail?.takeIf { it.isNotEmpty() }))
        return text
    }

    // Escolhe uma das frases, para a conversa não ficar repetitiva
    private fun pick(options: List<String>): String =
        if (options.isEmpty()) "" else options[Math.floor(random() * options.size).toInt() % options.size]

    // rotinas de todo dia que você configurou (derivadas da memória)
    private fun checks(): List<DailyCheck> = state.dailyConfigs.map { it.toCheck() }
    private fun dailyCheck(key: String): DailyCheck? = checks().find { it.key == key }

    private val name: String? get() = state.userName?.takeIf { it.isNotEmpty() }

    // ", Carol" ou ""
    private val comma: String get() = name?.let { ", $it" } ?: ""

    private fun task(id: Int): Task? = state.tasks.find { it.id == id }

    // " de beber água" (verbo) ou ": reunião com a Ana" (outra coisa); temporizador não tem texto
    private fun about(t: Task): String {
        if (t.text == TIMER) return ""
        val first = words(t.text).firstOrNull() ?: ""
        return if (first has "(ar|er|ir|or)$") " de ${lower(t.text)}" else ": ${lower(t.text)}"
    }

    private fun describe(task: Task): String {
        val due = task.due ?: return "sem hora"
        return task.repeat?.let { formatRepeat(it, due) } ?: formatWhen(due, now())
    }

    private fun label(t: Task) = if (t.text == TIMER) "te chamo" else lower(t.text)

    // Botões que vão junto de um lembrete na conversa
    private fun taskButtons(t: Task) = listOf(ChatAction("Feito", "feito ${t.id}"), ChatAction("Adiar 10 min", "adia ${t.id} 10 min"))

    private fun log(event: HabitEvent) = record(state.history, event)

    // ---------- abrir o app ----------
    suspend fun start(): List<String> = inQueue { startNow() }

    private suspend fun startNow(): List<String> {
        val replies = mutableListOf<String>()
        if (!state.cleanup20261117) {
            replies.add(say("Arrumei a bagunça de ontem: limpei as tarefas e anotações soltas, e esqueci as correções que tinha aprendido erradas. Seus hábitos continuam guardados."))
            replies.addAll(resetTodayMess())
            state.cleanup20261117 = true
        }
        // sobras de rotinas que não existem mais (ex.: o remédio de TDAH que vinha fixo antes de eu perguntar): saem
        val keys = checks().map { it.key }.toSet()
        for (t in state.tasks.filter { it.daily != null && it.daily!!.key !in keys }) {
            reminders.cancel(t.id)
            state.tasks.remove(t)
        }
        for (t in state.tasks.filter { it.dailyLink != null && it.dailyLink !in keys }) t.dailyLink = null
        val now = now()
        // cumprimento: primeira vez no dia ou depois de 2 horas sem abrir (não na apresentação nem quando vou perguntar o nome)
        val fresh = freshVisit(now)
        val introducing = !state.onboarded || (state.userName == null && !state.nameAsked)
        if (!introducing) {
            replies.addAll(dailyQuestions(now, fresh))
            if (fresh) replies.addAll(todayAgenda(now))
        }
        val asked = mutableSetOf<Int>() // tarefas já perguntadas nesta abertura
        for (t in state.tasks.toList()) {
            if (t.done) continue
            val due = t.due ?: continue
            if (due.isAfter(now)) continue
            val repeat = t.repeat
            if (repeat != null) {
                t.awaiting = due // tocou com o app fechado: espera resposta
                t.due = nextOccurrence(repeat, due.hour, due.minute, now)
            } else if (t.firedAt == null) {
                t.firedAt = due
                if (t.daily != null) continue // lembrete do remédio: quem pergunta é o cumprimento (dailyQuestions)
                t.awaiting = due
                asked.add(t.id)
                state.lastFiredId = t.id
                val what = if (t.text == TIMER) "O seu temporizador terminou" else "Passou a hora${about(t)}"
                replies.add(say("$what (era ${formatWhen(due, now)}). Já fez?", taskButtons(t)))
            }
        }
        replies.addAll(insist(now, asked))
        scheduleFirstDose()
        for (t in state.tasks.toList()) scheduleTask(t)
        val firstTime = !state.onboarded
        if (firstTime) {
            replies.addAll(onboarding())
            state.onboarded = true
        }
        if (state.userName == null && !state.nameAsked) {
            // o nome vem antes da configuração, para os botões dela não serem lidos como nome
            state.nameAsked = true
            state.pending = Pending.AskName
            replies.add(say(if (firstTime) ASK_NAME else ASK_NAME_LATER))
        } else if (state.pending !is Pending.AskName) {
            if (state.setup == null) replies.addAll(startSetup()) else replies.addAll(resumeSetup())
        }
        replies.addAll(maybeAskDaily())
        save()
        return replies
    }

    // Lembretes que tocaram e ainda não tiveram resposta: pergunta de novo a cada vez que o app abre
    private fun insist(now: LocalDateTime, alreadyAsked: Set<Int>): List<String> {
        val replies = mutableListOf<String>()
        val recent = state.messages.takeLast(4).flatMap { it.actions ?: emptyList() }.map { it.say }
        for (t in open()) {
            val awaiting = t.awaiting ?: continue
            if (t.daily != null || t.dailyLink != null || t.id in alreadyAsked) continue
            if ("feito ${t.id}" in recent) continue // a pergunta ainda está na tela
            val question = pick(t.alerts?.nags?.filter { it.endsWith("?") } ?: emptyList()).ifEmpty { "Já fez${about(t)}?" }
            state.lastFiredId = t.id
            replies.add(say(question, taskButtons(t), "desde ${formatWhen(awaiting, now)} · ${label(t)}"))
        }
        return replies
    }

    private fun onboarding(): List<String> = ONBOARDING.map { say(it) }

    // Arrumação única (17/11): uma correção aprendida errada bagunçou tarefas e anotações.
    // Mantém os hábitos (history); zera a contagem de doses de hoje e registra a 1ª dose
    // como tomada às 8h (não na hora em que o app for aberto) — daí usa o dailyTaken normal
    // pra já agendar o aviso de verdade da próxima dose, em vez de só anotar sem agendar nada.
    private suspend fun resetTodayMess(): List<String> {
        val today = dayKey(now().toLocalDate())
        state.dailyLog = state.dailyLog.filter { slotDayOf(it.slot) != today }.toMutableList()
        for (t in state.tasks.toList()) reminders.cancel(t.id)
        state.tasks = mutableListOf()
        state.notes = mutableListOf()
        state.learned = mutableListOf()
        state.pending = null
        state.correctionFor = null
        state.undo = null
        state.lastTaskId = null
        state.lastFiredId = null
        return emptyList()
    }

    // Reset pedido por você (comando "resetar cisco"), não a arrumação pontual de cima: limpa tudo
    // (tarefas, anotações, correções, doses já respondidas), mas mantém os hábitos aprendidos (history).
    private suspend fun resetKeepingHabits() {
        for (t in state.tasks.toList()) reminders.cancel(t.id)
        state.tasks = mutableListOf()
        state.notes = mutableListOf()
        state.learned = mutableListOf()
        state.dailyLog = mutableListOf()
        state.pending = null
        state.correctionFor = null
        state.undo = null
        state.lastTaskId = null
        state.lastFiredId = null
        clearRoutines()
    }

    // "resetar dia": só o remédio de hoje. Esquece as respostas de hoje e os avisos de dose (as tarefas
    // comuns ficam); a pergunta do remédio volta como se fosse a primeira abertura do dia.
    private suspend fun resetDay() {
        val today = dayKey(now().toLocalDate())
        state.dailyLog = state.dailyLog.filter { slotDayOf(it.slot) != today }.toMutableList()
        for (t in state.tasks.filter { it.daily != null }) reminders.cancel(t.id)
        state.tasks = state.tasks.filter { it.daily == null }.toMutableList()
        for (t in state.tasks.filter { it.dailyLink != null && it.awaiting != null }) {
            t.awaiting = null
            scheduleTask(t)
        }
        state.pending = null
        state.undo = null
    }

    // "apagar memória": volta ao estado de instalação nova. Só mantém o nome, a apresentação e a configuração
    // do celular (senão ele se apresentaria e pediria as permissões de novo).
    private suspend fun wipeMemory() {
        for (t in state.tasks.toList()) reminders.cancel(t.id)
        val fresh = emptyState()
        fresh.userName = state.userName
        fresh.nameAsked = state.nameAsked
        fresh.onboarded = state.onboarded
        fresh.setup = state.setup
        fresh.lastSeenAt = now()
        state = fresh
        scheduleFirstDose()
    }

    // Aviso da 1ª dose do dia (`firstHour`): um alarme que se repete todo dia nessa hora, direto no Android, sem
    // virar tarefa (não aparece na lista nem ocupa número). Assim ele toca mesmo que você nunca abra o app; antes,
    // o aviso da manhã só existia se a cadeia de doses do dia anterior tivesse chegado ao fim, e um reset ou uma
    // dose pulada quebrava isso. Se você já respondeu a 1ª dose de hoje, o de hoje não toca (vale o de amanhã).
    private suspend fun scheduleFirstDose() {
        val list = checks()
        for (i in list.size until MAX_ROUTINES) reminders.cancel(FIRST_DOSE_ID + i) // rotina apagada: o alarme dela não pode sobrar
        for ((i, c) in list.withIndex()) {
            val hour = c.firstHour ?: continue
            var due = nextOccurrence(Repeat.Daily, hour, c.firstMinute, now())
            if (slotDay(due) == slotDay(now()) && dosesLogged(c.key, slotDay(now())) > 0) {
                due = nextOccurrence(Repeat.Daily, hour, c.firstMinute, due.plusMinutes(1))
            }
            val t = Task(FIRST_DOSE_ID + i, c.task, due, Repeat.Daily, false, now(), dailyLink = c.key)
            t.alerts = alertsFor(t.text, name)
            reminders.schedule(t, true, null)
        }
    }

    // ---------- página "Tarefas": ver, editar e apagar fora da conversa ----------
    suspend fun overview(): Overview = inQueue {
        val now = now()
        val today = now.toLocalDate()
        val tasks = open().filter { it.daily == null }.sortedBy { it.due }.map { t ->
            val due = t.due
            val group = when {
                due == null -> TaskGroup.UNDATED
                t.awaiting != null || (t.repeat == null && !due.isAfter(now)) -> TaskGroup.OVERDUE
                due.toLocalDate() == today -> TaskGroup.TODAY
                due.toLocalDate() == today.plusDays(1) -> TaskGroup.TOMORROW
                else -> TaskGroup.LATER
            }
            val input = when {
                due == null -> ""
                t.repeat == Repeat.Daily -> "todo dia às ${hhmm(due)}"
                t.repeat is Repeat.Weekly -> formatRepeat(t.repeat!!, due)
                else -> formatWhen(due, now)
            }
            TaskRow(t.id, t.text, if (due == null) "sem hora" else describe(t), input, group, t.repeat != null, t.text == TIMER)
        }.sortedBy { it.group } // estável: dentro de cada grupo continua por hora
        val routines = state.dailyConfigs.map { c ->
            val (times, cut) = routineTimes(c)
            val key = c.toCheck().key
            RoutineRow(c, key, times, cut, dosesLogged(key, slotDay(now)))
        }
        Overview(routines, tasks)
    }

    // "Feito" na página: o mesmo que escrever "feito 3" na conversa
    suspend fun finishTask(id: Int) = inQueue { handleNow("feito $id", false) }

    // Apaga e devolve a tarefa para dar para desfazer
    suspend fun removeTask(id: Int): Task? = inQueue {
        val t = task(id) ?: return@inQueue null
        reminders.cancel(t.id)
        state.tasks.remove(t)
        if (state.lastTaskId == t.id) state.lastTaskId = null
        if (state.lastFiredId == t.id) state.lastFiredId = null
        save()
        t
    }

    suspend fun restoreTask(t: Task) = inQueue {
        if (state.tasks.none { it.id == t.id }) state.tasks.add(t)
        scheduleTask(t)
        save()
    }

    // Edita o texto e o quando ("amanhã às 9h", "todo dia às 8h"; vazio = sem hora). Devolve o erro, ou null se deu certo.
    suspend fun editTask(id: Int, text: String, whenText: String): String? = inQueue {
        val t = task(id) ?: return@inQueue "Essa tarefa não existe mais."
        val newText = text.trim().replaceFirstChar { it.uppercase() }
        if (newText.isEmpty()) return@inQueue "Escreva o que é a tarefa."
        val w = whenText.trim()
        var parsed: ParseResult? = null
        if (w.isNotEmpty()) {
            val p = parseWhen(w, now())
            val due = p.due ?: return@inQueue "Não entendi quando. Exemplos: \"amanhã às 9h\", \"daqui a 2 horas\", \"todo dia às 8h\"."
            if (p.repeat == null && !due.isAfter(now())) return@inQueue "Essa hora já passou. Escolha uma hora que ainda vem."
            parsed = p
        }
        if (t.text != newText) {
            t.text = newText
            t.alerts = alertsFor(newText, name)
        }
        t.awaiting = null
        if (parsed != null) {
            applyWhen(t, parsed)
        } else {
            reminders.cancel(t.id)
            t.due = null
            t.repeat = null
            t.firedAt = null
        }
        if (t.due != null) scheduleTask(t)
        save()
        null
    }

    // Cria ou troca uma rotina de todo dia (oldKey = a que está sendo editada). Devolve o erro, ou null se deu certo.
    suspend fun saveRoutine(oldKey: String?, name: String, doses: String, first: String, interval: String): String? = inQueue {
        val task = name.trim().trimEnd('.', '!', '?').replaceFirstChar { it.lowercase() }
        if (!startsWithInfinitive(task)) return@inQueue "Escreva como um verbo, por exemplo: \"tomar remédio de TDAH\" ou \"beber água\"."
        val n = parseCount(doses) ?: return@inQueue "Quantas vezes por dia: um número de 1 a 12."
        val (h, m) = parseClock(first) ?: return@inQueue "Não entendi a hora do primeiro aviso. Escreva assim: 8h, 8:30 ou 9 da noite."
        val hours = if (n > 1) (parseCount(interval) ?: return@inQueue "O intervalo entre os avisos, em horas: um número de 1 a 12.") else null
        val config = DailyConfig(task, n, h, m, hours)
        val key = config.toCheck().key
        val index = oldKey?.let { k -> state.dailyConfigs.indexOfFirst { it.toCheck().key == k } } ?: -1
        if (state.dailyConfigs.withIndex().any { (i, c) -> i != index && c.toCheck().key == key }) return@inQueue "Você já tem essa tarefa de todo dia."
        if (index < 0 && state.dailyConfigs.size >= MAX_ROUTINES) return@inQueue "Já são $MAX_ROUTINES tarefas de todo dia, que é o máximo."
        if (index >= 0) {
            // os avisos de dose já marcados eram do jeito antigo: saem, e as tarefas ligadas passam para a nova chave
            for (t in state.tasks.filter { it.daily?.key == oldKey }) { reminders.cancel(t.id); state.tasks.remove(t) }
            for (t in state.tasks.filter { it.dailyLink == oldKey }) t.dailyLink = key
            state.dailyConfigs[index] = config
        } else {
            state.dailyConfigs.add(config)
        }
        state.dailyAsked = true
        scheduleFirstDose()
        save()
        null
    }

    // Apaga a rotina (e os avisos de dose dela). Devolve onde ela estava, para desfazer.
    suspend fun removeRoutine(key: String): Pair<DailyConfig, Int>? = inQueue {
        val index = state.dailyConfigs.indexOfFirst { it.toCheck().key == key }
        if (index < 0) return@inQueue null
        val config = state.dailyConfigs.removeAt(index)
        for (t in state.tasks.filter { it.daily?.key == key }) { reminders.cancel(t.id); state.tasks.remove(t) }
        for (t in state.tasks.filter { it.dailyLink == key }) t.dailyLink = null
        scheduleFirstDose()
        save()
        config to index
    }

    suspend fun restoreRoutine(config: DailyConfig, index: Int) = inQueue {
        if (state.dailyConfigs.none { it.toCheck().key == config.toCheck().key }) state.dailyConfigs.add(index.coerceIn(0, state.dailyConfigs.size), config)
        scheduleFirstDose()
        save()
    }

    // ---------- configurar as rotinas de todo dia ----------
    private fun sayDailyAsk(): String = say(
        "Tem alguma tarefa que se repete todo dia e que você precisa que eu te lembre? Pode ser um remédio, uma vitamina, beber água... Se não tiver, é só dizer \"não\" (depois dá pra configurar escrevendo \"rotina diária\").",
        listOf(ChatAction("Sim", "sim"), ChatAction("Não", "não")),
    )

    private fun sayDailyName(): String = say("Qual é? Escreva como um verbo, por exemplo: \"tomar remédio de TDAH\" ou \"beber água\".")

    // Pergunta se tem rotinas, só uma vez (e de novo depois de resetar), quando já deu pra falar de outra coisa:
    // sabe o seu nome e a configuração do celular já acabou.
    private suspend fun maybeAskDaily(): List<String> {
        if (state.dailyAsked || state.pending != null || !state.onboarded || state.userName == null) return emptyList()
        if (!(state.setup == SetupStep.DONE || !system.info().native)) return emptyList()
        state.dailyAsked = true
        state.pending = Pending.DailySetup(DailyStep.ASK)
        return listOf(sayDailyAsk())
    }

    private suspend fun dailySetupStep(p: Pending.DailySetup, text: String): List<String> {
        val f = fold(text)
        if (f has """^(cancela|cancelar|deixa|deixa pra la|esquece|sair|chega|para)$""") {
            state.pending = null
            return listOf(say("Tá bom, deixei como estava. Quando quiser, escreva \"rotina diária\"."))
        }
        val yes = f has """^(sim|s|tenho|tem|quero|claro|isso|pode|tenho sim|tem sim)\b"""
        val no = f has """^(nao|n|nenhuma|nada|nao tenho|agora nao|so isso|so essa|pular)\b"""
        when (p.step) {
            DailyStep.ASK -> {
                if (yes) { state.pending = Pending.DailySetup(DailyStep.NAME); return listOf(sayDailyName()) }
                if (no) { state.pending = null; return listOf(say("Tá bom! Quando precisar, escreva \"rotina diária\" e eu pergunto.")) }
                return listOf(say("É só responder sim ou não: tem alguma tarefa de todo dia pra eu te lembrar?", listOf(ChatAction("Sim", "sim"), ChatAction("Não", "não"))))
            }
            DailyStep.NAME -> {
                val task = text.trim().trimEnd('.', '!', '?').replaceFirstChar { it.lowercase() }
                if (!startsWithInfinitive(task)) return listOf(say("Escreva como um verbo, por exemplo: \"tomar remédio de TDAH\" ou \"beber água\"."))
                state.pending = Pending.DailySetup(DailyStep.COUNT, task)
                return listOf(say("Quantas vezes por dia? (por exemplo: 3)"))
            }
            DailyStep.COUNT -> {
                val n = parseCount(text) ?: return listOf(say("Me diz só o número de vezes por dia, de 1 a 12. Por exemplo: 3."))
                state.pending = p.copy(step = DailyStep.FIRST, doses = n)
                return listOf(say("A que horas é o primeiro aviso do dia? (por exemplo: 8h ou 8:30)"))
            }
            DailyStep.FIRST -> {
                val (h, m) = parseClock(text) ?: return listOf(say("Não entendi a hora. Escreva assim: 8h, 8:30 ou 9 da noite."))
                if (p.doses == 1) return finishDailySetup(p.copy(hour = h, minute = m), null)
                state.pending = p.copy(step = DailyStep.INTERVAL, hour = h, minute = m)
                return listOf(say("De quantas em quantas horas são os outros avisos? (por exemplo: 5)"))
            }
            DailyStep.INTERVAL -> {
                val hours = parseCount(text) ?: return listOf(say("Me diz o intervalo em horas, de 1 a 12. Por exemplo: 5."))
                return finishDailySetup(p, hours)
            }
            DailyStep.MORE -> {
                if (yes) { state.pending = Pending.DailySetup(DailyStep.NAME); return listOf(sayDailyName()) }
                if (no) { state.pending = null; return listOf(say("Pronto! Qualquer mudança, escreva \"rotina diária\".")) }
                return listOf(say("Tem mais alguma tarefa de todo dia? Responda sim ou não.", listOf(ChatAction("Sim", "sim"), ChatAction("Não", "não"))))
            }
        }
    }

    private suspend fun finishDailySetup(p: Pending.DailySetup, interval: Int?): List<String> {
        val config = DailyConfig(p.task!!, p.doses, p.hour, p.minute, interval)
        val key = config.toCheck().key
        state.dailyConfigs = (state.dailyConfigs.filter { it.toCheck().key != key } + config).take(MAX_ROUTINES).toMutableList()
        scheduleFirstDose()
        val (shown, cut) = routineTimes(config)
        val list = joinTimes(shown)
        val cutNote = if (cut) " A última cairia depois das ${LAST_DOSE_HOUR}h, então essa eu não marco." else ""
        val perDay = if (p.doses == 1) "uma vez por dia" else "${p.doses} vezes por dia"
        state.pending = Pending.DailySetup(DailyStep.MORE)
        return listOf(
            say(
                "Anotado: ${config.task}, $perDay (${list}).$cutNote O primeiro aviso toca todo dia, mesmo com o app fechado; os outros eu marco quando você me disser que fez.",
                null,
                "rotina diária · ${config.task}",
            ),
            say("Tem mais alguma tarefa de todo dia?", listOf(ChatAction("Sim", "sim"), ChatAction("Não", "não"))),
        )
    }

    private suspend fun clearRoutines() {
        state.dailyConfigs = mutableListOf()
        state.dailyAsked = false
        scheduleFirstDose() // sem rotinas: cancela os alarmes diários
    }

    // ---------- coisas diárias (remédio) ----------
    // true se é a primeira vez no dia ou se faz mais de 2 horas desde a última vez; guarda a hora de agora
    private fun freshVisit(now: LocalDateTime): Boolean {
        val last = state.lastSeenAt
        state.lastSeenAt = now
        return last == null || last.toLocalDate() != now.toLocalDate() || msBetween(last, now) > TWO_HOURS
    }

    private fun dailyAnswer(key: String, slot: String): DailyAnswer? =
        state.dailyLog.filter { it.key == key && it.slot == slot }.lastOrNull()?.answer

    private fun logDaily(key: String, slot: String, answer: DailyAnswer) {
        state.dailyLog.add(DailyEntry(key, slot, answer, now()))
        if (state.dailyLog.size > 300) state.dailyLog.subList(0, state.dailyLog.size - 300).clear()
    }

    // Quantas doses de "key" já foram respondidas hoje (tomei ou pulei; "ainda não tomei" não conta,
    // continua esperando a mesma dose). É a contagem, não o nome do período, que decide se o dia acabou.
    private fun dosesLogged(key: String, day: String): Int =
        state.dailyLog
            .filter { it.key == key && slotDayOf(it.slot) == day && (it.answer == DailyAnswer.TAKEN || it.answer == DailyAnswer.SKIPPED) }
            .map { it.slot }.toSet().size

    // "Boa tarde, Carol! Já tomou o remédio de TDAH da tarde?" com os botões.
    // fresh = primeira vez no dia ou depois de 2 horas. Se você disse "não tomei", pergunta de novo em qualquer volta.
    private suspend fun dailyQuestions(now: LocalDateTime, fresh: Boolean): List<String> {
        val autoSkipped = autoSkipStale(now).toMutableList()
        val hello = "${greeting(periodOf(now))}$comma!"
        val ask = mutableListOf<DailyAsk>()
        for (c in checks()) {
            // tarefa que cuida dessa dose: a do sistema (t.daily) ou a sua, ligada por "sim, é o remédio" (t.dailyLink)
            fun isDose(t: Task) = t.daily?.key == c.key || t.dailyLink == c.key
            // lembrete de dose esquecido há mais de 6 horas, sem NENHUMA resposta (nem "não tomei"): antes só fechava
            // em silêncio, sem logar nem agendar a próxima — travava a cadeia do mesmo jeito que o "não tomei" parado.
            for (t in open().filter { isDose(it) && it.due != null && msBetween(it.due!!, now) > SIX_HOURS }) {
                val daily = t.daily
                if (daily != null) {
                    skipDose(daily.key, daily.slot, now)
                    autoSkipped.add(say(">:/ Fiquei muito tempo sem resposta sobre ${c.name} ${periodName(periodOf(t.due!!))}, então pulei essa dose sozinho."))
                } else {
                    t.done = true
                    reminders.cancel(t.id)
                }
            }
            val reminderTasks = open().filter { isDose(it) && it.due != null }
            // a dose já tocou (talvez com o app fechado): a pergunta é sobre essa dose; só eu pergunto, nenhuma outra tarefa fala disso no chat.
            // tarefa de todo dia (repete): o laço lá em cima já reagendou o "due" pra amanhã e guardou a hora de hoje em "awaiting"
            val overdueTask = reminderTasks.find { it.awaiting != null || !it.due!!.isAfter(now) }
            val day = slotDay(now)
            val done = dosesLogged(c.key, day)
            if (done >= c.doses) continue // já respondeu as doses de hoje
            val slot = doseSlot(day, done + 1)
            val at = overdueTask?.let { it.awaiting ?: it.due!! } ?: now
            val again = dailyAnswer(c.key, slot) == DailyAnswer.NOT
            if (overdueTask == null && !fresh && !again) continue
            // já tem um lembrete agendado pra essa dose: ele quem avisa na hora, não pergunta antes
            if (overdueTask == null && reminderTasks.any { slotDay(it.due!!) == day }) continue
            ask.add(DailyAsk(c, slot, again, at))
        }
        if (ask.isEmpty()) return if (fresh) autoSkipped + say(hello) else autoSkipped
        val replies = ask.mapIndexed { i, (c, _, again, at) ->
            val question = if (again && !fresh) "De novo: ${c.question(at)}" else c.question(at)
            say(if (i == 0 && fresh) "$hello $question" else question, dailyButtons(c))
        }
        state.pending = Pending.Daily(ask[0].c.key, ask[0].slot)
        return autoSkipped + replies
    }

    // Logo depois do "bom dia": o que ainda vem por aí hoje, numa linha só (sem espalhar vários avisos)
    private fun todayAgenda(now: LocalDateTime): List<String> {
        val today = now.toLocalDate()
        val items = open().filter { it.due != null && it.text != TIMER && it.due!!.isAfter(now) && it.due!!.toLocalDate() == today }
        if (items.isEmpty()) return emptyList()
        val list = items.joinToString(", ") { "${hhmm(it.due!!)} ${label(it)}" }
        return listOf(say("Hoje ainda tem: $list."))
    }

    private fun dailyButtons(c: DailyCheck) = listOf(
        ChatAction(upper(c.verb), "${c.verb} ${c.name}"),
        ChatAction("Não ${c.verb}", "não ${c.verb} ${c.name}"),
        ChatAction("Não vou ${c.infinitive} hoje", "não vou ${c.infinitive} ${c.name} hoje"),
        ChatAction("Me lembre em 10 minutos", "me lembre do ${c.name} em 10 minutos"),
    )

    // De qual dose você está falando: a que eu perguntei, a do lembrete que tocou,
    // ou a próxima ainda não respondida hoje (pelo número, não pelo nome de período)
    private fun dailySlot(key: String, at: LocalDateTime = now(), usePending: Boolean = true): String {
        val p = state.pending
        if (usePending && p is Pending.Daily && p.key == key) return p.slot
        val fired = open().find { it.daily?.key == key && it.due != null && !it.due!!.isAfter(now()) }
        if (fired != null) return fired.daily!!.slot
        val c = dailyCheck(key)!!
        val day = slotDay(at)
        val done = dosesLogged(key, day)
        return doseSlot(day, minOf(done + 1, c.doses))
    }

    // Tira os lembretes em aberto de uma dose (o de 10 minutos ou o da próxima dose)
    private suspend fun clearDaily(key: String, slot: String, done: Boolean) {
        for (t in open().filter { it.daily?.key == key && it.daily?.slot == slot }) {
            if (done) {
                t.done = true
                t.doneAt = now()
            } else {
                state.tasks.removeAll { it.id == t.id }
            }
            reminders.cancel(t.id)
        }
    }

    // "tomei", "tomei às 14h", "tomei há 2 horas": anota a dose e marca o lembrete da próxima (5 horas depois)
    private suspend fun dailyTaken(key: String, slotIn: String? = null, rest: String = ""): List<String> {
        val c = dailyCheck(key)!!
        val now = now()
        val at = takenAt(rest, now)
        if (at is Taken.Future) return listOf(say("""Hmm, ainda não deu essa hora. Que horas você tomou? Pode ser "tomei às 14h" ou "tomei há 1 hora"."""))
        val whenTaken = (at as? Taken.At)?.time ?: now
        val slot = slotIn ?: dailySlot(key, whenTaken, at == null) // disse a hora: a dose sai da hora, não da pergunta
        state.pending = null
        logDaily(key, slot, DailyAnswer.TAKEN)
        clearDaily(key, slot, true) // o lembrete de 10 minutos, se tinha, não precisa mais tocar
        for (linked in open().filter { it.dailyLink == key && it.awaiting != null }) {
            linked.awaiting = null // o lembrete de todo dia dessa dose para de insistir
            scheduleTask(linked)
        }
        var detail = "${hhmm(whenTaken)} · ${c.name} ${periodName(periodOf(whenTaken))}"
        val ok = pick(listOf("Boa$comma!", "Anotado$comma, ${c.verb}!", "Isso aí$comma!"))
        val day = slotDayOf(slot)
        val n = doseNumberOfSlot(slot)
        scheduleFirstDose() // respondeu a dose: o alarme de hoje pode já não valer
        val interval = c.intervalHours ?: return listOf(say("$ok Essa era a última de hoje.", null, detail))
        val last = isLastDose(c, n, whenTaken.plusHours(interval.toLong()))
        if (last && c.firstHour == null) return listOf(say("$ok Essa era a última de hoje.", null, detail))
        // última dose do dia (a 3ª, ou a que deixaria a próxima depois da hora-limite): agenda a 1ª de amanhã numa hora fixa
        val due = if (last) nextDayAt(day, c.firstHour!!, c.firstMinute) else whenTaken.plusHours(interval.toLong())
        val next = if (last) doseSlot(dayKey(due.toLocalDate()), 1) else doseSlot(day, n + 1)
        clearDaily(key, next, false)
        if (last) {
            // amanhã às 8h quem avisa é o lembrete diário (não precisa de um segundo)
            detail += " · próxima ${hhmm(due)}"
            return listOf(say("$ok Essa era a última de hoje. Te lembro amanhã às ${hhmm(due)}.", null, detail))
        }
        if (!last && !due.isAfter(now)) {
            // contou tarde: a próxima já devia ter sido tomada
            state.pending = Pending.Daily(key, next)
            return listOf(say("$ok A próxima era às ${hhmm(due)}. ${c.question(due)}", dailyButtons(c), detail))
        }
        val t = Task(state.nextId++, c.task, due, null, false, now, daily = DailyRef(key, next))
        t.alerts = alertsFor(t.text, name)
        state.tasks.add(t)
        scheduleTask(t)
        val when2 = if (last) "amanhã às ${hhmm(due)}" else "às ${hhmm(due)}"
        detail += " · próxima ${hhmm(due)}"
        return listOf(say(if (last) "$ok Essa era a última de hoje. Te lembro $when2." else "$ok Te lembro da próxima $when2.", null, detail))
    }

    private fun dailyNotTaken(key: String): List<String> {
        val c = dailyCheck(key)!!
        val slot = dailySlot(key)
        state.pending = null
        logDaily(key, slot, DailyAnswer.NOT)
        return listOf(say("Então toma agora que eu fico de olho. Quando voltar aqui, eu pergunto de novo.", listOf(ChatAction("Me lembre em 10 minutos", "me lembre do ${c.name} em 10 minutos"))))
    }

    // Marca uma dose como pulada e agenda (de verdade, com aviso nativo) a próxima. Não mexe em pending
    // nem fala nada no chat — quem chama decide o texto (dailySkip fala, autoSkipStale só avisa se quiser).
    private suspend fun skipDose(key: String, slot: String, now: LocalDateTime): LocalDateTime? {
        val c = dailyCheck(key)!!
        logDaily(key, slot, DailyAnswer.SKIPPED)
        clearDaily(key, slot, true)
        for (linked in open().filter { it.dailyLink == key && it.awaiting != null }) {
            linked.awaiting = null
            scheduleTask(linked)
        }
        scheduleFirstDose()
        val interval = c.intervalHours ?: return null
        val day = slotDayOf(slot)
        val n = doseNumberOfSlot(slot)
        val last = isLastDose(c, n, now.plusHours(interval.toLong()))
        if (last && c.firstHour == null) return null
        val due = if (last) nextDayAt(day, c.firstHour!!, c.firstMinute) else now.plusHours(interval.toLong())
        if (!due.isAfter(now)) return null // já tão atrasada que nem dá pra agendar; a pergunta normal resolve na próxima vez
        val next = if (last) doseSlot(dayKey(due.toLocalDate()), 1) else doseSlot(day, n + 1)
        clearDaily(key, next, false)
        if (last) return due // amanhã às 8h quem avisa é o lembrete diário
        val t = Task(state.nextId++, c.task, due, null, false, now, daily = DailyRef(key, next))
        t.alerts = alertsFor(t.text, name)
        state.tasks.add(t)
        scheduleTask(t)
        return due
    }

    // "não vou tomar essa dose hoje": pula de propósito (diferente de "não tomei", que ainda vai tomar e insiste de novo);
    // libera a próxima dose normalmente, sem ficar perguntando sobre essa
    private suspend fun dailySkip(key: String): List<String> {
        val c = dailyCheck(key)!!
        val now = now()
        val slot = dailySlot(key)
        state.pending = null
        val detail = "pulou · ${c.name} ${periodName(periodOf(now))}"
        val due = skipDose(key, slot, now)
        return listOf(say(">:/", null, if (due != null) "$detail · próxima ${hhmm(due)}" else detail))
    }

    // "não tomei" sem nenhuma resposta depois (nem tomou, nem pediu "me lembre"), por mais de 6 horas: trava o
    // dia inteiro, porque "não tomei" não conta como resolvida e a próxima dose nunca chega a ser agendada de
    // verdade (só reaparece como pergunta quando você abre o app). Resolve sozinha como "pulou" e libera a próxima.
    private suspend fun autoSkipStale(now: LocalDateTime): List<String> {
        val replies = mutableListOf<String>()
        for (c in checks()) {
            val entry = state.dailyLog.filter { it.key == c.key }.lastOrNull()
            if (entry == null || entry.answer != DailyAnswer.NOT || msBetween(entry.at, now) < SIX_HOURS) continue
            skipDose(c.key, entry.slot, now)
            replies.add(say(">:/ Já fazia muito tempo sem resposta sobre ${c.name} ${periodName(periodOf(entry.at))}, então pulei essa dose sozinho."))
        }
        return replies
    }

    // "Me lembre em 10 minutos": vira um lembrete normal (com insistência e o botão "Feito")
    private suspend fun dailyRemind(key: String, rest: String): List<String> {
        val c = dailyCheck(key)!!
        val slot = dailySlot(key)
        state.pending = null
        clearDaily(key, slot, false) // tocou de novo: troca o lembrete antigo pelo novo
        var whenParsed = parseWhen("${c.task} $rest", now())
        if (whenParsed.due == null || !whenParsed.due!!.isAfter(now())) whenParsed = parseWhen("${c.task} daqui a 10 minutos", now())
        return newTask(whenParsed, null, DailyRef(key, slot))
    }

    // ---------- avisos ----------
    // Agenda o aviso; as 12 tarefas mais próximas também insistem de 1 em 1 minuto
    // (o Android limita a 500 alarmes por app, e cada tarefa que insiste usa 31)
    private suspend fun scheduleTask(t: Task) {
        if (t.alerts == null) t.alerts = alertsFor(t.text, name) // tarefas antigas, de antes dos avisos guardados
        reminders.schedule(t, true, t.awaiting) // toda tarefa insiste: só há um alarme de insistência pendente por vez
    }

    // Reagenda tudo (depois de reiniciar o celular, que apaga os alarmes)
    suspend fun rearm() = inQueue {
        scheduleFirstDose()
        for (t in state.tasks.toList()) scheduleTask(t)
    }

    // Lembrete saiu com o app aberto
    suspend fun onFired(taskId: Int, nag: Boolean = false): String? = inQueue { onFiredNow(taskId, nag) }

    private fun onFiredNow(taskId: Int, nag: Boolean): String? {
        if (nag) return null // aviso repetido: só vibra, não enche a conversa
        val t = task(taskId)
        if (t == null || t.done) return null
        val now = now()
        t.firedAt = now
        if (t.daily == null) t.awaiting = now
        state.lastFiredId = t.id
        val repeat = t.repeat
        val due = t.due
        if (repeat != null && due != null) t.due = nextOccurrence(repeat, due.hour, due.minute, now.plusMinutes(1))
        save()
        if (t.daily != null || t.dailyLink != null) return null // o remédio quem pergunta é a saudação (dailyQuestions); sem duplicar aqui
        return say((t.alerts ?: alertsFor(t.text, name)).first, taskButtons(t))
    }

    // Botões da notificação
    suspend fun onAction(taskId: Int, action: NotificationAction): String? = inQueue {
        if (taskId in FIRST_DOSE_ID until FIRST_DOSE_ID + state.dailyConfigs.size) {
            // botões do alarme da 1ª dose: não é uma tarefa, então vira o comando equivalente do remédio
            val c = checks()[taskId - FIRST_DOSE_ID]
            return@inQueue when (action) {
                NotificationAction.DONE -> handleNow("${c.verb} ${c.name}", false).firstOrNull()
                NotificationAction.SNOOZE -> handleNow("me lembre do ${c.name} em 10 minutos", false).firstOrNull()
                NotificationAction.OPEN -> null
            }
        }
        when (action) {
            NotificationAction.DONE -> handleNow("feito $taskId", false).firstOrNull()
            NotificationAction.SNOOZE -> handleNow("adia $taskId 10 min", false).firstOrNull()
            NotificationAction.OPEN -> null
        }
    }

    // ---------- mensagem escrita por você ----------
    suspend fun handle(input: String, echo: Boolean = true): List<String> = inQueue { handleNow(input, echo) }

    private suspend fun handleNow(input: String, echo: Boolean): List<String> {
        val text = input.trim()
        if (text.isEmpty()) return emptyList()
        current = null
        if (echo) {
            current = ChatMessage(Sender.ME, text, now())
            state.messages.add(current!!)
            state.lastSeenAt = now() // conversando também conta como "entrei no app"
        }
        // "Cisco, me lembre de..." / "Cisco me lembre...": é você chamando por ele, não faz parte do pedido
        var request = text.replace(Regex("^cisco\\b[\\s,:;!.-]*", RegexOption.IGNORE_CASE), "").trim().ifEmpty { text }
        // correção que você me ensinou depois de um "erro" (só quando não há pergunta em aberto)
        if (state.pending == null) {
            val learned = applyLearned(state.learned, request)
            if (learned != null && learned.isNotEmpty() && keyOf(learned) != keyOf(request)) {
                current?.detail = "entendi como: \"$learned\""
                request = learned
            }
        }
        val setupPending = state.pending
        if (setupPending is Pending.DailySetup) {
            val replies = dailySetupStep(setupPending, request).toMutableList()
            current = null
            save()
            return replies
        }
        val correcting = if (echo) state.correctionFor else null
        val fired = task(state.lastFiredId ?: -1)
        val intent = interpret(
            request,
            RulesContext(
                now = now(),
                pending = state.pending,
                setup = state.setup,
                previousBotActions = (state.messages.getOrNull(state.messages.size - (if (echo) 2 else 1))?.actions ?: emptyList()).map { it.say },
                lastFiredId = state.lastFiredId,
                lastFiredTask = if (fired != null && !fired.done) FiredTask(fired.text, fired.daily != null) else null,
                noteMatches = { q -> findNotes(q).size },
                daily = checks(),
            ),
        )
        // foto de como tudo estava: "erro" na próxima mensagem volta para cá
        if (echo && intent !is Intent.Mistake && intent !is Intent.ChatDeleteLast) {
            state.undo = UndoPoint(
                index = state.messages.size - 1,
                said = text,
                tasks = state.tasks.map { it.copy() },
                notes = state.notes.toList(),
                dailyLog = state.dailyLog.toList(),
                lastTaskId = state.lastTaskId,
                lastFiredId = state.lastFiredId,
                learned = state.learned.toList(),
                correctionFor = state.correctionFor,
            )
        }
        val replies = execute(intent).toMutableList()
        // logo depois de um "erro": se entendi a frase nova, pergunto antes de aprender a troca
        // (antes aprendia direto; passou a confirmar porque uma frase solta virou correção errada sem querer)
        if (correcting != null && intent !is Intent.Mistake) {
            state.correctionFor = null
            // guardar sem hora é o que eu faço quando não sei o que é: não conta como "entendi"
            val silentNote = intent is Intent.TaskNew && intent.`when`.due == null
            if (!notUnderstood(intent) && !silentNote) {
                state.pending = Pending.ConfirmLearn(correcting, request)
                replies.add(
                    say(
                        "Entendo \"$correcting\" como \"$request\" — era isso que você quis dizer, ou é outro assunto?",
                        listOf(ChatAction("Sim, é a correção", "sim, aprende"), ChatAction("Não, é outro assunto", "não, deixa")),
                    ),
                )
            }
        }
        if (echo && intent !is Intent.ChatDeleteLast && intent !is Intent.Mistake) replies.addAll(dailyUndated())
        current = null
        save()
        return replies
    }

    private suspend fun execute(intent: Intent): List<String> {
        val pending = state.pending
        // perguntas em aberto valem só para a mensagem seguinte
        if (pending is Pending.Suggest || pending is Pending.Which ||
            (pending is Pending.AskName && intent !is Intent.NameSet) ||
            (pending is Pending.Daily && !isDailyIntent(intent)) ||
            (pending is Pending.NoteWhen && intent !is Intent.NoteWhen) ||
            (pending is Pending.LinkDaily && !isDailyIntent(intent)) ||
            (pending is Pending.ConfirmLearn && intent !is Intent.LearnConfirm && intent !is Intent.LearnCancel)
        ) state.pending = null

        when (intent) {
            Intent.Help -> return listOf(say(HELP))
            Intent.Onboarding -> return onboarding()
            Intent.WhoAmI -> return listOf(say("Sou o Cisco, seu estagiário. Anoto o que você precisar e te lembro na hora certa. Tudo fica só aqui no seu celular."))
            Intent.Thanks -> return listOf(say(pick(listOf("Imagina! Tô aqui.", "De nada! Qualquer coisa, me chama.", "Por nada!"))))
            is Intent.Greet -> {
                val today = dueOn(0)
                val hello = "${intent.hello}$comma!"
                return listOf(say(if (today.isNotEmpty()) "$hello Pra hoje você tem:\n${today.joinToString("\n") { line(it) }}" else "$hello Nada marcado pra hoje. Quer que eu anote alguma coisa?"))
            }
            is Intent.NameSet -> {
                val replies = setName(intent.name).toMutableList()
                replies.addAll(maybeAskDaily())
                return replies
            }

            is Intent.TaskNew -> {
                // Só tempo, sem nome de tarefa ("30 minutos", "daqui 10 min"): se tem algo esperando resposta
                // (tocou e você ainda não disse "feito"/"tomei"), é pra adiar aquilo, não criar um temporizador novo.
                if (intent.`when`.task.isEmpty() && intent.`when`.relativeMs != null) {
                    val awaiting = open().filter { it.awaiting != null && it.daily == null && it.dailyLink == null }
                    val t = awaiting.find { it.id == state.lastFiredId } ?: awaiting.firstOrNull()
                    if (t != null) return applySnooze(t, intent.`when`)
                }
                return newTask(intent.`when`, pending as? Pending.AskWhen)
            }
            is Intent.TaskWhen -> {
                state.pending = null
                val t = task(intent.taskId)
                return if (t != null) listOf(setWhen(t, intent.`when`, applyWhen(t, intent.`when`))) else newTask(intent.`when`, null)
            }
            is Intent.TaskKeepUndated -> {
                state.pending = null
                val t = task(intent.taskId)
                return listOf(say("Ok, fica sem hora${t?.let { about(it) } ?: ""}. Amanhã, quando você falar comigo, eu te lembro."))
            }
            Intent.TaskDoneLastFired -> return done(task(state.lastFiredId ?: -1))
            is Intent.TaskDone -> {
                return when (val found = resolve(intent.ref)) {
                    is Found.One -> done(found.task)
                    is Found.Many -> listOf(whichOne(found.tasks, "", WhichAction.DONE))
                    Found.None -> listOf(whichOne(emptyList(), "", WhichAction.DONE))
                }
            }
            is Intent.TaskDelete -> return deleteTask(intent.ref)
            is Intent.TaskSnooze -> return snooze(intent.taskId, intent.rest)
            is Intent.ListTasks -> return listOf(say(list(intent.scope)))

            is Intent.DailyLink -> return linkDaily(intent.taskId, intent.key)
            is Intent.DailyUnlink -> {
                state.pending = null
                return listOf(say("Tá bom, fica como um lembrete separado."))
            }
            is Intent.DailyTaken -> return dailyTaken(intent.key, null, intent.rest ?: "")
            is Intent.DailyNotTaken -> return dailyNotTaken(intent.key)
            is Intent.DailySkip -> return dailySkip(intent.key)
            is Intent.DailyRemind -> return dailyRemind(intent.key, intent.rest)

            is Intent.NoteSave -> return listOf(saveNote(intent.content))
            is Intent.NoteWhen -> return noteToTask(intent.noteId, intent.`when`)
            Intent.ChatDeleteLast -> return deleteLast()
            Intent.Mistake -> return mistake()
            is Intent.NumberAlone -> return listOf(say("O que você quer fazer com o ${intent.n}? Por exemplo: \"apaga ${intent.n}\", \"feito ${intent.n}\" ou \"adia ${intent.n} 10 min\"."))
            Intent.NoteList -> return listOf(say(listNotes(state.notes, "")))
            is Intent.NoteRecall -> {
                val hits = findNotes(intent.query)
                if (hits.isNotEmpty()) return listOf(say(listNotes(hits, intent.query)))
                return listOf(say("Não tenho nada guardado sobre \"${intent.query.trim()}\". Se quiser, me fala \"guarde na memória ...\" que eu guardo."))
            }

            Intent.HabitsShow -> {
                val lines = summary(state.history, now()) { labelFor(it) }
                val fixes = state.learned.mapIndexed { i, l -> "${i + 1}. \"${l.example}\" = \"${l.right.replace(rx("\\{(\\d+)\\}"), "N")}\"" }
                val parts = mutableListOf(
                    if (lines.isNotEmpty()) "Isso é o que eu reparei até agora:\n${lines.joinToString("\n")}"
                    else "Ainda tô te conhecendo. Com o tempo eu vou reparando nos seus horários e te sugiro coisas.",
                )
                if (fixes.isNotEmpty()) parts.add("Correções que você me ensinou (N = qualquer número):\n${fixes.joinToString("\n")}\n(\"esquece a correção <número>\" apaga só uma; \"esquece as correções\" apaga todas)")
                return listOf(say(parts.joinToString("\n\n")))
            }
            Intent.CorrectionsForget -> {
                state.learned = mutableListOf()
                state.correctionFor = null
                return listOf(say("Pronto, esqueci as correções que você tinha me ensinado."))
            }
            is Intent.CorrectionsForgetOne -> {
                val removed = state.learned.getOrNull(intent.n - 1)
                    ?: return listOf(say("Não achei a correção número ${intent.n}. Digite \"o que você aprendeu?\" pra ver os números certos."))
                state.learned = state.learned.filterIndexed { i, _ -> i != intent.n - 1 }.toMutableList()
                return listOf(say("Pronto, esqueci: quando você dizia \"${removed.example}\"."))
            }
            Intent.LearnConfirm -> {
                if (pending !is Pending.ConfirmLearn) return listOf(say("Não tenho nenhuma correção esperando confirmação agora."))
                state.pending = null
                state.learned = remember(state.learned, learn(pending.wrong, pending.right, now())).toMutableList()
                return listOf(say("Aprendi: quando você disser \"${pending.wrong}\", vou entender \"${pending.right}\".", null, "\"o que você aprendeu?\" mostra as correções"))
            }
            Intent.LearnCancel -> {
                state.pending = null
                return listOf(say("Tá bom, não vou aprender isso como correção."))
            }
            Intent.HabitsForget -> {
                state.history = mutableListOf()
                return listOf(say("Pronto, esqueci tudo o que tinha aprendido sobre os seus hábitos. As tarefas continuam anotadas."))
            }
            Intent.SuggestAccept -> {
                val t = if (pending is Pending.Suggest) task(pending.taskId) else null
                return if (t != null && pending is Pending.Suggest) listOf(say(applySuggestion(t, pending))) else listOf(say("Ok!"))
            }
            Intent.SuggestReject -> return listOf(say("Tá bom, deixei como estava."))

            Intent.Diagnose -> {
                val text = diagnosis()
                val sent = sendDiagnosisToJarvis(text)
                return listOf(say(if (sent) "$text\n\n(mandei uma cópia disso pro jarvis agora, com o histórico de hoje junto)" else text))
            }
            Intent.Test -> {
                reminders.test(60)
                return listOf(say("Mandei um aviso de teste pra daqui a 1 minuto (${hhmm(now().plusMinutes(1))}). Pode sair do app ou bloquear a tela, mas não feche ele pela lista de apps recentes. Se o aviso não chegar, escreva \"diagnóstico\"."))
            }
            Intent.SetupStart -> {
                val replies = startSetup()
                return replies.ifEmpty { listOf(say("Aqui no navegador não tem o que liberar; isso é só no celular.")) }
            }
            Intent.SetupBattery -> {
                system.requestBattery()
                return listOf(say("Abri. Escolha \"Permitir\" e volte aqui que eu sigo."))
            }
            Intent.SetupAutostart -> {
                system.openAutostart()
                return listOf(say("Abri. Ligue o Cisco na lista, volte aqui e toque em \"Liguei\"."))
            }
            Intent.SetupNotifications -> {
                system.openNotifications()
                return listOf(say("Abri. Ligue o que eu falei, volte aqui e toque em \"Liguei\"."))
            }
            Intent.SetupNext -> {
                val idx = SETUP_ORDER.indexOf(state.setup ?: SetupStep.DONE)
                val replies = advanceSetup(SETUP_ORDER.getOrNull(idx + 1) ?: SetupStep.DONE).toMutableList()
                replies.addAll(maybeAskDaily())
                return replies
            }
            Intent.SetupExactAlarm -> {
                reminders.openExactAlarmSettings()
                return listOf(say("Abri a tela de \"Alarmes e lembretes\". Libera pro Cisco e volta aqui."))
            }
            is Intent.RemoteConnect -> return listOf(say(connectJarvis(intent.url)))
            Intent.RemoteStatus -> return listOf(say(jarvisStatus()))
            Intent.RemotePairHelp -> return listOf(
                say("Esse comando é pra rodar no terminal do jarvis, não aqui: sudo cisco-parear\nDepois, em até 5 minutos, me manda aqui: conectar jarvis <endereço> (o endereço aparece no fim do instalar.sh, tipo jarvis.tailXXXX.ts.net:8443)."),
            )
            Intent.RemoteDisconnect -> {
                remote.disconnect()
                return listOf(say("Pronto, desconectei do jarvis. A cópia que já está lá continua; pra apagar, é no jarvis."))
            }
            Intent.ChatClearAsk -> return listOf(
                say(
                    "Quer que eu apague as mensagens desta conversa? As tarefas, o que você me pediu pra guardar e o que eu aprendi continuam guardados.",
                    listOf(ChatAction("Sim, limpar", "confirmar limpar conversa"), ChatAction("Não", "não limpar")),
                ),
            )
            Intent.ChatClearConfirm -> {
                state.messages = mutableListOf()
                state.pending = null
                return listOf(say("Pronto, limpei a conversa. Suas tarefas, o que você me pediu pra guardar e o que eu aprendi sobre você continuam aqui."))
            }
            Intent.ChatClearCancel -> return listOf(say("Tá bom, deixei a conversa como estava."))

            Intent.ResetAsk -> return listOf(
                say(
                    "Quer mesmo limpar tudo — tarefas, anotações, correções aprendidas, as doses já respondidas hoje e as tarefas de todo dia (aí eu pergunto de novo quais são)? Os hábitos que já reparei continuam guardados.",
                    listOf(ChatAction("Sim, resetar", "confirmar resetar cisco"), ChatAction("Não", "não resetar")),
                ),
            )
            Intent.ResetConfirm -> {
                resetKeepingHabits()
                return listOf(say("Pronto, limpei tudo, inclusive as tarefas de todo dia. Vou te perguntar de novo quais são.")) + maybeAskDaily()
            }
            Intent.ResetCancel -> return listOf(say("Tá bom, não mexi em nada."))

            Intent.DailyRoutines -> {
                val list = checks()
                if (list.isEmpty()) return listOf(say("Você ainda não tem nenhuma tarefa de todo dia. Quer configurar agora?", listOf(ChatAction("Configurar", "adicionar rotina diária"))))
                val lines = list.joinToString("\n") { c -> "- ${c.task}: ${c.doses}x por dia, 1º aviso às ${hhmm(LocalDateTime.of(2000, 1, 1, c.firstHour ?: 0, c.firstMinute))}" + (c.intervalHours?.let { ", de $it em $it horas" } ?: "") }
                return listOf(say("Suas tarefas de todo dia:\n$lines", listOf(ChatAction("Adicionar outra", "adicionar rotina diária"), ChatAction("Refazer do zero", "refazer rotina diária"))))
            }
            is Intent.DailySetupStart -> {
                if (intent.replace) clearRoutines()
                state.dailyAsked = true
                state.pending = Pending.DailySetup(DailyStep.NAME)
                return listOf(sayDailyName())
            }

            Intent.ResetDay -> {
                resetDay()
                return listOf(say("Zerei o dia: esqueci as doses de hoje e os avisos de dose. As outras tarefas continuam."), *dailyQuestions(now(), true).toTypedArray())
            }
            Intent.WipeAsk -> return listOf(
                say(
                    "Quer mesmo apagar a memória toda — tarefas, anotações, o que aprendi, hábitos, doses e esta conversa? Seu nome e a configuração do celular ficam. Não dá pra desfazer.",
                    listOf(ChatAction("Sim, apagar tudo", "confirmar apagar memoria"), ChatAction("Não", "não apagar memoria")),
                ),
            )
            Intent.WipeConfirm -> {
                wipeMemory()
                return listOf(say("Pronto, apaguei a memória toda. Comecei do zero.")) + maybeAskDaily()
            }
            Intent.WipeCancel -> return listOf(say("Tá bom, não apaguei nada."))

            Intent.QuestionUnknown -> return listOf(say("Hmm, não entendi a pergunta. Se for sobre os avisos, escreve \"diagnóstico\". Pra ver o que eu sei fazer, \"ajuda\"."))
            Intent.Unknown -> return listOf(say("Hmm, não entendi direito o que é pra anotar. Me fala de outro jeito? Tipo \"1h passar na farmácia\" ou \"me lembra de ligar pra Ana amanhã às 10h\"."))
        }
    }

    // ---------- nome ----------
    private suspend fun setName(newName: String): List<String> {
        val first = state.pending is Pending.AskName
        state.pending = null
        state.userName = newName
        state.nameAsked = true
        // os avisos já agendados passam a usar o nome
        for (t in open()) {
            t.alerts = alertsFor(t.text, name)
            if (t.due != null) scheduleTask(t)
        }
        val hello = if (newName.isNotEmpty()) "Prazer, $newName!" else "Tudo bem, sem nome então."
        if (!first) return listOf(say(if (newName.isNotEmpty()) "Combinado, a partir de agora te chamo de $newName." else "Tá bom, não vou usar nome."))
        val replies = mutableListOf(say(hello))
        if (state.setup == null) {
            val setup = startSetup()
            if (setup.isNotEmpty()) return replies + setup
        }
        replies.add(say("Me conta a primeira coisa que você quer lembrar."))
        return replies
    }

    // ---------- tarefas ----------
    private suspend fun newTask(whenParsed: ParseResult, pending: Pending.AskWhen?, daily: DailyRef? = null): List<String> {
        if (pending != null) state.pending = null
        val replies = mutableListOf<String>()
        if (pending != null && !pending.soft) {
            // a anterior ficou sem hora ("já passou, pra quando?") e veio outro pedido: vai para a memória
            val old = task(pending.taskId)
            if (old != null && old.due == null) {
                state.tasks.removeAll { it.id == old.id }
                addNote(old.text)
                replies.add(say("(Guardei na memória, sem hora: ${lower(old.text)}.)"))
            }
        }
        // sem hora: só guarda na memória, sem responder; aparece quando você perguntar
        if (whenParsed.due == null && whenParsed.task.isNotEmpty()) {
            // "pode me lembrar de ligar pra Ana?" -> "Ligar pra Ana"
            val subject = whenParsed.task
                .replace(Regex("^\\s*(?:(?:voc[eê]|vc)\\s+)?(?:pode\\s+|poderia\\s+)?(?:me\\s+)?(?:lembr\\w*|avis\\w*)(?:\\s+me)?\\s+(?:de|que|pra|para)\\s+", RegexOption.IGNORE_CASE), "")
                .replace(rx("[\\s?!.]+$"), "")
            val note = addNote(subject.ifEmpty { whenParsed.task })
            state.pending = Pending.NoteWhen(note.id)
            current?.let { it.detail = "guardado na memória"; it.made = Made(note = note.id) }
            return replies
        }
        val text = whenParsed.task.ifEmpty { TIMER } // só o tempo ("5 minutos"): temporizador
        val task = Task(state.nextId++, text, null, null, false, now())
        task.alerts = alertsFor(text, name)
        if (daily != null) task.daily = daily
        state.tasks.add(task)
        if (text != TIMER && daily == null) log(HabitEvent.Created(taskKey(text), now()))
        state.lastTaskId = task.id
        current?.made = Made(task = task.id)
        replies.add(setWhen(task, whenParsed, applyWhen(task, whenParsed)))
        replies.addAll(askDailyLink(task))
        return replies
    }

    // Remédio de todo dia: é uma dose do remédio de TDAH? (se a frase já diz "TDAH", liga direto)
    private fun askDailyLink(t: Task): List<String> {
        val due = t.due
        if (t.repeat != Repeat.Daily || due == null || t.daily != null || t.dailyLink != null) return emptyList()
        val text = fold(t.text)
        val c = checks().find { fold(it.name.split(" ")[0]) in text } ?: return emptyList()
        val p = periodOf(due)
        if (fold(c.name.split(" ").last()) in text) return linkDaily(t.id, c.key)
        state.pending = Pending.LinkDaily(t.id, c.key)
        return listOf(
            say("Esse é o ${c.name} ${periodName(p)}?", listOf(ChatAction("Sim", "sim, é o ${c.name}"), ChatAction("Não, é outro", "não, é outro"))),
        )
    }

    private fun linkDaily(taskId: Int, key: String): List<String> {
        state.pending = null
        val t = task(taskId)
        val c = dailyCheck(key)
        if (t == null || c == null) return listOf(say("Hmm, não achei esse lembrete."))
        t.dailyLink = key
        val p = periodName(periodOf(t.due ?: now()))
        val next = c.intervalHours?.let { " e já marco a próxima $it horas depois" } ?: ""
        return listOf(say("Combinado! Quando você disser que ${c.verb}, conto como a dose $p de ${c.name}$next."))
    }

    // Põe a hora na tarefa e agenda. Devolve o que a resposta precisa contar.
    private suspend fun applyWhen(task: Task, parsed: ParseResult): WhenResult {
        var due = parsed.due!!
        val repeat = parsed.repeat
        // dia sem hora: usa a hora que você costuma escolher para isso, se já aprendeu
        var learned = false
        val pref = if (parsed.defaultTime) preferredTime(state.history, taskKey(task.text)) else null
        if (pref != null) {
            val candidate = if (repeat != null) nextOccurrence(repeat, pref.hour, pref.minute, now())
            else LocalDateTime.of(due.toLocalDate(), java.time.LocalTime.of(pref.hour, pref.minute))
            if (repeat != null || candidate.isAfter(now())) {
                due = candidate
                learned = true
            }
        }
        if (repeat == null && !due.isAfter(now())) {
            state.pending = Pending.AskWhen(task.id)
            return WhenResult(false, learned, due)
        }
        task.due = due
        task.repeat = repeat
        task.firedAt = null
        scheduleTask(task)
        if (!parsed.defaultTime && parsed.relativeMs == null) log(HabitEvent.Scheduled(taskKey(task.text), now(), due))
        return WhenResult(true, learned, due)
    }

    // Resposta curta ("Claro, Carol!") + recibo embaixo do balão ("17:00 (daqui a 1 hora) · passar na farmácia")
    private fun setWhen(task: Task, parsed: ParseResult, result: WhenResult): String {
        if (!result.ok) return say("Hmm, ${formatWhen(result.due, now())} já passou. Pra quando eu deixo${about(task)}?")
        val due = result.due
        var whenText = if (parsed.relativeMs != null) "${formatWhen(due, now())} (daqui a ${formatDuration(parsed.relativeMs)})" else describe(task)
        if (result.learned) whenText += " (seu horário de costume)"
        else if (parsed.defaultTime) whenText += " (hora padrão; diga \"muda pra 14h\" pra trocar)"
        val detail = "$whenText · ${label(task)}${busyNote(task)}"
        val suggestion = suggestFor(task, parsed.relativeMs)
        return say(confirm(name) { pick(it) } + suggestion, null, detail)
    }

    private suspend fun done(t: Task?): List<String> {
        if (t == null) return listOf(whichOne(emptyList(), "", null))
        if (state.lastFiredId == t.id) state.lastFiredId = null
        val daily = t.daily
        if (daily != null) return dailyTaken(daily.key, daily.slot) // "Feito" no lembrete do remédio = tomei
        t.awaiting = null // para de insistir
        val link = t.dailyLink
        if (link != null) {
            // dose do remédio de TDAH: anota a dose desse horário e marca a próxima
            val due = t.due
            if (due != null && !due.isAfter(now())) t.due = nextOccurrence(t.repeat!!, due.hour, due.minute, now())
            scheduleTask(t)
            return dailyTaken(link)
        }
        val repeat = t.repeat
        if (repeat != null) {
            // para de insistir desta vez e já deixa a próxima vez agendada
            val due = t.due
            if (due != null && !due.isAfter(now())) t.due = nextOccurrence(repeat, due.hour, due.minute, now())
            scheduleTask(t)
            return listOf(say("Boa$comma! Próxima vez: ${describe(t)}.", null, "feito · ${label(t)}"))
        }
        log(HabitEvent.Done(taskKey(t.text), now()))
        t.done = true
        t.doneAt = now()
        reminders.cancel(t.id)
        if (t.text == TIMER) return listOf(say("Ok!"))
        return listOf(say(pick(listOf("Boa! Risquei da lista: ${lower(t.text)}.", "Perfeito, ${lower(t.text)} tá feito.", "Show! Marquei como feito: ${lower(t.text)}."))))
    }

    private suspend fun deleteTask(ref: String): List<String> {
        // "apaga isso", "apaga essa": se a última coisa que eu fiz foi guardar uma anotação, é ela
        val made = state.messages.asReversed().find { it.from == Sender.ME && it !== current && it.made != null }?.made
        if ((fold(ref).trim() has LAST_REF) && made?.note != null) {
            val note = state.notes.find { it.id == made.note }
            if (note != null) {
                state.notes.removeAll { it.id == note.id }
                return listOf(say("Pronto, esqueci: \"${note.text}\"."))
            }
        }
        val found = resolve(ref)
        if (found is Found.None) {
            // não é tarefa: talvez seja uma anotação ("apaga a nota 3", "apaga a 26", "esquece o código do portão")
            val n = numberRef(fold(ref).trim())
            val notes = if (n != null) state.notes.filter { it.id == n }
            else findNotes(ref.replace(Regex("^\\s*(a\\s+|o\\s+)?(nota|anotacao|anotação)?\\s*", RegexOption.IGNORE_CASE), ""))
            if (notes.size == 1) {
                state.notes.removeAll { it.id == notes[0].id }
                return listOf(say("Pronto, esqueci: \"${notes[0].text}\"."))
            }
        }
        if (found !is Found.One) return listOf(whichOne((found as? Found.Many)?.tasks ?: emptyList(), " pra eu apagar", WhichAction.DELETE))
        val t = found.task
        state.tasks.removeAll { it.id == t.id }
        if (pendingTaskId(state.pending) == t.id) state.pending = null
        if (state.lastFiredId == t.id) state.lastFiredId = null
        reminders.cancel(t.id)
        return listOf(say(pick(listOf("Tirei da lista: ${lower(t.text)}.", "Pronto, apaguei: ${lower(t.text)}."))))
    }

    private suspend fun snooze(taskId: Int?, rest: String): List<String> {
        val parsed = parseWhen(rest, now())
        val target: Found = when {
            taskId != null -> task(taskId)?.let { Found.One(it) } ?: Found.None
            parsed.task.isNotEmpty() && !onlyFiller(parsed.task) -> resolve(parsed.task)
            else -> resolve("")
        }
        if (target !is Found.One) return listOf(whichOne((target as? Found.Many)?.tasks ?: emptyList(), " e pra quando", null))
        return applySnooze(target.task, parsed)
    }

    // Mesma coisa que "adia", mas com a tarefa e a hora já resolvidas (usado quando uma tarefa está
    // esperando resposta e você só manda um tempo solto tipo "30 minutos": é pra ela, não um temporizador novo).
    private suspend fun applySnooze(t: Task, parsed: ParseResult): List<String> {
        val due = parsed.due ?: return listOf(say("Pra quando eu mudo${about(t)}? Pode ser \"daqui 30 min\", \"amanhã às 14h\"..."))
        t.awaiting = null
        val whenText = if (parsed.relativeMs != null) "${hhmm(due)} (daqui a ${formatDuration(parsed.relativeMs)})" else formatWhen(due, now())
        state.lastTaskId = t.id
        if (parsed.relativeMs != null) log(HabitEvent.Snoozed(taskKey(t.text), now(), Math.round(parsed.relativeMs / 60_000.0).toInt()))
        else if (!parsed.defaultTime) log(HabitEvent.Scheduled(taskKey(t.text), now(), due))
        if (t.repeat != null) {
            reminders.scheduleOnce(t, due, true)
            return listOf(say("Beleza$comma, te chamo de novo. A repetição continua igual.", null, "$whenText · ${label(t)}"))
        }
        t.due = due
        t.firedAt = null
        t.done = false
        scheduleTask(t)
        return listOf(say(pick(listOf("Beleza$comma, mudei!", "Tá bom$comma, te chamo depois.")), null, "$whenText · ${label(t)}"))
    }

    // Acha a tarefa pelo número, pelo nome, ou a última de que falamos
    private fun resolve(ref: String): Found {
        val r = fold(ref).replace(rx("^(?:a\\s+|o\\s+|de\\s+|da\\s+|do\\s+|tarefa\\s+|#)+"), "").trim()
        fun openOrNone(id: Int?): Found {
            val t = id?.let { task(it) }
            return if (t != null && !t.done) Found.One(t) else Found.None
        }
        if (r.isEmpty()) {
            val id = state.lastFiredId ?: state.lastTaskId
            return if (id != null && id != 0) openOrNone(id) else Found.None
        }
        // "essa última tarefa", "a última", "esse lembrete": a tarefa de que acabamos de falar
        if (r has LAST_REF) return openOrNone(state.lastTaskId ?: state.lastFiredId ?: -1)
        // o número vence: "mensagem 27", "a 27", "item 27", "número 27"
        val n = numberRef(r)
        if (n != null) return task(n)?.let { Found.One(it) } ?: Found.None
        val wanted = words(r).filter { it.length > 2 && it !in FILLER }
        val hits = open().filter { t -> wanted.isNotEmpty() && wanted.all { it in fold(t.text) } }
        return when {
            hits.size == 1 -> Found.One(hits[0])
            hits.isNotEmpty() -> Found.Many(hits)
            else -> Found.None
        }
    }

    private fun whichOne(candidates: List<Task>, verb: String, action: WhichAction?): String {
        val list = (candidates.ifEmpty { open() }).joinToString("\n") { line(it) }
        if (list.isEmpty()) return say("Não tenho nada anotado agora.")
        if (action != null) state.pending = Pending.Which(action) // a próxima mensagem responde
        return say("De qual você tá falando? Me diz o nome ou o número$verb:\n$list")
    }

    // ---------- aprendizado ----------
    // Sugestões a partir dos hábitos (uma por vez), como pergunta no fim da resposta
    private fun suggestFor(task: Task, relativeMs: Long?): String {
        val due = task.due
        if (task.repeat != null || due == null || task.daily != null) return "" // coisa diária já é perguntada todo dia
        val key = taskKey(task.text)
        val history = state.history
        val rec = recurrenceHabit(history, key, now())
        if (rec != null) {
            val next = nextOccurrence(rec.repeat, due.hour, due.minute, now())
            state.pending = Pending.Suggest(task.id, next, rec.repeat)
            return "\nPercebi que você anotou isso em ${rec.days} dias diferentes nas últimas duas semanas. Quer que eu deixe ${formatRepeat(rec.repeat, next)}?"
        }
        val sn = if (relativeMs != null) null else snoozeHabit(history, key, now())
        if (sn != null) {
            val later = due.plusMinutes(sn.delayMin.toLong())
            state.pending = Pending.Suggest(task.id, later)
            return "\nVocê costuma adiar isso uns ${sn.delayMin} minutos. Quer que eu já deixe pras ${hhmm(later)}?"
        }
        return ""
    }

    // Dia cheio: avisa a partir de 4 outras coisas no mesmo dia
    private fun busyNote(task: Task): String {
        val due = task.due
        if (due == null || task.repeat != null) return ""
        val day = due.toLocalDate()
        val others = open().count { it.id != task.id && it.due != null && it.repeat == null && it.due!!.toLocalDate() == day }
        return if (others >= 4) " · esse dia já tem $others outras coisas marcadas" else ""
    }

    private suspend fun applySuggestion(t: Task, s: Pending.Suggest): String {
        if (s.repeat != null) t.repeat = s.repeat
        if (s.due != null) t.due = s.due
        t.firedAt = null
        scheduleTask(t)
        return "Fechado! Agora é ${describe(t)}${about(t)}."
    }

    // Nome legível de uma chave aprendida: o texto da tarefa mais recente com essa chave
    private fun labelFor(key: String): String {
        val t = state.tasks.asReversed().find { taskKey(it.text) == key }
        return if (t != null) upper(lower(t.text)) else upper(key)
    }

    // Primeira mensagem do dia: lembra as tarefas sem hora anotadas em dias anteriores
    private fun dailyUndated(): List<String> {
        val today = dayKey(now().toLocalDate())
        if (state.lastUndatedDay == today) return emptyList()
        state.lastUndatedDay = today
        val tasks = open().filter { it.due == null && dayKey(it.createdAt.toLocalDate()) < today }
        if (tasks.isEmpty()) return emptyList()
        if (tasks.size == 1) {
            state.lastFiredId = tasks[0].id // "feito" ou "sim" fecha esta
            return listOf(say("Ah, antes que eu esqueça: ${lower(tasks[0].text)} ainda tá pendente. Já deu pra fazer?", listOf(ChatAction("Feito", "feito ${tasks[0].id}"))))
        }
        val lines = tasks.joinToString("\n") { line(it) }
        return listOf(say("Ah, antes que eu esqueça, isso ainda tá pendente:\n$lines\nQuando fizer, me fala \"feito\" e o nome ou o número."))
    }

    // ---------- "erro": entendi errado ----------
    // Volta tudo para como estava antes da sua mensagem anterior, tira a conversa errada da tela e anota o erro
    private suspend fun mistake(): List<String> {
        val u = state.undo
        if (u == null || u.index < 0 || u.index >= state.messages.size) {
            return listOf(say("Não tenho nada pra desfazer agora. Me fala de outro jeito o que você queria?"))
        }
        val did = state.messages.drop(u.index + 1)
            .filter { it.from == Sender.BOT && it !== current }
            .map { m -> m.detail?.let { "${m.text} [$it]" } ?: m.text }
        // as últimas ~10 mensagens antes do erro (até a sua mensagem errada, incluída), pra quem revisar
        // entender o contexto, não só a última troca
        val recentCount = 10
        val recent = state.messages.subList(maxOf(0, u.index - recentCount + 1), u.index + 1)
            .map { m -> "${if (m.from == Sender.ME) "você" else "Cisco"}: ${m.text}${m.detail?.let { " [$it]" } ?: ""}" }
        state.mistakes.add(Mistake(now(), u.said, did, recent))
        if (state.mistakes.size > 100) state.mistakes.subList(0, state.mistakes.size - 100).clear()
        // tarefas criadas por engano: cancela os avisos; as apagadas por engano voltam
        val before = u.tasks.map { it.id }.toSet()
        for (t in state.tasks.toList()) if (t.id !in before) reminders.cancel(t.id)
        state.tasks = u.tasks.toMutableList()
        state.notes = u.notes.toMutableList()
        state.dailyLog = u.dailyLog.toMutableList()
        state.lastTaskId = u.lastTaskId
        state.lastFiredId = u.lastFiredId
        state.learned = u.learned.toMutableList() // se o erro foi uma correção mal aprendida, ela sai
        state.pending = null
        state.messages.subList(u.index, state.messages.size).clear() // some a mensagem errada, a resposta e o "erro"
        state.undo = null
        // a próxima mensagem ensina o certo; se a frase errada já era uma tentativa de corrigir, vale a original
        state.correctionFor = u.correctionFor ?: u.said
        for (t in open()) scheduleTask(t)
        return listOf(say("Desculpa$comma! Desfiz o que eu tinha feito com \"${u.said}\". Como você queria dizer? Escreve de outro jeito que eu aprendo.", null, "anotei esse erro pra eu melhorar"))
    }

    // ---------- apagar mensagens ----------
    // "apagar última mensagem": tira o comando, a sua mensagem anterior, as respostas dela
    // e o que ela criou (tarefa ou anotação), como se não tivesse sido dita
    private suspend fun deleteLast(): List<String> {
        val msgs = state.messages
        if (current != null && msgs.lastOrNull() === current) msgs.removeAt(msgs.lastIndex)
        var i = msgs.size - 1
        while (i >= 0 && msgs[i].from != Sender.ME) i--
        if (i < 0) return emptyList()
        val made = msgs[i].made
        msgs.subList(i, msgs.size).clear()
        state.pending = null
        if (made?.note != null) state.notes.removeAll { it.id == made.note }
        if (made?.task != null) {
            state.tasks.removeAll { it.id == made.task }
            if (state.lastFiredId == made.task) state.lastFiredId = null
            reminders.cancel(made.task)
        }
        return emptyList()
    }

    // Segurar o dedo num balão: apaga só aquele balão (tarefas e anotações continuam)
    suspend fun deleteMessage(index: Int) = inQueue {
        if (index >= 0 && index < state.messages.size) {
            state.messages.removeAt(index)
            save()
        }
    }

    // Cópia da conversa para a tela ler sem esbarrar no que o Brain está mudando
    suspend fun snapshot(): List<ChatMessage> = inQueue { state.messages.map { it.copy() } }

    // "às 14h" logo depois de guardar sem hora: a anotação vira lembrete
    private suspend fun noteToTask(noteId: Int, parsed: ParseResult): List<String> {
        val note = state.notes.find { it.id == noteId }
            ?: return listOf(say("Hmm, não achei o que era pra ter hora. Me fala de novo com a hora?"))
        state.notes.removeAll { it.id == noteId }
        // a mensagem que tinha guardado deixa de dizer "guardado na memória"
        state.messages.find { it.made?.note == noteId }?.let {
            it.detail = null
            it.made = null
        }
        return newTask(parsed.copy(task = lower(note.text)), null)
    }

    private fun addNote(text: String): Note {
        val note = Note(state.nextId++, upper(text.trim()), now())
        state.notes.add(note)
        return note
    }

    // ---------- memória (anotações sem lembrete) ----------
    private fun saveNote(contentIn: String): String {
        var content = contentIn
        if (content.isEmpty()) content = previousMessage()
        if (content.isEmpty()) return say("O que você quer que eu guarde?")
        // a mensagem anterior tinha virado tarefa sem hora: vira anotação
        val twin = state.tasks.find { it.due == null && !it.done && fold(it.text) == fold(content) }
        if (twin != null) {
            state.tasks.removeAll { it.id == twin.id }
            if (pendingTaskId(state.pending) == twin.id) state.pending = null
        }
        // já estava guardado (mensagem sem hora vai sozinha para a memória): não repete
        if (state.notes.none { fold(it.text) == fold(content) }) addNote(content)
        return say(pick(listOf("Guardado: \"$content\". Quando quiser, é só me perguntar.", "Tá guardado: \"$content\". Se precisar, me pergunta que eu lembro.")))
    }

    // Última mensagem sua antes desta (para "guarde isso")
    private fun previousMessage(): String {
        val mine = state.messages.filter { it.from == Sender.ME }
        return if (mine.size >= 2) mine[mine.size - 2].text else ""
    }

    // Procura nas anotações pelas palavras da pergunta (a que tem mais palavras em comum vem primeiro)
    private fun findNotes(query: String): List<Note> {
        val notes = state.notes
        if (query has "^\\s*#?\\d+\\s*$") {
            val id = query.replace(rx("\\D"), "").toInt()
            return notes.filter { it.id == id }
        }
        val wanted = words(query).filter { it.length > 1 && it !in FILLER } // "wi-fi" vira "wi" e "fi"
        if (wanted.isEmpty()) return emptyList()
        return notes
            .map { n -> n to wanted.count { it in fold(n.text) } }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Note, Int>> { it.second }.thenByDescending { it.first.createdAt })
            .map { it.first }
    }

    private fun listNotes(notes: List<Note>, query: String): String {
        if (notes.isEmpty()) return "Não tenho nada guardado ainda. Quando quiser, me fala \"guarde na memória ...\"."
        fun whenOf(n: Note) = formatWhen(n.createdAt, now())
        if (notes.size == 1) return "Você me pediu pra guardar (${whenOf(notes[0])}): \"${notes[0].text}\"."
        val title = if (query.isNotEmpty()) "Achei isso guardado:" else "Isso é o que tenho guardado:"
        return "$title\n${notes.take(10).joinToString("\n") { "${it.id}. ${it.text} (${whenOf(it)})" }}"
    }

    // ---------- configuração guiada (permissões) ----------
    // A partir de "step", pula o que já está liberado ou não existe neste celular
    private suspend fun nextSetupStep(step: SetupStep): SetupStep {
        val info = system.info()
        for (i in SETUP_ORDER.indexOf(step) until SETUP_ORDER.size) {
            val s = SETUP_ORDER[i]
            if (s == SetupStep.NOTIFICATIONS && info.notificationsOk) continue
            if (s == SetupStep.BATTERY && info.batteryOk) continue
            if ((s == SetupStep.AUTOSTART || s == SetupStep.FLOATING || s == SetupStep.RECENTS) && !info.xiaomi) continue
            return s
        }
        return SetupStep.DONE
    }

    private fun setupMessage(step: SetupStep): String {
        val skip = ChatAction("Pular", "pular")
        return when (step) {
            SetupStep.NOTIFICATIONS -> say(
                "Primeiro: as notificações estão bloqueadas, e sem elas eu não consigo te avisar. Toque no botão e ligue as notificações do Cisco.",
                listOf(ChatAction("Abrir notificações", "abrir notificações"), ChatAction("Liguei", "liguei")),
            )
            SetupStep.BATTERY -> say(
                "Bateria: o celular economiza bateria fechando apps, e aí eu perco os avisos. Toque no botão e escolha \"Permitir\".",
                listOf(ChatAction("Liberar bateria", "liberar bateria"), skip),
            )
            SetupStep.AUTOSTART -> say(
                "Início automático: no Xiaomi isso deixa eu voltar a funcionar sozinho (por exemplo, depois que o celular reinicia). Toque no botão, ache o Cisco na lista e ligue.",
                listOf(ChatAction("Abrir início automático", "abrir início automático"), ChatAction("Liguei", "liguei"), skip),
            )
            SetupStep.FLOATING -> say(
                "Aviso no alto da tela: ligue \"Notificações flutuantes\" e \"Tela de bloqueio\", pra o aviso aparecer e vibrar mesmo com o celular bloqueado.",
                listOf(ChatAction("Abrir notificações", "abrir notificações"), ChatAction("Liguei", "liguei"), skip),
            )
            SetupStep.RECENTS -> say(
                "Última: abra a lista de apps recentes, segure o Cisco e toque no cadeado. Assim o sistema não me fecha quando limpar a memória.",
                listOf(ChatAction("Travei", "liguei"), skip),
            )
            SetupStep.DONE -> say(
                "Tudo pronto! Agora eu consigo te avisar mesmo com o app fechado. Quer testar? Eu mando um aviso daqui a 1 minuto.",
                listOf(ChatAction("Testar aviso", "teste")),
            )
        }
    }

    // Vai para a próxima etapa (ou fica na mesma, se ainda não foi liberada) e mostra a mensagem dela
    private suspend fun advanceSetup(from: SetupStep): List<String> {
        val step = nextSetupStep(from)
        state.setup = step
        return listOf(setupMessage(step))
    }

    private suspend fun startSetup(): List<String> {
        if (!system.info().native) return emptyList()
        val intro = say("Antes de começar, preciso de umas liberações no celular pra nunca perder um aviso. Vou te guiar, uma de cada vez.")
        return listOf(intro) + advanceSetup(SetupStep.NOTIFICATIONS)
    }

    // Ao voltar das configurações: se a etapa automática foi liberada, segue sozinho
    private suspend fun resumeSetup(): List<String> {
        val step = state.setup
        if (step != SetupStep.NOTIFICATIONS && step != SetupStep.BATTERY) return emptyList()
        val next = nextSetupStep(step)
        return if (next == step) emptyList() else advanceSetup(next)
    }

    // ---------- jarvis (cópia da memória) ----------
    private suspend fun connectJarvis(input: String): String {
        val example = "Me manda assim: conectar jarvis jarvis.tail1234.ts.net:8443 (o endereço aparece no fim do instalar.sh, no jarvis)."
        if (input.isBlank()) return "Qual o endereço do jarvis? $example"
        val url = normalizeUrl(input) ?: return "Esse endereço não parece certo. $example"
        val problem = remote.connect(url)
        if (problem != null) return "Não deu pra conectar: $problem."
        remote.push(state)
        remote.flush()
        val info = remote.info()
        if (info.lastError != null) return "Pareei com o jarvis, mas a primeira cópia não foi: ${info.lastError}. Eu tento de novo na próxima mudança."
        return "Conectei no jarvis! A partir de agora mando uma cópia da memória pra ele sempre que algo muda. Ele só lê; nada do jarvis muda o que está aqui."
    }

    private fun jarvisStatus(): String {
        val info = remote.info()
        val url = info.url ?: return "Não estou conectado ao jarvis. Pra conectar: rode \"sudo cisco-parear\" no jarvis e me mande \"conectar jarvis <endereço>\"."
        val last = info.lastPush?.let { "Última cópia: ${formatWhen(it, now())}." } ?: "Ainda não consegui mandar nenhuma cópia."
        val error = info.lastError?.let { "\nÚltimo problema: $it." } ?: ""
        return "Estou conectado ao jarvis ($url). $last$error"
    }

    // ---------- diagnóstico ----------
    // Compara o que deveria estar agendado com o que o Android realmente tem
    private suspend fun diagnosis(): String {
        val d = reminders.diagnose()
        if (!d.native) return "Estou no navegador do computador: aqui os avisos só funcionam com a página aberta. O diagnóstico vale no celular."
        val lines = mutableListOf("Diagnóstico dos avisos:")
        lines.add(if (d.notifications == "granted") "- Permissão de notificação: liberada." else "- Permissão de notificação: NÃO liberada (${d.notifications}). Libere em Configurações > Apps > Cisco > Notificações.")
        lines.add(if (d.exactAlarm == "granted" || d.exactAlarm == "não se aplica") "- Alarme na hora exata: liberado." else "- Alarme na hora exata: NÃO liberado (${d.exactAlarm}). Escreva \"permissões\".")
        lines.add(if (d.channel == "não existe") "- Canal de avisos: não existe ainda (feche e abra o app)." else "- Canal de avisos: ${d.channel} (5 = máxima).")
        val sys = system.info()
        if (sys.native) lines.add(if (sys.batteryOk) "- Economia de bateria: liberada." else "- Economia de bateria: NÃO liberada; o sistema pode me fechar e apagar os avisos. Escreva \"permissões\" que eu te guio.")
        val scheduled = d.pending.filter { !isNag(it.id) }.map { taskIdOf(it.id) }.toSet()
        val expected = open().filter { it.due != null && (it.repeat != null || it.due!!.isAfter(now())) }
        val missing = expected.filter { it.id !in scheduled }
        val firstDoseIds = checks().indices.map { FIRST_DOSE_ID + it }
        val firstDoseMissing = firstDoseIds.any { it !in scheduled }
        lines.add("- Lembretes com hora em aberto: ${expected.size + firstDoseIds.size} (inclui o aviso diário da 1ª dose do remédio). Agendados no Android: ${d.pending.count { it.id != TEST_ID && !isNag(it.id) }} (mais ${d.pending.count { isNag(it.id) }} avisos de insistência).")
        if (missing.isNotEmpty()) {
            lines.add("- Sumiram do Android: ${missing.joinToString(", ") { lower(it.text) }}. Isso costuma acontecer quando o sistema fecha o app à força. Já agendei de novo.")
            for (t in missing) scheduleTask(t)
        }
        if (firstDoseMissing) {
            lines.add("- O aviso diário da 1ª dose do remédio tinha sumido do Android. Já agendei de novo.")
            scheduleFirstDose()
        }
        if (missing.isEmpty() && !firstDoseMissing && (expected.isNotEmpty() || firstDoseIds.isNotEmpty())) lines.add("- Todos estão agendados certinho.")
        lines.addAll(
            listOf(
                "", "No Xiaomi, confira em Configurações > Apps > Gerenciar apps > Cisco:", "- \"Início automático\": ligado", "- \"Economia de bateria\": Sem restrições",
                "- Notificações > \"Notificações flutuantes\" e \"Tela de bloqueio\": ligados",
                "E não feche o Cisco arrastando ele na lista de apps recentes (ou trave ele lá com o cadeado).",
            ),
        )
        return lines.joinToString("\n")
    }

    // Manda o diagnóstico pro jarvis na hora (sem esperar o debounce de 5s do push normal), só se já
    // estiver conectado. O histórico (tarefas, dailyLog, mistakes) já vai junto, porque é tudo o mesmo
    // envio do estado inteiro — não precisa de nada novo no servidor.
    private suspend fun sendDiagnosisToJarvis(text: String): Boolean {
        if (remote.info().url == null) return false
        state.lastDiagnosis = Diagnosed(text, now())
        remote.push(state)
        remote.flush()
        return remote.info().lastError == null
    }

    // ---------- listas ----------
    private fun open(): List<Task> =
        state.tasks.filter { !it.done }.sortedWith(compareBy { it.due ?: LocalDateTime.MAX })

    private fun daysUntil(t: Task): Int? {
        val due = t.due ?: return null
        return ChronoUnit.DAYS.between(now().toLocalDate(), due.toLocalDate()).toInt()
    }

    private fun dueOn(offset: Int): List<Task> =
        open().filter { daysUntil(it) == offset || (offset == 0 && (daysUntil(it) ?: 1) < 0) }

    private fun list(scope: ListScope): String {
        when (scope) {
            ListScope.TOMORROW -> return listOrEmpty("Pra amanhã você tem:", dueOn(1), "Nada marcado pra amanhã.")
            ListScope.TODAY -> return listOrEmpty("Pra hoje você tem:", dueOn(0), "Nada marcado pra hoje.")
            ListScope.WEEK -> return listOrEmpty("Nos próximos 7 dias:", open().filter { (daysUntil(it) ?: 99) < 7 }, "Nada pros próximos 7 dias.")
            ListScope.ALL -> {}
        }
        val notes = state.notes
        if (notes.isEmpty()) return listOrEmpty("Isso é o que tenho anotado:", open(), "Não tem nada anotado. Me conta o que você precisa lembrar.")
        val tasks = listOrEmpty("Lembretes:", open(), "Nenhum lembrete com hora.")
        val recent = notes.takeLast(15).reversed()
        val more = if (notes.size > recent.size) "\n(e mais ${notes.size - recent.size}; escreva \"memória\" pra ver tudo)" else ""
        return "$tasks\n\nGuardado na memória:\n${recent.joinToString("\n") { "${it.id}. ${it.text}" }}$more"
    }

    private fun line(t: Task): String {
        val late = if (t.due != null && t.repeat == null && !t.due!!.isAfter(now())) ", atrasada" else ""
        return "${t.id}. ${t.text} (${describe(t)}$late)"
    }

    private fun listOrEmpty(title: String, tasks: List<Task>, empty: String): String =
        if (tasks.isNotEmpty()) "$title\n${tasks.joinToString("\n") { line(it) }}" else empty
}

private const val MAX_ROUTINES = 10

private val SETUP_ORDER = listOf(SetupStep.NOTIFICATIONS, SetupStep.BATTERY, SetupStep.AUTOSTART, SetupStep.FLOATING, SetupStep.RECENTS, SetupStep.DONE)
