package com.nonosky.fitdash

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.nonosky.fitdash.config.Ajustes
import com.nonosky.fitdash.ui.TableroActivity

/** Al encender el radio: primero la grabacion, despues la pantalla. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Log.i("BootReceiver", "recibido ${intent.action}")
        GrabacionService.arrancar(context)
        // Actualizarse no le quita la pantalla a quien esta viendo el mapa.
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED || !Ajustes.abrirAlEncender(context)) return
        // Android 10+ puede no dejar abrir pantallas desde aqui; la grabacion ya va.
        runCatching {
            context.startActivity(Intent(context, TableroActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Log.w("BootReceiver", "no se abrió la pantalla: ${it.message}") }
    }
}
