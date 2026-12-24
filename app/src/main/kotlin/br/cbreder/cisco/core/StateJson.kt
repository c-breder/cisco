package br.cbreder.cisco.core

// Memória em JSON, no MESMO formato do app web (localStorage "estagiario.v1"): datas em ISO UTC, mesmos nomes de campo.
// Por isso o arquivo do app antigo pode ser importado como está, e o jarvis continua lendo a cópia sem mudanças.

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

class StateJson(private val zone: ZoneId = ZoneId.systemDefault()) {
    private val iso = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    private fun out(d: LocalDateTime): String = iso.format(d.atZone(zone).toInstant())
    private fun inn(s: String): LocalDateTime = LocalDateTime.ofInstant(Instant.parse(s), zone)

    private fun JSONObject.str(k: String): String? = if (isNull(k) || !has(k)) null else getString(k)
    private fun JSONObject.int(k: String): Int? = if (isNull(k) || !has(k)) null else getInt(k)
    private fun JSONObject.date(k: String): LocalDateTime? = str(k)?.let { inn(it) }
    private fun JSONObject.put2(k: String, v: Any?): JSONObject = if (v != null) put(k, v) else this

    // ---------- escrever ----------
    fun toJson(s: State): String = toObject(s).toString()

    fun toObject(s: State): JSONObject = JSONObject().apply {
        put("version", 1)
        put("tasks", JSONArray(s.tasks.map { task(it) }))
        put("messages", JSONArray(s.messages.map { message(it) }))
        put("nextId", s.nextId)
        put("pending", s.pending?.let { pending(it) } ?: JSONObject.NULL)
        put("lastFiredId", s.lastFiredId ?: JSONObject.NULL)
        put2("lastTaskId", s.lastTaskId)
        put("history", JSONArray(s.history.map { habit(it) }))
        put("onboarded", s.onboarded)
        put2("userName", s.userName)
        put("nameAsked", s.nameAsked)
        put2("setup", s.setup?.name?.lowercase())
        put("notes", JSONArray(s.notes.map { JSONObject().put("id", it.id).put("text", it.text).put("createdAt", out(it.createdAt)) }))
        put2("lastUndatedDay", s.lastUndatedDay)
        put2("lastSeenAt", s.lastSeenAt?.let { out(it) })
        put("dailyLog", JSONArray(s.dailyLog.map { entry(it) }))
        put2("undo", s.undo?.let { undo(it) })
        put("mistakes", JSONArray(s.mistakes.map { m -> JSONObject().put("at", out(m.at)).put("said", m.said).put("did", JSONArray(m.did)).put("recent", JSONArray(m.recent)) }))
        put("learned", JSONArray(s.learned.map { learned(it) }))
        put2("correctionFor", s.correctionFor)
        put("dailyConfigs", JSONArray(s.dailyConfigs.map { JSONObject().put("task", it.task).put("doses", it.doses).put("firstHour", it.firstHour).put("firstMinute", it.firstMinute).put2("intervalHours", it.intervalHours).put2("key", it.key) }))
        put("dailyAsked", s.dailyAsked)
        put("cleanup20261117", s.cleanup20261117)
        put2("lastDiagnosis", s.lastDiagnosis?.let { JSONObject().put("text", it.text).put("at", out(it.at)) })
    }

    private fun repeat(r: Repeat?): Any = when (r) {
        null -> JSONObject.NULL
        Repeat.Daily -> JSONObject().put("kind", "daily")
        is Repeat.Weekly -> JSONObject().put("kind", "weekly").put("weekday", r.weekday)
    }

    private fun task(t: Task) = JSONObject().apply {
        put("id", t.id); put("text", t.text)
        put("due", t.due?.let { out(it) } ?: JSONObject.NULL)
        put("repeat", repeat(t.repeat))
        put("done", t.done); put("createdAt", out(t.createdAt))
        put2("firedAt", t.firedAt?.let { out(it) }); put2("doneAt", t.doneAt?.let { out(it) })
        put2("alerts", t.alerts?.let { JSONObject().put("first", it.first).put("nags", JSONArray(it.nags)) })
        put2("daily", t.daily?.let { JSONObject().put("key", it.key).put("slot", it.slot) })
        put2("awaiting", t.awaiting?.let { out(it) }); put2("dailyLink", t.dailyLink)
    }

    private fun message(m: ChatMessage) = JSONObject().apply {
        put("from", if (m.from == Sender.ME) "me" else "bot"); put("text", m.text); put("ts", out(m.ts))
        m.actions?.let { a -> put("actions", JSONArray(a.map { JSONObject().put("label", it.label).put("say", it.say) })) }
        put2("detail", m.detail)
        m.made?.let { made -> put("made", JSONObject().put2("task", made.task).put2("note", made.note)) }
    }

    private fun pending(p: Pending): JSONObject = when (p) {
        is Pending.AskWhen -> JSONObject().put("kind", "ask_when").put("taskId", p.taskId).apply { if (p.soft) put("soft", true) }
        Pending.AskName -> JSONObject().put("kind", "ask_name")
        is Pending.Suggest -> JSONObject().put("kind", "suggest").put("taskId", p.taskId).put2("due", p.due?.let { out(it) }).put2("repeat", p.repeat?.let { repeat(it) })
        is Pending.Daily -> JSONObject().put("kind", "daily").put("key", p.key).put("slot", p.slot)
        is Pending.NoteWhen -> JSONObject().put("kind", "note_when").put("noteId", p.noteId)
        is Pending.LinkDaily -> JSONObject().put("kind", "link_daily").put("taskId", p.taskId).put("key", p.key)
        is Pending.Which -> JSONObject().put("kind", "which").put("action", if (p.action == WhichAction.DELETE) "delete" else "done")
        is Pending.ConfirmLearn -> JSONObject().put("kind", "confirm_learn").put("wrong", p.wrong).put("right", p.right)
        is Pending.DailySetup -> JSONObject().put("kind", "daily_setup").put("step", p.step.name.lowercase()).put2("task", p.task).put("doses", p.doses).put("hour", p.hour).put("minute", p.minute)
    }

    private fun habit(e: HabitEvent) = when (e) {
        is HabitEvent.Created -> JSONObject().put("kind", "created").put("key", e.key).put("at", out(e.at))
        is HabitEvent.Scheduled -> JSONObject().put("kind", "scheduled").put("key", e.key).put("at", out(e.at)).put("due", out(e.due))
        is HabitEvent.Snoozed -> JSONObject().put("kind", "snoozed").put("key", e.key).put("at", out(e.at)).put("delayMin", e.delayMin)
        is HabitEvent.Done -> JSONObject().put("kind", "done").put("key", e.key).put("at", out(e.at))
    }

    private fun entry(e: DailyEntry) = JSONObject().put("key", e.key).put("slot", e.slot).put("at", out(e.at)).put(
        "answer", when (e.answer) { DailyAnswer.TAKEN -> "taken"; DailyAnswer.NOT -> "not"; DailyAnswer.SKIPPED -> "skipped" },
    )

    private fun learned(l: Learned) = JSONObject().put("key", l.key).put("right", l.right).put("example", l.example).put("at", out(l.at))

    private fun undo(u: UndoPoint) = JSONObject().apply {
        put("index", u.index); put("said", u.said)
        put("tasks", JSONArray(u.tasks.map { task(it) }))
        put("notes", JSONArray(u.notes.map { JSONObject().put("id", it.id).put("text", it.text).put("createdAt", out(it.createdAt)) }))
        put("dailyLog", JSONArray(u.dailyLog.map { entry(it) }))
        put("lastTaskId", u.lastTaskId ?: JSONObject.NULL)
        put("lastFiredId", u.lastFiredId ?: JSONObject.NULL)
        put("learned", JSONArray(u.learned.map { learned(it) }))
        put("correctionFor", u.correctionFor ?: JSONObject.NULL)
    }

    // ---------- ler ----------
    // Aceita o estado puro (localStorage do app web) ou a cópia que o jarvis guarda ({"sentAt": ..., "state": {...}})
    fun fromJson(text: String): State {
        val o = JSONObject(text)
        return fromObject(if (!o.has("tasks") && o.optJSONObject("state") != null) o.getJSONObject("state") else o)
    }

    private inline fun <T> JSONObject.list(k: String, f: (JSONObject) -> T): MutableList<T> {
        val a = optJSONArray(k) ?: return mutableListOf()
        return MutableList(a.length()) { f(a.getJSONObject(it)) }
    }

    fun fromObject(o: JSONObject): State = State().also { s ->
        s.tasks = o.list("tasks") { task(it) }
        s.messages = o.list("messages") { message(it) }
        s.nextId = o.optInt("nextId", 1)
        s.pending = o.optJSONObject("pending")?.let { pending(it) }
        s.lastFiredId = o.int("lastFiredId")
        s.lastTaskId = o.int("lastTaskId")
        s.history = o.list("history") { habit(it) }
        s.onboarded = o.optBoolean("onboarded", false)
        s.userName = o.str("userName")
        s.nameAsked = o.optBoolean("nameAsked", false)
        s.setup = o.str("setup")?.let { SetupStep.valueOf(it.uppercase()) }
        s.notes = o.list("notes") { Note(it.getInt("id"), it.getString("text"), inn(it.getString("createdAt"))) }
        s.lastUndatedDay = o.str("lastUndatedDay")
        s.lastSeenAt = o.date("lastSeenAt")
        s.dailyLog = o.list("dailyLog") { entry(it) }
        s.undo = o.optJSONObject("undo")?.let { undo(it) }
        s.mistakes = o.list("mistakes") { m ->
            Mistake(inn(m.getString("at")), m.getString("said"), strings(m.optJSONArray("did")), strings(m.optJSONArray("recent")))
        }
        s.learned = o.list("learned") { learned(it) }
        s.correctionFor = o.str("correctionFor")
        s.dailyConfigs = (o.optJSONArray("dailyConfigs")?.let { a -> (0 until a.length()).map { i -> a.getJSONObject(i) } } ?: emptyList())
            .map { DailyConfig(it.getString("task"), it.getInt("doses"), it.getInt("firstHour"), it.optInt("firstMinute", 0), if (it.has("intervalHours") && !it.isNull("intervalHours")) it.getInt("intervalHours") else null, it.str("key")) }.toMutableList()
        s.dailyAsked = o.optBoolean("dailyAsked", false)
        s.cleanup20261117 = o.optBoolean("cleanup20261117", false)
        s.lastDiagnosis = o.optJSONObject("lastDiagnosis")?.let { Diagnosed(it.getString("text"), inn(it.getString("at"))) }
    }

    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else List(a.length()) { a.getString(it) }

    private fun repeat(o: JSONObject?): Repeat? = when (o?.optString("kind")) {
        "daily" -> Repeat.Daily
        "weekly" -> Repeat.Weekly(o.getInt("weekday"))
        else -> null
    }

    private fun task(o: JSONObject) = Task(
        id = o.getInt("id"), text = o.getString("text"), due = o.date("due"), repeat = repeat(o.optJSONObject("repeat")),
        done = o.optBoolean("done", false), createdAt = inn(o.getString("createdAt")),
        firedAt = o.date("firedAt"), doneAt = o.date("doneAt"),
        alerts = o.optJSONObject("alerts")?.let { TaskAlerts(it.getString("first"), strings(it.optJSONArray("nags"))) },
        daily = o.optJSONObject("daily")?.let { DailyRef(it.getString("key"), it.getString("slot")) },
        awaiting = o.date("awaiting"), dailyLink = o.str("dailyLink"),
    )

    private fun message(o: JSONObject) = ChatMessage(
        from = if (o.getString("from") == "me") Sender.ME else Sender.BOT, text = o.getString("text"), ts = inn(o.getString("ts")),
        actions = o.optJSONArray("actions")?.let { a -> List(a.length()) { ChatAction(a.getJSONObject(it).getString("label"), a.getJSONObject(it).getString("say")) } },
        detail = o.str("detail"),
        made = o.optJSONObject("made")?.let { Made(it.int("task"), it.int("note")) },
    )

    private fun pending(o: JSONObject): Pending? = when (o.optString("kind")) {
        "ask_when" -> Pending.AskWhen(o.getInt("taskId"), o.optBoolean("soft", false))
        "ask_name" -> Pending.AskName
        "suggest" -> Pending.Suggest(o.getInt("taskId"), o.date("due"), repeat(o.optJSONObject("repeat")))
        "daily" -> Pending.Daily(o.getString("key"), o.getString("slot"))
        "note_when" -> Pending.NoteWhen(o.getInt("noteId"))
        "link_daily" -> Pending.LinkDaily(o.getInt("taskId"), o.getString("key"))
        "which" -> Pending.Which(if (o.getString("action") == "delete") WhichAction.DELETE else WhichAction.DONE)
        "confirm_learn" -> Pending.ConfirmLearn(o.getString("wrong"), o.getString("right"))
        "daily_setup" -> Pending.DailySetup(DailyStep.valueOf(o.getString("step").uppercase()), o.str("task"), o.optInt("doses", 1), o.optInt("hour", 0), o.optInt("minute", 0))
        else -> null
    }

    private fun habit(o: JSONObject): HabitEvent = when (o.getString("kind")) {
        "scheduled" -> HabitEvent.Scheduled(o.getString("key"), inn(o.getString("at")), inn(o.getString("due")))
        "snoozed" -> HabitEvent.Snoozed(o.getString("key"), inn(o.getString("at")), o.getInt("delayMin"))
        "done" -> HabitEvent.Done(o.getString("key"), inn(o.getString("at")))
        else -> HabitEvent.Created(o.getString("key"), inn(o.getString("at")))
    }

    private fun entry(o: JSONObject) = DailyEntry(
        o.getString("key"), o.getString("slot"),
        when (o.getString("answer")) { "taken" -> DailyAnswer.TAKEN; "skipped" -> DailyAnswer.SKIPPED; else -> DailyAnswer.NOT },
        inn(o.getString("at")),
    )

    private fun learned(o: JSONObject) = Learned(o.getString("key"), o.getString("right"), o.getString("example"), inn(o.getString("at")))

    private fun undo(o: JSONObject) = UndoPoint(
        index = o.getInt("index"), said = o.getString("said"),
        tasks = o.list("tasks") { task(it) }, notes = o.list("notes") { Note(it.getInt("id"), it.getString("text"), inn(it.getString("createdAt"))) },
        dailyLog = o.list("dailyLog") { entry(it) }, lastTaskId = o.int("lastTaskId"), lastFiredId = o.int("lastFiredId"),
        learned = o.list("learned") { learned(it) }, correctionFor = o.str("correctionFor"),
    )
}
