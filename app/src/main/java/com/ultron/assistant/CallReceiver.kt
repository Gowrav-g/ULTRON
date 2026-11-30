package com.ultron.assistant

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.telephony.TelephonyManager

class CallReceiver : BroadcastReceiver() {
    companion object {
        private var lastNumber: String? = null
        private var lastTime = 0L
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val busy = context.getSharedPreferences("ultron", Context.MODE_PRIVATE)
            .getBoolean("busy", false)
        if (!busy) return
        if (intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_RINGING) return

        if (context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            try {
                context.getSystemService(TelecomManager::class.java).endCall()
            } catch (e: Exception) {
            }
        }

        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER) ?: return
        val now = System.currentTimeMillis()
        if (number == lastNumber && now - lastTime < 30_000) return
        lastNumber = number
        lastTime = now

        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                val sms = if (Build.VERSION.SDK_INT >= 31) {
                    context.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION") SmsManager.getDefault()
                }
                sms.sendTextMessage(number, null, "I'm busy right now. I'll call you back.", null, null)
            } catch (e: Exception) {
            }
        }
    }
}
