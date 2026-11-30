package com.ultron.assistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.ContactsContract
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.app.ServiceCompat
import java.util.Locale

class UltronService : Service(), RecognitionListener, TextToSpeech.OnInitListener {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val handler = Handler(Looper.getMainLooper())
    private var awaitingCommand = false
    private var pending: (() -> Unit)? = null
    private val wake = Regex("\\b(ultron|altron|oltron|ultran|ultrin)\\b")

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("ultron", "Ultron", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, "ultron")
            .setContentTitle("Ultron is listening")
            .setContentText("Say \"Ultron\" then a command")
            .setSmallIcon(R.drawable.star)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        tts = TextToSpeech(this, this)
        setMode("idle", "Say: Ultron, open WhatsApp")
        handler.postDelayed({ listen() }, 800)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            tts?.setLanguage(Locale.getDefault())
            tts?.setPitch(0.75f)
            tts?.setSpeechRate(0.95f)
        }
    }

    private fun setMode(mode: String, label: String) {
        UltronBus.mode = mode
        UltronBus.label = label
    }

    private fun say(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ultron")
    }

    private fun backToIdle(delayMs: Long = 2500) {
        handler.postDelayed({
            if (!awaitingCommand && pending == null) setMode("idle", "Say: Ultron, open WhatsApp")
        }, delayMs)
    }

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setMode("idle", "Speech recognition not available")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setMode("idle", "Microphone permission needed")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(this) }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        recognizer?.startListening(i)
    }

    private fun relisten(delay: Long) {
        handler.postDelayed({ listen() }, delay)
    }

    override fun onResults(results: Bundle?) {
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.lowercase(Locale.getDefault()) ?: ""
        if (text.isNotBlank()) handle(text)
        relisten(400)
    }

    override fun onError(error: Int) {
        relisten(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500 else 600)
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.lowercase(Locale.getDefault()) ?: return
        if (wake.containsMatchIn(t) && UltronBus.mode == "idle") setMode("listening", "Listening…")
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    private fun handle(text: String) {
        pending?.let {
            pending = null
            if (Regex("\\b(yes|yeah|confirm|ok|okay|do it)\\b").containsMatchIn(text)) it()
            else {
                say("Cancelled")
                setMode("idle", "Cancelled")
                backToIdle()
            }
            return
        }
        val m = wake.find(text)
        if (m == null && !awaitingCommand) return
        val cmd = if (m != null) text.substring(m.range.last + 1).trim() else text.trim()
        if (cmd.isBlank()) {
            awaitingCommand = true
            say("Yes?")
            setMode("listening", "Listening…")
            handler.postDelayed({
                if (awaitingCommand) {
                    awaitingCommand = false
                    setMode("idle", "Say: Ultron, open WhatsApp")
                }
            }, 8000)
            return
        }
        awaitingCommand = false
        setMode("thinking", "Heard: $cmd")
        execute(cmd)
        backToIdle()
    }

    private fun execute(cmd: String) {
        when {
            cmd.contains("busy mode off") || cmd.contains("not busy") -> setBusy(false)
            cmd.contains("busy mode") || cmd.contains("i'm busy") || cmd.contains("im busy") -> setBusy(true)
            cmd.startsWith("open ") -> openApp(cmd.removePrefix("open ").trim())
            cmd.startsWith("call ") -> callContact(cmd.removePrefix("call ").trim())
            else -> say("Sorry, I can't do that yet")
        }
    }

    private fun setBusy(on: Boolean) {
        UltronBus.busy = on
        getSharedPreferences("ultron", Context.MODE_PRIVATE).edit().putBoolean("busy", on).apply()
        say(if (on) "Busy mode on" else "Busy mode off")
    }

    private fun openApp(name: String) {
        val pm = packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val apps = pm.queryIntentActivities(q, 0)
        val key = name.replace(" ", "")
        val hit = apps.firstOrNull { it.loadLabel(pm).toString().lowercase().replace(" ", "") == key }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().replace(" ", "").contains(key) }
        val launch = hit?.activityInfo?.packageName?.let { pm.getLaunchIntentForPackage(it) }
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            say("Opening $name")
            startActivity(launch)
        } else {
            say("I couldn't find $name")
        }
    }

    private fun callContact(name: String) {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            say("I need contacts permission")
            return
        }
        var number: String? = null
        var found: String? = null
        contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%$name%"),
            null
        )?.use { c ->
            if (c.moveToFirst()) {
                found = c.getString(0)
                number = c.getString(1)
            }
        }
        val n = number
        if (n == null) {
            say("I couldn't find $name in your contacts")
            return
        }
        say("Calling $found. Say yes to confirm")
        setMode("listening", "Confirm call to $found? Say yes")
        pending = {
            if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                startActivity(
                    Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(n)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                setMode("idle", "Calling $found")
            } else say("I need phone permission")
        }
        handler.postDelayed({
            if (pending != null) {
                pending = null
                setMode("idle", "Call cancelled")
            }
        }, 10000)
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
