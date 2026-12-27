package com.example.geminijoyride

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.ScrollView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.view.View
import android.view.Gravity
import android.text.InputType
import android.net.Uri
import android.graphics.drawable.GradientDrawable
import android.graphics.Color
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

        val prefs = getSharedPreferences("joyride", MODE_PRIVATE)
        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
        val blue = Color.parseColor("#459DFF")
        val dark = Color.parseColor("#1C1C1E")

        fun rounded(color: Int) = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(28).toFloat()
        }
        fun label(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
        }
        fun pill(value: String, color: Int, action: () -> Unit) = Button(this).apply {
            text = value
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            background = rounded(color)
            stateListAnimator = null
            setOnClickListener { action() }
        }

        val keyInput = EditText(this).apply {
            hint = "Paste your Gemini API key"
            setText(prefs.getString("key", ""))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            background = rounded(dark)
            setPadding(dp(20), 0, dp(20), 0)
        }
        fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

        val getKey = pill("Get a key with your Google account", dark) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
        }
        val access = pill("Enable app access", dark) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val start = pill("Start", blue) {
            val key = keyInput.text.toString().trim()
            when {
                key.isEmpty() -> toast("Paste your Gemini API key first")
                ScreenControlService.instance == null -> toast("Tap Enable app access first")
                else -> {
                    apiKey = key
                    prefs.edit().putString("key", key).apply()
                    permissionRequest.launch(
                        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
                    )
                }
            }
        }
        val stop = pill("Stop", dark) {
            stopService(Intent(this, ScreenCaptureService::class.java))
        }
        val status = label(ScreenCaptureService.lastStatus, 14f, blue)
        ScreenCaptureService.onStatus = { status.text = it }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }
        fun add(view: View, top: Int, height: Int = LinearLayout.LayoutParams.WRAP_CONTENT) {
            layout.addView(view, LinearLayout.LayoutParams(-1, height).apply { topMargin = dp(top) })
        }
        add(label("Gemini Joyride", 34f), 0)
        add(label("Talk. Gemini taps.", 16f, Color.GRAY), 8)
        add(keyInput, 40, dp(56))
        add(getKey, 12, dp(56))
        add(access, 12, dp(56))
        val voices = listOf(
            "whisper" to "Whisper (on this phone, English)",
            "phone" to "Android speech recognition",
            "gemini" to "Gemini listens directly"
        )
        val voicePicker = RadioGroup(this)
        voices.forEach { (value, name) ->
            voicePicker.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = name
                setTextColor(Color.WHITE)
                isChecked = prefs.getString("voice", "whisper") == value
                setOnClickListener { prefs.edit().putString("voice", value).apply() }
            })
        }
        add(label("Voice (applies on Start)", 14f, Color.GRAY), 24)
        add(voicePicker, 8)
        add(start, 24, dp(56))
        add(stop, 12, dp(56))
        add(status, 20)
        add(label("While running, your screen and voice are sent to Google.", 12f, Color.GRAY), 24)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFillViewport = true
            addView(layout)
        })
    }
}
