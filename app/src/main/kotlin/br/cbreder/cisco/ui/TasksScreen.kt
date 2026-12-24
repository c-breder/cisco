package br.cbreder.cisco.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import br.cbreder.cisco.core.RoutineRow
import br.cbreder.cisco.core.TaskGroup
import br.cbreder.cisco.core.TaskRow
import br.cbreder.cisco.core.joinTimes
import kotlinx.coroutines.delay

private val Pad = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

@Composable
fun TasksScreen(model: TasksModel, onBack: () -> Unit) {
    var editTask by remember { mutableStateOf<TaskRow?>(null) }
    var editRoutine by remember { mutableStateOf<RoutineRow?>(null) }
    var newRoutine by remember { mutableStateOf(false) }
    val overview = model.overview

    Box(Modifier.fillMaxSize().background(CiscoColors.Bg)) {
        Column(Modifier.fillMaxSize()) {
            TopBar(onBack)
            if (overview == null) return@Column
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "h-rotinas") {
                    SectionHeader("Tarefas de todo dia", overview.routines.size, action = "+ Tarefa de todo dia") { newRoutine = true }
                }
                if (overview.routines.isEmpty()) {
                    item(key = "e-rotinas") { Empty("Nenhuma ainda. Toque em \"+ Tarefa de todo dia\" para criar uma (remédio, água...).") }
                }
                items(overview.routines, key = { "r-" + it.key }) { r ->
                    RoutineCard(r, onEdit = { editRoutine = r }, onDelete = { model.deleteRoutine(r.key) })
                }
                item(key = "h-lembretes") { Spacer(Modifier.height(8.dp)); SectionHeader("Lembretes", overview.tasks.size) }
                if (overview.tasks.isEmpty()) {
                    item(key = "e-lembretes") { Empty("Nenhum lembrete. Escreva na conversa, por exemplo: me lembra de pagar a luz amanhã às 9h.") }
                }
                TaskGroup.entries.forEach { group ->
                    val rows = overview.tasks.filter { it.group == group }
                    if (rows.isNotEmpty()) {
                        item(key = "g-" + group.name) { GroupHeader(group, rows.size) }
                        items(rows, key = { "t-" + it.id }) { t ->
                            TaskCard(t, onDone = { model.finish(t.id) }, onEdit = { editTask = t }, onDelete = { model.deleteTask(t.id) })
                        }
                    }
                }
            }
        }
        model.undo?.let { offer ->
            LaunchedEffect(offer) { delay(10_000); model.dismissUndo(offer) }
            UndoBar(offer.message, onUndo = model::undoDelete, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }

    editTask?.let { t ->
        EditTaskDialog(t, onCancel = { editTask = null }, onSave = { text, whenText, report ->
            model.saveTask(t.id, text, whenText) { error -> if (error == null) editTask = null else report(error) }
        })
    }
    if (newRoutine || editRoutine != null) {
        val r = editRoutine
        RoutineDialog(r, onCancel = { newRoutine = false; editRoutine = null }, onSave = { name, doses, first, interval, report ->
            model.saveRoutine(r?.key, name, doses, first, interval) { error -> if (error == null) { newRoutine = false; editRoutine = null } else report(error) }
        })
    }
}

@Composable
private fun TopBar(onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(CiscoColors.Panel).statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Pill("← Conversa", CiscoColors.Border, CiscoColors.Text, 44.dp, 16.sp, padding = Pad, description = "Voltar para a conversa", onClick = onBack)
        Text("Tarefas", color = CiscoColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
    }
}

@Composable
private fun SectionHeader(title: String, count: Int, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("$title · $count", color = CiscoColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
        if (action != null) Pill(action, CiscoColors.Accent, CiscoColors.AccentText, 44.dp, 16.sp, padding = Pad, onClick = onAction)
    }
}

@Composable
private fun GroupHeader(group: TaskGroup, count: Int) {
    val color = if (group == TaskGroup.OVERDUE) CiscoColors.Warn else CiscoColors.AccentText
    Text("${group.title} · $count", color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp).semantics { heading() })
}

@Composable
private fun Empty(text: String) {
    Text(text, color = CiscoColors.Muted, fontSize = 16.sp, lineHeight = 23.sp)
}

private val CardShape = RoundedCornerShape(CiscoShapes.Card)

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(CiscoColors.Panel).border(1.dp, CiscoColors.Border, CardShape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoutineCard(r: RoutineRow, onEdit: () -> Unit, onDelete: () -> Unit) {
    val c = r.config
    val title = c.task.replaceFirstChar { it.uppercase() }
    Card {
        Text(title, color = CiscoColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(
            (if (c.doses == 1) "Uma vez por dia" else "${c.doses} vezes por dia") + ": " + joinTimes(r.times) +
                (c.intervalHours?.let { " (de $it em $it horas)" } ?: ""),
            color = CiscoColors.Text, fontSize = 16.sp, lineHeight = 23.sp,
        )
        if (r.lastCut) Text("A última passaria das 21h e não é marcada.", color = CiscoColors.Muted, fontSize = 14.sp)
        Text("Hoje: ${r.takenToday} de ${c.doses}", color = CiscoColors.Muted, fontSize = 14.sp)
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Editar", CiscoColors.Accent, CiscoColors.AccentText, 44.dp, 16.sp, padding = Pad, description = "Editar $title", onClick = onEdit)
            Pill("Excluir", CiscoColors.Border, CiscoColors.Text, 44.dp, 16.sp, padding = Pad, description = "Excluir $title", onClick = onDelete)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskCard(t: TaskRow, onDone: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val title = if (t.timer) "Temporizador" else t.text
    Card {
        Text(title, color = CiscoColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            t.whenText.replaceFirstChar { it.uppercase() },
            color = if (t.group == TaskGroup.OVERDUE) CiscoColors.Warn else CiscoColors.Muted, fontSize = 16.sp,
        )
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Feito", CiscoColors.Accent, CiscoColors.AccentText, 44.dp, 16.sp, padding = Pad, description = "Marcar como feito: $title", onClick = onDone)
            if (!t.timer) Pill("Editar", CiscoColors.Border, CiscoColors.Text, 44.dp, 16.sp, padding = Pad, description = "Editar $title", onClick = onEdit)
            Pill("Excluir", CiscoColors.Border, CiscoColors.Text, 44.dp, 16.sp, padding = Pad, description = "Excluir $title", onClick = onDelete)
        }
    }
}

@Composable
private fun UndoBar(message: String, onUndo: () -> Unit, modifier: Modifier) {
    Row(
        modifier.navigationBarsPadding().padding(12.dp).fillMaxWidth().clip(CardShape).background(CiscoColors.BubbleBot)
            .border(1.dp, CiscoColors.Border, CardShape).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(message, color = CiscoColors.Text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Pill("Desfazer", CiscoColors.Accent, CiscoColors.AccentText, 44.dp, 16.sp, padding = Pad, onClick = onUndo)
    }
}

// ---------- diálogos de edição ----------

@Composable
private fun EditTaskDialog(t: TaskRow, onCancel: () -> Unit, onSave: (String, String, (String) -> Unit) -> Unit) {
    var text by remember { mutableStateOf(t.text) }
    var whenText by remember { mutableStateOf(t.whenInput) }
    var error by remember { mutableStateOf<String?>(null) }
    FormDialog("Editar lembrete", error, onCancel, onSave = { error = null; onSave(text, whenText) { error = it } }) {
        Field("O que é", text, { text = it })
        Field("Quando", whenText, { whenText = it }, hint = "Ex.: amanhã às 9h, daqui a 2 horas, todo dia às 8h. Vazio = sem hora.")
    }
}

@Composable
private fun RoutineDialog(r: RoutineRow?, onCancel: () -> Unit, onSave: (String, String, String, String, (String) -> Unit) -> Unit) {
    val c = r?.config
    var name by remember { mutableStateOf(c?.task ?: "") }
    var doses by remember { mutableStateOf(c?.doses?.toString() ?: "") }
    var first by remember { mutableStateOf(c?.let { "%d:%02d".format(it.firstHour, it.firstMinute) } ?: "") }
    var interval by remember { mutableStateOf(c?.intervalHours?.toString() ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    FormDialog(if (r == null) "Nova tarefa de todo dia" else "Editar tarefa de todo dia", error, onCancel, onSave = { error = null; onSave(name, doses, first, interval) { error = it } }) {
        Field("O que é", name, { name = it }, hint = "Escreva como um verbo: tomar remédio de TDAH, beber água.")
        Field("Quantas vezes por dia", doses, { doses = it })
        Field("Hora do primeiro aviso", first, { first = it }, hint = "Ex.: 8h, 8:30, 9 da noite.")
        Field("De quantas em quantas horas", interval, { interval = it }, hint = "Só vale se for mais de uma vez por dia.")
    }
}

@Composable
private fun FormDialog(title: String, error: String?, onCancel: () -> Unit, onSave: () -> Unit, fields: @Composable () -> Unit) {
    Dialog(onDismissRequest = onCancel) {
        Column(
            Modifier.fillMaxWidth().imePadding().clip(RoundedCornerShape(CiscoShapes.Bubble)).background(CiscoColors.Panel).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, color = CiscoColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            fields()
            if (error != null) Text(error, color = CiscoColors.Warn, fontSize = 16.sp, lineHeight = 23.sp, modifier = Modifier.semantics { contentDescription = "Erro: $error" })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Pill("Cancelar", CiscoColors.Border, CiscoColors.Text, 44.dp, 16.sp, padding = PaddingValues(horizontal = 16.dp), onClick = onCancel)
                Pill("Salvar", CiscoColors.BubbleMe, Color.White, 44.dp, 16.sp, background = CiscoColors.BubbleMe, padding = PaddingValues(horizontal = 16.dp), onClick = onSave)
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, hint: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = CiscoColors.Muted, fontSize = 14.sp)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = CiscoColors.Text, fontSize = 16.sp), cursorBrush = SolidColor(CiscoColors.Accent),
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(CiscoShapes.Card)).background(CiscoColors.BubbleBot)
                        .border(BorderStroke(1.dp, CiscoColors.Border), RoundedCornerShape(CiscoShapes.Card)).padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) { inner() }
            },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
        if (hint != null) Text(hint, color = CiscoColors.Muted, fontSize = 14.sp, lineHeight = 20.sp)
    }
}
