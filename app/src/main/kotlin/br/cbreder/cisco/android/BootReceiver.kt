package br.cbreder.cisco.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.cbreder.cisco.CiscoApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// Reiniciar o celular apaga todos os alarmes: aqui eles voltam.
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                CiscoApp.from(context).brain.rearm()
            } finally {
                pending.finish()
            }
        }
    }
}
