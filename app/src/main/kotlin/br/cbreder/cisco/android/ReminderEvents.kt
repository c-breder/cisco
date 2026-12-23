package br.cbreder.cisco.android

// Ponte entre os receptores de alarme e a tela aberta: enquanto o app está na frente, o aviso que tocou
// também entra na conversa (como o "localNotificationReceived" do app web). Com o app fechado, nada acontece aqui.
object ReminderEvents {
    @Volatile var onFired: ((taskId: Int, nag: Boolean) -> Unit)? = null
}
