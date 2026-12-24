package br.cbreder.cisco.core

// Interpretador por regras: lê a mensagem e diz o que ela quer (Intent). Não muda nada; quem executa é o Brain.
// A ordem dos testes importa: comandos primeiro, depois respostas a perguntas em aberto, por último tarefa nova.
// Port de src/interpret/rules.ts.

import java.time.LocalDateTime

// O último lembrete que tocou (para "tomei", "passei"...)
data class FiredTask(val text: String, val daily: Boolean)

class RulesContext(
    val now: LocalDateTime,
    val pending: Pending? = null,
    val setup: SetupStep? = null,
    val previousBotActions: List<String> = emptyList(), // botões da mensagem do Cisco logo antes desta
    val lastFiredId: Int? = null,
    val lastFiredTask: FiredTask? = null,
    val noteMatches: (String) -> Int = { 0 }, // quantas anotações combinam com a pergunta
    val daily: List<DailyCheck> = emptyList(), // rotinas de todo dia configuradas
)

// Palavras que podem sobrar numa resposta de hora: "tem hora sim, 14:16", "coloca pra 15h"
val FILLER: Set<String> = (
    "sim nao tem hora horario e eh pode ser coloca coloque poe bota marca para pra as a o ok entao na verdade quis dizer isso mas ah ai lembra me de essa esse"
    ).split(" ").toSet()

fun words(text: String): List<String> = fold(text).split(rx("[^a-z0-9]+")).filter { it.isNotEmpty() }
fun onlyFiller(text: String): Boolean = words(text).all { it in FILLER }

private const val NOTE_VERB = """(?:guard(?:e|a)|salv(?:e|a)|memoriz(?:e|a)|anot(?:e|a)\s+na\s+memoria|guardar\s+na\s+memoria)"""
private const val NOTE_WHERE = """(?:\s+(?:isso|isto))?(?:\s+(?:na|em)\s+(?:sua\s+|tua\s+|a\s+)?memoria)?"""

fun interpret(text: String, ctx: RulesContext): Intent {
    // f: sem acentos e sem pontuação no fim; fold() mantém as posições, então dá para cortar o texto original
    val f = fold(text).replace(rx("[?!.]+$"), "").trim()
    val tail = { part: String -> text.substring(f.length - part.length) } // o mesmo trecho, com acentos
    val pending = ctx.pending
    var m: MatchResult?

    // resposta a uma sugestão ("quer que eu deixe todo dia?")
    if (pending is Pending.Suggest) {
        if (f has """^(sim|pode|pode ser|quero|claro|ok|beleza|bora|isso|fechado|s)\b""") return Intent.SuggestAccept
        if (f has """^(nao|n|deixa|deixa assim|melhor nao|agora nao)\b""") return Intent.SuggestReject
    }

    // "erro": o Cisco entendeu errado a mensagem anterior
    if (f has """^(erro|errou|errado|ta errado|esta errado|nao foi isso|nao era isso|voce errou|entendeu errado|nao e isso)$""") return Intent.Mistake

    // resposta a "De qual você tá falando?": o número ou o nome (curto) diz qual
    if (pending is Pending.Which) {
        val short = f.split(rx("\\s+")).size <= 5 && parseWhen(text, ctx.now).due == null
        if ((f has """^(?:a|o|n|no|numero|item|tarefa|#)?\s*\d+$""") || short) {
            return if (pending.action == WhichAction.DELETE) Intent.TaskDelete(text) else Intent.TaskDone(text)
        }
    }
    // só um número: nunca vira anotação
    f.matchOf("""^#?(\d{1,4})$""")?.let { return Intent.NumberAlone(it.groupValues[1].toInt()) }

    // resposta a "Esse é o remédio de TDAH da manhã?" (só se essa foi a última mensagem do Cisco)
    if (pending is Pending.LinkDaily && "não, é outro" in ctx.previousBotActions) {
        if (f has """^(sim|s|isso|e sim|eh|e o|e esse|sim e|claro|exato)\b""") return Intent.DailyLink(pending.taskId, pending.key)
        if (f has """^(nao|n|outro|e outro)\b""") return Intent.DailyUnlink(pending.taskId)
    }

    // resposta a "era isso que você quis dizer, ou é outro assunto?" (depois de "erro")
    if (pending is Pending.ConfirmLearn) {
        if (f == "sim, aprende" || (f has """^(sim|s|isso|e sim|claro|exato|pode)\b""")) return Intent.LearnConfirm
        if (f == "nao, deixa" || (f has """^(nao|n|deixa|outro assunto|e outro)\b""")) return Intent.LearnCancel
    }

    // por que os avisos não chegam
    if (
        (f has """^(diagnostico|diagnosticar|verifica(r)? (os )?avisos)""") ||
        (f has """^(por ?que|pq|porq)\s+(voce\s+)?nao\s+(me\s+)?(avisou|notificou|lembrou|chegou|tocou|apareceu)""") ||
        (f has """^(voce\s+)?nao\s+(me\s+)?(avisou|notificou|lembrou)""") ||
        (f has """^(o\s+|os\s+)?(aviso|notificac|lembrete)\w*\s+nao\s+(chegou|chegam|chega|apareceu|aparece|tocou)""") ||
        (f has """^nao\s+(chegou|chegaram|recebi|apareceu|tocou)\s+(o\s+|os\s+|a\s+|as\s+|nenhum\s+|nenhuma\s+)?(aviso|notificac|lembrete)""")
    ) return Intent.Diagnose
    if (f has """^(teste|testar|testa)( (o |um )?(aviso|notificacao|lembrete))?$""") return Intent.Test

    // jarvis: "conectar jarvis jarvis.tail1234.ts.net:8443", "jarvis", "desconectar jarvis"
    f.matchOf("""^(?:conecta|conectar|conecte|ligar|liga)\s+(?:ao\s+|no\s+|com\s+o\s+|o\s+)?jarvis\b\s*(.*)$""")?.let {
        val rest = it.groupValues[1]
        return Intent.RemoteConnect(if (rest.isNotEmpty()) tail(rest) else "")
    }
    // escreveu aqui o comando que é do jarvis
    if (f has """^(sudo\s+)?cisco[\s-]?parear$|^parear(\s+(o\s+|com\s+o\s+)?jarvis)?$""") return Intent.RemotePairHelp
    if (f has """^(?:desconecta|desconectar|desconecte|desliga|desligar)\s+(?:do\s+|o\s+)?jarvis$""") return Intent.RemoteDisconnect
    if (f has """^(jarvis|status do jarvis|e o jarvis|copia|copia da memoria|backup)$""") return Intent.RemoteStatus

    // apagar a última mensagem (antes de "apaga ..." de tarefa)
    if (f has """^(apaga|apagar|apague|deleta|deletar|exclui|excluir|remove|remover)\s+(a\s+|essa\s+|minha\s+|a\s+minha\s+)?(ultima\s+mensagem|mensagem\s+anterior|ultima)$""")
        return Intent.ChatDeleteLast

    // limpar a conversa
    val askedToClear = "confirmar limpar conversa" in ctx.previousBotActions
    if (f == "confirmar limpar conversa" || (askedToClear && (f has """^(sim|pode|pode limpar|limpa|ok|isso|s)$"""))) return Intent.ChatClearConfirm
    if (f == "nao limpar" || (askedToClear && (f has """^(nao|n|deixa|melhor nao)$"""))) return Intent.ChatClearCancel
    if (f has """^(limpa|limpar|limpe|apaga|apagar|apague|zera|zerar)\s+(a\s+|essa\s+|esta\s+|nossa\s+|toda a\s+)?(conversa|chat|tela|mensagens|historico da conversa)\b""")
        return Intent.ChatClearAsk

    // resetar tudo: tarefas, anotações, correções e doses de hoje (mantém os hábitos aprendidos)
    val askedToReset = "confirmar resetar cisco" in ctx.previousBotActions
    if (f == "confirmar resetar cisco" || (askedToReset && (f has """^(sim|pode|pode resetar|ok|isso|s)$"""))) return Intent.ResetConfirm
    if (f == "nao resetar" || (askedToReset && (f has """^(nao|n|deixa|melhor nao)$"""))) return Intent.ResetCancel
    if (f has """^(resetar?|reinicia(r)?)\s+(o\s+)?cisco$|^comecar\s+do\s+zero$""") return Intent.ResetAsk

    // rotinas de todo dia (remédio, água...): ver, refazer ou acrescentar
    if (f has """^(minhas\s+)?(rotinas?(\s+diarias?)?|tarefas\s+diarias|coisas\s+de\s+todo\s+dia)$""") return Intent.DailyRoutines
    if (f has """^(refazer|refaz|reconfigurar|configurar|trocar|mudar)\s+(a\s+|as\s+|minha\s+|minhas\s+)?(rotinas?(\s+diarias?)?|tarefas\s+diarias)$""") return Intent.DailySetupStart(true)
    if (f has """^(adicionar|adiciona|acrescentar|nova|novo|outra|outro|mais\s+uma)\s+(rotina(\s+diaria)?|tarefa\s+diaria)$""") return Intent.DailySetupStart(false)

    // resetar o dia: zera as doses de hoje e pergunta de novo (sem confirmação, não apaga nada além de hoje)
    if (f has """^(resetar?|zerar?|reinicia(r)?|limpar?)\s+(o\s+)?(dia|hoje)$|^comecar\s+(o\s+)?(dia|hoje)\s+(do zero|de novo)$|^comecar\s+(do zero|de novo)\s+(o\s+)?(dia|hoje)$""") return Intent.ResetDay

    // apagar a memória toda (pede confirmação)
    val askedToWipe = "confirmar apagar memoria" in ctx.previousBotActions
    if (f == "confirmar apagar memoria" || (askedToWipe && (f has """^(sim|pode|pode apagar|ok|isso|s)$"""))) return Intent.WipeConfirm
    if (f == "nao apagar memoria" || (askedToWipe && (f has """^(nao|n|deixa|melhor nao)$"""))) return Intent.WipeCancel
    if (f has """^(resetar?|zerar?|apagar?|apague|limpar?|limpe|esquecer?|esqueca)\s+(toda\s+a\s+|a\s+|minha\s+|toda\s+)?memoria(\s+toda|\s+inteira)?$|^(esquecer?|esqueca|apagar?|apague)\s+tudo$""") return Intent.WipeAsk

    // o que ele aprendeu
    if (f has """^(o que (voce )?aprendeu|meus habitos|o que voce sabe de mim)""") return Intent.HabitsShow
    f.matchOf("""^(esquece|esqueca|apaga|apague|limpa)\s+a\s+correc[ao]o\s+(\d+)$""")?.let { return Intent.CorrectionsForgetOne(it.groupValues[2].toInt()) }
    if (f has """^(esquece|esqueca|apaga|apague|limpa)\s+(as\s+|todas\s+as\s+|minhas\s+)?correc""") return Intent.CorrectionsForget
    if (f has """^(esquece o que (voce )?aprendeu|apaga (o )?(meu )?historico|apaga o que (voce )?aprendeu|esquece meus habitos)""") return Intent.HabitsForget

    if (f has """^(como (te )?usa|tutorial|apresenta|pra que (voce )?serve|para que (voce )?serve|como (voce )?funciona|o que voce faz)""") return Intent.Onboarding
    if (f has """^(ajuda|help|socorro|comandos)""") return Intent.Help
    if (f has """^(quem (e|eh) voce|qual (e )?(o )?seu nome|como (voce )?se chama)""") return Intent.WhoAmI
    if (f has """^(obrigad|valeu|brigad)""") return Intent.Thanks

    // configuração guiada
    if (f has """^(permiss|configura|liberar permiss|liberacoes)""") return Intent.SetupStart
    if (f has """^liberar bateria""") return Intent.SetupBattery
    if (f has """^abrir inicio automatico""") return Intent.SetupAutostart
    if (f has """^abrir notificacoes""") return Intent.SetupNotifications
    if (ctx.setup != null && ctx.setup != SetupStep.DONE && (f has """^(liguei|travei|pular|pula|pronto liguei|ja liguei)$""")) return Intent.SetupNext
    if (f has """^alarme exato""") return Intent.SetupExactAlarm

    // seu nome: resposta à pergunta, ou "me chama de X" / "meu nome é X" a qualquer hora
    val noTime = parseWhen(text, ctx.now).due == null
    if (pending is Pending.AskName) {
        if (f has """^(nao quero|prefiro nao|pula|pular|sem nome|tanto faz|nenhum)""") return Intent.NameSet("")
        val name = nameFrom(text)
        // "comprar pão" (verbo + mais palavras) é tarefa, não nome; "Ester" sozinho é nome
        val looksLikeTask = text.trim().split(rx("\\s+")).size > 1 && splitTask(text).verb != null
        if (name != null && noTime && !looksLikeTask && !(f has """^(oi|ola|bom dia|boa tarde|boa noite)$""")) return Intent.NameSet(name)
    }
    if ((f has """^(pode\s+)?(me\s+)?cham(a|e|ar)\s+de\s+|^meu\s+nome\s+(e|eh)\s+""") && noTime) {
        nameFrom(text)?.let { return Intent.NameSet(it) }
    }

    if ((f has """^(oi|ola|bom dia|boa tarde|boa noite|e ai)\b""") && !(f has """\d""")) {
        val hello = when {
            f has "^bom dia" -> "Bom dia"
            f has "^boa tarde" -> "Boa tarde"
            f has "^boa noite" -> "Boa noite"
            else -> "Oi"
        }
        return Intent.Greet(hello)
    }

    // memória: guardar ("guarde na memória X", "X, guarde", "guarde isso")
    val save = f matchOf """^(?:so\s+)?$NOTE_VERB$NOTE_WHERE(?:\s+que)?[\s:,-]*(.*)$"""
    if (save != null) {
        val content = cleanNote(tail(save.groupValues[1]))
        // "guarda a roupa amanhã às 10h" é tarefa (tem hora e não fala em memória)
        if (!(content.isNotEmpty() && !(f has "memoria") && parseWhen(content, ctx.now).due != null)) return Intent.NoteSave(content)
    } else {
        val after = f matchOf """^(.*?)[\s,.;:-]+(?:so\s+)?$NOTE_VERB$NOTE_WHERE$"""
        if (after != null) {
            val before = after.groupValues[1]
            val verbPart = f.substring(before.length).replace(rx("^[\\s,.;:-]+"), "")
            if ((f has "memoria") || (verbPart has """^(?:so\s+)?guard""")) return Intent.NoteSave(cleanNote(text.substring(0, before.length)))
        }
    }
    // memória: lembrar
    if (f has """^(memoria|minha memoria|minhas notas|notas|anotacoes|o que (voce )?guardou|o que (eu )?(te )?(pedi pra guardar|guardei)|o que tem (na|em) (sua )?memoria)$""")
        return Intent.NoteList
    val asksQuestion = (f has """^(voce|se)\s""") || (text has """\?\s*$""")
    val ask = f.matchOf("""^o que (?:voce )?(?:sabe|lembra|guardou|tem guardado)\s+(?:sobre|de|do|da|dos|das|a respeito d[eoa]s?)\s+(.+)$""")
        ?: f.matchOf("""^o que (?:eu )?(?:te )?(?:falei|disse|contei|guardei|pedi pra guardar)\s+(?:sobre|de|do|da|dos|das)\s+(.+)$""")
        ?: (if (asksQuestion) f else "").matchOf("""^(?:voce\s+)?(?:se\s+)?lembra\s+(?:de|do|da|dos|das|que|quando|sobre|o que)\s+(.+)$""")
    if (ask != null) {
        val query = tail(ask.groupValues[1]).replace(rx("\\?+\\s*$"), "")
        if (ctx.noteMatches(query) > 0 || (f has "^(voce|se|o que voce)") || (text has """\?\s*$""")) return Intent.NoteRecall(query)
    }

    // listas
    if ((f has """^(o que (eu )?tenho|lista|minhas tarefas|tarefas|lembretes|agenda|pendencias|pendente|mostra|mostrar)""") || (f has """^(e )?(hoje|amanha)$""")) {
        val scope = when {
            f has "amanha" -> ListScope.TOMORROW
            f has "hoje" -> ListScope.TODAY
            f has "semana" -> ListScope.WEEK
            else -> ListScope.ALL
        }
        return Intent.ListTasks(scope)
    }

    // "tomei", "já passei", "liguei pra Ana" logo depois do lembrete de uma tarefa = feito.
    // Vem antes do remédio de TDAH, a não ser que a última pergunta tenha sido a dele.
    val fired = ctx.lastFiredTask
    val hasFired = (ctx.lastFiredId ?: 0) != 0
    val dailyJustAsked = pending is Pending.Daily &&
        ctx.previousBotActions.any { a -> ctx.daily.any { c -> fold(a).startsWith("${fold(c.verb)} ") } }
    if (hasFired && fired != null && !fired.daily && !dailyJustAsked && saidDone(f, fired.text)) return Intent.TaskDoneLastFired

    // coisas diárias: botões "Tomei" / "Não tomei" / "Me lembre em 10 minutos", ou escrito
    dailyIntent(f, tail, ctx)?.let { return it }

    // "sim" / "já" logo depois de um lembrete = feito
    if (hasFired && (f has """^(sim|ja|ja fiz|fiz sim|sim ja fiz|sim fiz|ja sim)$""")) return Intent.TaskDoneLastFired
    m = f matchOf """^(?:ja\s+)?(feito|fiz|feita|conclui|concluido|concluida|pronto|terminei)\b\s*(.*)$"""
    if (m != null) return Intent.TaskDone(tail(m.groupValues[2]))
    m = f matchOf """^(apaga|apagar|apague|cancela|cancelar|cancele|remove|remover|esquece|deleta|tira|retira|retirar|elimina|eliminar)\b\s*(.*)$"""
    if (m != null) return Intent.TaskDelete(tail(m.groupValues[2]))
    // adiar: um número seguido de unidade ("adia 30 min") é tempo, não o número da tarefa
    m = f matchOf """^(adia|adiar|adie|muda|mudar|remarca|remarcar|altera|alterar|lembra de novo|me lembra de novo|lembra mais tarde)\b\s*(?:a\s+|o\s+)?(\d+\b(?!\s*(?:min|seg|s\b|h|hora|hr|dia)))?\s*(.*)$"""
    if (m != null) return Intent.TaskSnooze(m.groupValues[2].toIntOrNull(), tail(m.groupValues[3]))

    // acabou de guardar sem hora e agora mandou só a hora: vira lembrete
    if (pending is Pending.NoteWhen) {
        val w = parseWhen(text, ctx.now)
        if (w.due != null && (w.task.isEmpty() || onlyFiller(w.task))) return Intent.NoteWhen(pending.noteId, w)
    }

    // resposta à pergunta "quando?"
    if (pending is Pending.AskWhen) {
        if (f has """^(so anota|sem data|sem hora|sem lembrete|nao precisa|deixa sem|nenhum|nao)\b""") return Intent.TaskKeepUndated(pending.taskId)
        val w = parseWhen(text, ctx.now)
        if (w.due != null && (w.task.isEmpty() || onlyFiller(w.task))) return Intent.TaskWhen(pending.taskId, w)
    }

    // tarefa nova (ou não entendi)
    val w = parseWhen(text, ctx.now)
    if (w.task.isEmpty() && w.relativeMs != null) return Intent.TaskNew(w) // só o tempo: temporizador
    if (w.due == null && (text has """\?\s*$""") &&
        (fold(text) has """^(por ?que|pq|porq|o que|como|cade|voce|vc|quando|onde|quem|qual|quais|sera|tem como|e ai)\b""")
    ) return Intent.QuestionUnknown
    if (w.task.isEmpty() || onlyFiller(w.task)) return Intent.Unknown
    return Intent.TaskNew(w)
}

// "tomei", "ainda não tomei", "me lembra em 10 min" (logo depois da pergunta)
// ou com o nome: "tomei o remédio de TDAH" (vale a qualquer hora; é o que os botões escrevem)
private fun dailyIntent(f: String, tail: (String) -> String, ctx: RulesContext): Intent? {
    val pending = ctx.pending
    val asked = if (pending is Pending.Daily) pending.key else null
    for (check in ctx.daily) {
        val verb = fold(check.verb)
        val infinitive = fold(check.task.split(" ")[0]) // "tomar"
        val name = fold(check.name)
        val last = name.split(" ").last() // "tdah"
        // depois de "tomei": "o remédio" já basta; em "me lembra de ..." precisa do "TDAH" ("comprar remédio" é outra coisa).
        // "dose"/"essa dose" também conta: é natural falar assim da coisa diária sem repetir o nome todo
        fun named(rest: String) = name in rest || last in rest || name.split(" ")[0] in rest || "dose" in rest
        val key = check.key
        var m: MatchResult?
        // "tomei", "tomei o remédio às 14h", "tomei há 2 horas" ("tomei banho" não)
        m = f matchOf """^(?:ja\s+)?$verb\b(.*)$"""
        if (m != null && (named(m.groupValues[1]) || onlyFiller(m.groupValues[1]) || takenAt(m.groupValues[1], ctx.now) != null))
            return Intent.DailyTaken(key, m.groupValues[1])
        m = f matchOf """^(?:ainda\s+)?nao\s+$verb\b(.*)$"""
        if (m != null && (named(m.groupValues[1]) || asked == key)) return Intent.DailyNotTaken(key)
        // "não vou tomar o remédio de TDAH hoje" / "não vou tomar hoje": pula essa dose de propósito
        m = f matchOf """^nao\s+vou\s+$infinitive\b(.*)$"""
        if (m != null && (named(m.groupValues[1]) || asked == key)) return Intent.DailySkip(key)
        m = f matchOf """^(?:me\s+)?lembr[ae](?:\s+me)?\s+(?:d[oae]\s+|o\s+)?(.*)$"""
        if (m != null) {
            val rest = m.groupValues[1]
            val at = rest.indexOf(last)
            if (at >= 0) return Intent.DailyRemind(key, tail(rest.substring(at + last.length)))
            if (asked == key && parseWhen(rest, ctx.now).relativeMs != null) return Intent.DailyRemind(key, tail(rest))
        }
        // "sim" / "não" soltos só valem se a última mensagem foi a pergunta (pode ter um "Já fez?" de outra tarefa no meio)
        val lastWasQuestion = ctx.previousBotActions.any { fold(it) == "$verb $name" }
        if (asked == key && lastWasQuestion) {
            if (f has """^(sim|ja|s|ja sim|sim ja)$""") return Intent.DailyTaken(key)
            if (f has """^(nao|n|ainda nao|nao ainda)$""") return Intent.DailyNotTaken(key)
        }
    }
    return null
}

// Pretérito na primeira pessoa do verbo da tarefa: tomar -> tomei, beber -> bebi, fazer -> fiz
private val IRREGULAR_I = mapOf(
    "fazer" to "fiz", "ir" to "fui", "por" to "pus", "ter" to "tive", "ver" to "vi", "dar" to "dei", "estar" to "estive",
    "trazer" to "trouxe", "dizer" to "disse", "poder" to "pude", "querer" to "quis", "ler" to "li", "vir" to "vim",
    "sair" to "sai", "ser" to "fui",
)

fun firstPersonPast(verb: String): String? {
    val v = fold(verb)
    IRREGULAR_I[v]?.let { return it }
    return when {
        v.endsWith("car") -> v.dropLast(3) + "quei" // buscar -> busquei
        v.endsWith("gar") -> v.dropLast(3) + "guei" // pagar -> paguei
        v.endsWith("ar") -> v.dropLast(2) + "ei"
        v.endsWith("er") || v.endsWith("ir") -> v.dropLast(2) + "i"
        else -> null
    }
}

// A mensagem diz que fez a tarefa? "tomei", "já tomei o remédio", "sim, tomei" (só palavras da tarefa ou de enchimento)
private fun saidDone(f: String, taskText: String): Boolean {
    val taskWords = words(taskText)
    val past = taskWords.firstOrNull()?.let { firstPersonPast(it) }
    val said = words(f).filter { it != "sim" && it != "ja" }
    val first = said.firstOrNull() ?: return false
    // tarefa sem verbo ("Remédio", "Reunião"): qualquer verbo no passado ("tomei", "fui", "fiz") serve
    val anyPast = past == null && (first.endsWith("ei") || first in IRREGULAR_I.values)
    if (first != past && !anyPast) return false
    return said.drop(1).all { it in FILLER || it in taskWords }
}

private fun cleanNote(s: String): String =
    s.replace(rx("^[\\s:,.;-]+|[\\s:,.;-]+$"), "").replace(Regex("^que\\s+", RegexOption.IGNORE_CASE), "")
