package com.ultron.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Outline
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Choreographer
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private lateinit var orb: ImageView
    private lateinit var star: ImageView
    private lateinit var status: TextView
    private var angle = 0f
    private var speed = 1800f
    private var introStart = 0L
    private var last = 0L

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            askOverlay()
        }

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            val dt = if (last == 0L) 0.016f else ((nanos - last) / 1e9f).coerceAtMost(0.05f)
            last = nanos
            val target = when (UltronBus.mode) {
                "listening" -> 260f
                "thinking" -> 900f
                else -> 45f
            }
            val age = (nanos - introStart) / 1e9f
            val k = if (age < 1.4f) 2.2f else 5f
            speed += (target - speed) * (k * dt).coerceAtMost(1f)
            angle = (angle + speed * dt) % 360f

            var s = 1f
            var a = 1f
            if (age < 1.3f) {
                val t = 1f - age / 1.3f
                val e = 1f - t * t * t
                s = 0.2f + 0.8f * e
                a = (age / 0.4f).coerceAtMost(1f)
            }
            orb.rotation = angle
            orb.scaleX = s
            orb.scaleY = s
            orb.alpha = a

            val so = if (age < 1.2f) 0f else ((age - 1.2f) / 0.5f).coerceAtMost(1f)
            val pulse = 1f + 0.18f * (0.5f + 0.5f * Math.sin(nanos / 1e9 * 4.0).toFloat())
            val ss = (0.4f + 0.6f * so) * pulse
            star.alpha = so
            star.scaleX = ss
            star.scaleY = ss

            status.text = UltronBus.label
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        orb = findViewById(R.id.orb)
        star = findViewById(R.id.star)
        status = findViewById(R.id.status)

        orb.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setOval(0, 0, view.width, view.height)
            }
        }
        orb.clipToOutline = true

        val prefs = getSharedPreferences("ultron", MODE_PRIVATE)
        val busy = findViewById<SwitchCompat>(R.id.busy)
        busy.isChecked = prefs.getBoolean("busy", false)
        UltronBus.busy = busy.isChecked
        busy.setOnCheckedChangeListener { _, checked ->
            UltronBus.busy = checked
            prefs.edit().putBoolean("busy", checked).apply()
        }

        findViewById<Button>(R.id.btnPerm).setOnClickListener {
            permLauncher.launch(requiredPermissions())
        }
        findViewById<Button>(R.id.btnStart).setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                Toast.makeText(this, "Grant permissions first", Toast.LENGTH_SHORT).show()
            } else {
                UltronBus.label = "Say: Ultron, open WhatsApp"
                ContextCompat.startForegroundService(this, Intent(this, UltronService::class.java))
            }
        }
        introStart = System.nanoTime()
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.SEND_SMS
        )
        if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
        return list.toTypedArray()
    }

    private fun askOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow 'Display over other apps' for Ultron", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
    }

    override fun onResume() {
        super.onResume()
        last = 0L
        Choreographer.getInstance().postFrameCallback(frame)
    }

    override fun onPause() {
        super.onPause()
        Choreographer.getInstance().removeFrameCallback(frame)
    }
}
