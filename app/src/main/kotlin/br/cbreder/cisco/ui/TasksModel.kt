package br.cbreder.cisco.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import br.cbreder.cisco.core.Brain
import br.cbreder.cisco.core.Overview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// Ponte entre a página "Tarefas" e o Brain. Apagar nunca pede confirmação: oferece "Desfazer" por alguns segundos.
class TasksModel(private val brain: Brain, private val scope: CoroutineScope) {
    class UndoOffer(val message: String, val restore: suspend () -> Unit)

    var overview by mutableStateOf<Overview?>(null)
        private set
    var undo by mutableStateOf<UndoOffer?>(null)
        private set

    fun refresh() { scope.launch { overview = brain.overview() } }

    fun finish(id: Int) {
        scope.launch {
            brain.finishTask(id)
            overview = brain.overview()
        }
    }

    fun deleteTask(id: Int) {
        scope.launch {
            val removed = brain.removeTask(id)
            if (removed != null) undo = UndoOffer("Lembrete apagado") { brain.restoreTask(removed) }
            overview = brain.overview()
        }
    }

    fun deleteRoutine(key: String) {
        scope.launch {
            val removed = brain.removeRoutine(key)
            if (removed != null) undo = UndoOffer("Tarefa de todo dia apagada") { brain.restoreRoutine(removed.first, removed.second) }
            overview = brain.overview()
        }
    }

    fun undoDelete() {
        val offer = undo ?: return
        undo = null
        scope.launch {
            offer.restore()
            overview = brain.overview()
        }
    }

    fun dismissUndo(offer: UndoOffer) { if (undo === offer) undo = null }

    // `done` recebe o erro de preenchimento (para mostrar no diálogo) ou null se salvou
    fun saveTask(id: Int, text: String, whenText: String, done: (String?) -> Unit) {
        scope.launch {
            val error = brain.editTask(id, text, whenText)
            if (error == null) overview = brain.overview()
            done(error)
        }
    }

    fun saveRoutine(oldKey: String?, name: String, doses: String, first: String, interval: String, done: (String?) -> Unit) {
        scope.launch {
            val error = brain.saveRoutine(oldKey, name, doses, first, interval)
            if (error == null) overview = brain.overview()
            done(error)
        }
    }
}
