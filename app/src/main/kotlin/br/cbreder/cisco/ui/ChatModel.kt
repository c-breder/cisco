package br.cbreder.cisco.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import br.cbreder.cisco.core.Brain
import br.cbreder.cisco.core.ChatMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Quantas mensagens do fim aparecem por padrão (tela limpa); o botão "Histórico" abre a conversa inteira
const val RECENT_COUNT = 3

// Ponte entre a tela e o Brain. A tela só lê `visible`; tudo que muda passa pelo Brain (que trabalha uma coisa de cada vez).
class ChatModel(private val brain: Brain, private val scope: CoroutineScope) {
    private var all by mutableStateOf<List<ChatMessage>>(emptyList())
    private var hidden by mutableIntStateOf(0) // mensagens do fim que ainda não aparecem (efeito de "digitando")

    var historyOpen by mutableStateOf(false)
        private set

    // (posição na conversa, mensagem): a posição é a que o Brain usa para apagar
    val visible: List<Pair<Int, ChatMessage>>
        get() {
            val upto = all.size - hidden
            val start = if (historyOpen) 0 else maxOf(0, upto - RECENT_COUNT)
            return (start until upto).map { it to all[it] }
        }

    suspend fun refresh(hide: Int = 0) {
        all = brain.snapshot()
        hidden = hide
    }

    fun toggleHistory() { historyOpen = !historyOpen }

    // Abrir (ou voltar para) o app: o Brain confere o que venceu e cumprimenta.
    // Várias mensagens de uma vez (apresentação) aparecem uma por uma.
    suspend fun open() {
        val replies = brain.start()
        var h = if (replies.size > 1) replies.size - 1 else 0
        while (h >= 0) {
            refresh(h)
            if (h > 0) delay(1200)
            h--
        }
    }

    fun send(text: String) {
        if (text.isBlank()) return
        scope.launch {
            brain.handle(text)
            refresh()
        }
    }

    fun delete(index: Int) {
        scope.launch {
            brain.deleteMessage(index)
            refresh()
        }
    }
}
