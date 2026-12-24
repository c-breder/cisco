package br.cbreder.cisco

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import br.cbreder.cisco.android.ReminderEvents
import br.cbreder.cisco.core.NotificationAction
import br.cbreder.cisco.ui.ChatModel
import br.cbreder.cisco.ui.ChatScreen
import br.cbreder.cisco.ui.TasksModel
import br.cbreder.cisco.ui.TasksScreen
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val app get() = CiscoApp.from(this)
    private lateinit var model: ChatModel
    private lateinit var tasks: TasksModel
    private var onTasksPage by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bg = Color.parseColor("#0A1628")
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(bg), navigationBarStyle = SystemBarStyle.dark(bg))
        model = ChatModel(app.brain, scope)
        tasks = TasksModel(app.brain, scope)
        setContent {
            if (onTasksPage) {
                BackHandler { closeTasks() }
                TasksScreen(tasks, onBack = { closeTasks() })
            } else {
                ChatScreen(model, onOpenTasks = { tasks.refresh(); onTasksPage = true })
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    // Ao abrir ou voltar para o app: confere o que venceu enquanto ele estava fechado
    override fun onStart() {
        super.onStart()
        scope.launch {
            model.open()
            handleAction(intent)
        }
    }

    // Volta para a conversa já com o que mudou na página (apagar, feito...) refletido nas mensagens
    private fun closeTasks() {
        onTasksPage = false
        scope.launch { model.refresh() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        scope.launch { handleAction(intent) }
    }

    // Botões da notificação: o Brain faz o mesmo que "feito 3" / "adia 3 10 min" escritos na conversa
    private suspend fun handleAction(intent: Intent) {
        val taskId = intent.getIntExtra(EXTRA_TASK, 0)
        val action = when (intent.getStringExtra(EXTRA_ACTION)) {
            "done" -> NotificationAction.DONE
            "snooze" -> NotificationAction.SNOOZE
            else -> return
        }
        intent.removeExtra(EXTRA_ACTION)
        if (taskId != 0) {
            app.brain.onAction(taskId, action)
            model.refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        // app na frente: o aviso que tocou também entra na conversa
        ReminderEvents.onFired = { id, nag ->
            scope.launch {
                app.brain.onFired(id, nag)
                model.refresh()
                if (onTasksPage) tasks.refresh()
            }
        }
    }

    override fun onPause() {
        ReminderEvents.onFired = null
        super.onPause()
    }

    // Saindo do app: manda a cópia já, antes que o sistema feche ele
    override fun onStop() {
        scope.launch { app.remote.flush() }
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TASK = "taskId"
        const val EXTRA_ACTION = "action"
    }
}
