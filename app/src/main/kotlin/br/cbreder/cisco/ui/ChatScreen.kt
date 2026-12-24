package br.cbreder.cisco.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.cbreder.cisco.R
import br.cbreder.cisco.core.ChatMessage
import br.cbreder.cisco.core.Sender
import br.cbreder.cisco.core.hhmm

private val Shortcuts = listOf("Hoje" to "O que tenho hoje?", "Amanhã" to "O que tenho amanhã?", "Lista" to "Lista", "Ajuda" to "Ajuda")

@Composable
fun ChatScreen(model: ChatModel, onOpenTasks: () -> Unit) {
    var toDelete by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().background(CiscoColors.Bg).imePadding()) {
        TopBar(model.historyOpen, model::toggleHistory, onOpenTasks)
        Messages(model, Modifier.weight(1f), onHold = { toDelete = it })
        Shortcuts(model::send)
        Composer(model::send)
    }
    toDelete?.let { index ->
        ConfirmDelete(onConfirm = { model.delete(index); toDelete = null }, onDismiss = { toDelete = null })
    }
}

@Composable
private fun TopBar(historyOpen: Boolean, onToggle: () -> Unit, onOpenTasks: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(CiscoColors.Panel).statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(
            painterResource(R.drawable.avatar), contentDescription = null,
            modifier = Modifier.size(40.dp).clip(CircleShape).background(Color.White), contentScale = ContentScale.Crop,
        )
        Column(Modifier.weight(1f)) {
            Text("Cisco", color = CiscoColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("estagiário de plantão", color = CiscoColors.Muted, fontSize = 13.sp)
        }
        MoreMenu(historyOpen, onToggle, onOpenTasks)
    }
}

// Os três pontinhos: um só botão para o que não é a conversa (a página Tarefas e o histórico)
@Composable
private fun MoreMenu(historyOpen: Boolean, onToggleHistory: () -> Unit, onOpenTasks: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .semantics { contentDescription = "Mais opções" }
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { open = true },
            contentAlignment = Alignment.Center,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // o histórico aberto aparece nos pontinhos em azul (antes era a borda do círculo)
                repeat(3) { Box(Modifier.size(3.dp).clip(CircleShape).background(if (historyOpen) CiscoColors.AccentText else CiscoColors.Text)) }
            }
        }
        androidx.compose.material3.DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            containerColor = CiscoColors.BubbleBot,
            shape = RoundedCornerShape(CiscoShapes.Card),
        ) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text("Tarefas", color = CiscoColors.Text, fontSize = 16.sp) },
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { open = false; onOpenTasks() },
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(if (historyOpen) "Fechar histórico" else "Histórico", color = CiscoColors.Text, fontSize = 16.sp) },
                modifier = Modifier.heightIn(min = 48.dp),
                onClick = { open = false; onToggleHistory() },
            )
        }
    }
}

@Composable
internal fun Pill(
    label: String, border: Color, color: Color, minHeight: androidx.compose.ui.unit.Dp, fontSize: androidx.compose.ui.unit.TextUnit,
    background: Color = Color.Transparent, padding: PaddingValues = PaddingValues(horizontal = 12.dp), description: String? = null, onClick: () -> Unit,
) {
    Box(
        Modifier.heightIn(min = minHeight).clip(CircleShape).background(background).border(BorderStroke(1.dp, border), CircleShape)
            .semantics { if (description != null) contentDescription = description }
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(padding),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = color, fontSize = fontSize) }
}

@Composable
private fun Messages(model: ChatModel, modifier: Modifier, onHold: (Int) -> Unit) {
    val items = model.visible
    val list = rememberLazyListState()
    LaunchedEffect(items.size, items.lastOrNull()?.second?.text) {
        if (items.isNotEmpty()) list.scrollToItem(items.lastIndex)
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth().semantics { contentDescription = "Conversa com o Cisco" },
        state = list,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(items, key = { _, it -> it.first }) { _, (index, message) ->
            Bubble(message, onSend = model::send, onHold = { onHold(index) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bubble(message: ChatMessage, onSend: (String) -> Unit, onHold: () -> Unit) {
    val me = message.from == Sender.ME
    val haptic = LocalHapticFeedback.current
    val maxWidth = (LocalConfiguration.current.screenWidthDp * 0.85f).dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (me) Arrangement.End else Arrangement.Start) {
        Column(Modifier.widthIn(max = maxWidth), horizontalAlignment = if (me) Alignment.End else Alignment.Start) {
            val shape = RoundedCornerShape(
                topStart = CiscoShapes.Bubble, topEnd = CiscoShapes.Bubble,
                bottomStart = if (me) CiscoShapes.Bubble else CiscoShapes.BubbleTail,
                bottomEnd = if (me) CiscoShapes.BubbleTail else CiscoShapes.Bubble,
            )
            // segurar o dedo no balão apaga só ele (sem abrir a seleção de texto)
            Text(
                message.text,
                color = if (me) Color.White else CiscoColors.Text, fontSize = 16.sp, lineHeight = 23.sp,
                modifier = Modifier.clip(shape).background(if (me) CiscoColors.BubbleMe else CiscoColors.BubbleBot)
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onHold() }) }
                    .padding(horizontal = 13.dp, vertical = 9.dp),
            )
            // recibo: o que ele entendeu ("17:00 (daqui a 1 hora) · passar na farmácia")
            message.detail?.let { Text(it, color = CiscoColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 3.dp)) }
            Text(hhmm(message.ts), color = CiscoColors.Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp))
            // botões da mensagem: tocar = escrever o comando
            val actions = message.actions.orEmpty()
            if (actions.isNotEmpty()) {
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    actions.forEach { a ->
                        Pill(a.label, CiscoColors.Accent, CiscoColors.AccentText, 40.dp, 16.sp, padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) { onSend(a.say) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Shortcuts(onSend: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Shortcuts.forEach { (label, say) ->
            Pill(label, CiscoColors.Border, CiscoColors.Text, 40.dp, 16.sp, background = CiscoColors.Panel, padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) { onSend(say) }
        }
    }
}

@Composable
private fun Composer(onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    fun submit() { val t = text; text = ""; onSend(t) }
    Row(
        Modifier.fillMaxWidth().background(CiscoColors.Panel).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicTextField(
            value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f),
            textStyle = TextStyle(color = CiscoColors.Text, fontSize = 16.sp), cursorBrush = SolidColor(CiscoColors.Accent),
            maxLines = 5,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { submit() }),
            decorationBox = { inner ->
                Box(
                    Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(CiscoShapes.Composer)).background(CiscoColors.BubbleBot)
                        .border(1.dp, CiscoColors.Border, RoundedCornerShape(CiscoShapes.Composer)).padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) Text("Ex.: me lembra de pagar a luz amanhã às 9h", color = CiscoColors.Muted, fontSize = 16.sp)
                    inner()
                }
            },
        )
        Box(
            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(CiscoShapes.Composer)).background(CiscoColors.BubbleMe)
                .clickable { submit() }.padding(horizontal = 18.dp).semantics { contentDescription = "Enviar" },
            contentAlignment = Alignment.Center,
        ) { Text("Enviar", color = Color.White, fontSize = 16.sp) }
    }
}

@Composable
private fun ConfirmDelete(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.clip(RoundedCornerShape(CiscoShapes.Bubble)).background(CiscoColors.Panel).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Apagar esta mensagem?", color = CiscoColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("As tarefas e o que está guardado na memória continuam.", color = CiscoColors.Muted, fontSize = 16.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Pill("Cancelar", CiscoColors.Border, CiscoColors.Text, 44.dp, 16.sp, padding = PaddingValues(horizontal = 16.dp), onClick = onDismiss)
                Pill("Apagar", CiscoColors.BubbleMe, Color.White, 44.dp, 16.sp, background = CiscoColors.BubbleMe, padding = PaddingValues(horizontal = 16.dp), onClick = onConfirm)
            }
        }
    }
}
