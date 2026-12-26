package com.example.geminijoyride

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private var apiKey = ""

    // Android requires the user's screen-capture consent before the service may start
    private val projectionRequest =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode != RESULT_OK || data == null) return@registerForActivityResult
            startForegroundService(
                Intent(this, ScreenCaptureService::class.java)
                    .putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                    .putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                    .putExtra(ScreenCaptureService.EXTRA_API_KEY, apiKey)
            )
        }

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                val manager = getSystemService(MediaProjectionManager::class.java)
                projectionRequest.launch(manager.createScreenCaptureIntent())
            } else {
                Toast.makeText(this, "Microphone permission is needed", Toast.LENGTH_LONG).show()
            }
        }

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
                    apiKey = key
                    permissionRequest.launch(
                        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
                    )
                }
            }
        }

        val stopBtn = Button(this).apply {
            text = "Stop"
            setOnClickListener {
                stopService(Intent(this@MainActivity, ScreenCaptureService::class.java))
            }
        }

        val status = TextView(this).apply { text = ScreenCaptureService.lastStatus }
        ScreenCaptureService.onStatus = { status.text = it }

        layout.addView(title)
        layout.addView(apiKeyInput)
        layout.addView(accessibilityBtn)
        layout.addView(startBtn)
        layout.addView(stopBtn)
        layout.addView(status)
        setContentView(layout)
    }
}
