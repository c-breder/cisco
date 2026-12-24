package br.cbreder.cisco.core

// "Intenção": o que a mensagem quer, sem executar nada. Quem preenche é Rules.kt (regras);
// na fase 3 o cérebro no jarvis devolve o mesmo formato. Port de src/intent.ts.

enum class ListScope { TODAY, TOMORROW, WEEK, ALL }

sealed interface Intent {
    // conversa
    data object Help : Intent
    data object Onboarding : Intent
    data object WhoAmI : Intent
    data object Thanks : Intent
    data class Greet(val hello: String) : Intent
    data class NameSet(val name: String) : Intent // "" = prefere sem nome

    // tarefas
    data class TaskNew(val `when`: ParseResult) : Intent
    data class TaskWhen(val taskId: Int, val `when`: ParseResult) : Intent // resposta a "quando?"
    data class TaskKeepUndated(val taskId: Int) : Intent // "só anota"
    data class TaskDone(val ref: String) : Intent // "" = a última de que falamos
    data object TaskDoneLastFired : Intent // "sim" logo depois de um lembrete
    data class TaskDelete(val ref: String) : Intent
    data class TaskSnooze(val taskId: Int?, val rest: String) : Intent // rest: "pra amanhã às 14h", "10 min"
    data class ListTasks(val scope: ListScope) : Intent

    // coisas diárias (remédio): key = qual delas (Daily.kt)
    data class DailyTaken(val key: String, val rest: String? = null) : Intent // rest: quando tomou; sem = agora
    data class DailyNotTaken(val key: String) : Intent
    data class DailySkip(val key: String) : Intent // não vou tomar essa dose hoje: não insiste, libera a próxima
    data class DailyRemind(val key: String, val rest: String) : Intent // rest: "em 10 minutos"
    data class DailyLink(val taskId: Int, val key: String) : Intent // "sim, é o remédio de TDAH"
    data class DailyUnlink(val taskId: Int) : Intent // "não"

    // memória (anotações sem lembrete)
    data class NoteSave(val content: String) : Intent // "" = a mensagem anterior
    data object NoteList : Intent
    data class NoteWhen(val noteId: Int, val `when`: ParseResult) : Intent // "às 14h" logo depois de guardar sem hora
    data class NoteRecall(val query: String) : Intent

    // aprendizado
    data object HabitsShow : Intent
    data object HabitsForget : Intent
    data object CorrectionsForget : Intent
    data class CorrectionsForgetOne(val n: Int) : Intent
    data object LearnConfirm : Intent // depois de "erro": sim, era isso mesmo
    data object LearnCancel : Intent // depois de "erro": não, isso era outro assunto
    data object SuggestAccept : Intent
    data object SuggestReject : Intent

    // celular e avisos
    data object Diagnose : Intent
    data object Test : Intent
    data object SetupStart : Intent
    data object SetupBattery : Intent
    data object SetupAutostart : Intent
    data object SetupNotifications : Intent
    data object SetupNext : Intent
    data object SetupExactAlarm : Intent

    // jarvis (cópia da memória)
    data class RemoteConnect(val url: String) : Intent // "" = não disse o endereço
    data object RemoteStatus : Intent
    data object RemotePairHelp : Intent // "cisco-parear" escrito no Cisco: explica que é no jarvis
    data object RemoteDisconnect : Intent

    data object ChatDeleteLast : Intent // "apagar última mensagem": desfaz a última conversa
    data object Mistake : Intent // "erro": entendeu errado; desfaz e anota o erro
    data class NumberAlone(val n: Int) : Intent // só um número, sem pergunta em aberto
    data object ChatClearAsk : Intent
    data object ChatClearConfirm : Intent
    data object ChatClearCancel : Intent

    // resetar tudo (tarefas, anotações, correções, doses), mantendo os hábitos aprendidos
    data object ResetAsk : Intent
    data object ResetConfirm : Intent
    data object ResetCancel : Intent

    // rotinas de todo dia: ver, refazer do zero ou acrescentar mais uma
    data object DailyRoutines : Intent
    data class DailySetupStart(val replace: Boolean) : Intent

    // resetar só o dia de hoje: doses respondidas e avisos de dose (o resto das tarefas fica)
    data object ResetDay : Intent

    // apagar a memória toda: tarefas, anotações, aprendizado, doses e conversa (mantém seu nome e a configuração)
    data object WipeAsk : Intent
    data object WipeConfirm : Intent
    data object WipeCancel : Intent

    // não entendi
    data object QuestionUnknown : Intent // pergunta que não sei responder
    data object Unknown : Intent
}
