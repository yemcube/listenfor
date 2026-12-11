package com.littyl.listenfor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.UUID

/**
 * Post an alert through the real presenter (pause, chime, notification, glow) without a sound.
 *
 *   adb shell am broadcast -n com.littyl.listenfor/.OrbDemo --es kind maybe|knock|bell --ei count 3
 */
class OrbDemo : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra("kind") ?: "knock"
        val bell = kind == "bell"
        context.engine.presenter.present(
            SoundEvent(
                if (bell) "Doorbell" else "Knock",
                intent.getIntExtra("count", if (bell) 1 else 3),
                id = "preview-" + UUID.randomUUID(),
                confidence = .8f,
                headsUp = kind == "maybe",
            )
        )
    }
}
