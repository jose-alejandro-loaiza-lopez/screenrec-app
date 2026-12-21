package com.josefo.screenrec.tile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class StateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        ScreenTileService.requestUpdate(context)
    }
}
