package com.example.geminijoyride

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private var liveClient: GeminiLiveClient? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }

        val title = TextView(this).apply {
            text = "Gemini Joyride"
            textSize = 24f
        }

        val apiKeyInput = EditText(this).apply {
            hint = "Enter Google AI Studio API Key"
        }

        val accessibilityBtn = Button(this).apply {
            text = "Enable Accessibility Service"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val startBtn = Button(this).apply {
            text = "Start Gemini Live"
            setOnClickListener {
                val key = apiKeyInput.text.toString().trim()
                if (key.isNotEmpty()) {
                    liveClient = GeminiLiveClient(this@MainActivity, key).also { it.connect() }
                    startForegroundService(Intent(this@MainActivity, ScreenCaptureService::class.java))
                }
            }
        }

        val stopBtn = Button(this).apply {
            text = "Stop"
            setOnClickListener {
                liveClient?.disconnect()
                stopService(Intent(this@MainActivity, ScreenCaptureService::class.java))
            }
        }

        layout.addView(title)
        layout.addView(apiKeyInput)
        layout.addView(accessibilityBtn)
        layout.addView(startBtn)
        layout.addView(stopBtn)
        setContentView(layout)
    }
}
