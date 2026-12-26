package com.example.geminijoyride

import android.content.Context
import org.json.JSONObject

object ActionParser {
    @Volatile private var scaleX = 0f
    @Volatile private var scaleY = 0f

    fun initDisplayMetrics(context: Context) {
        val metrics = context.resources.displayMetrics
        scaleX = metrics.widthPixels * 0.001f
        scaleY = metrics.heightPixels * 0.001f
    }

    fun executeToolCall(context: Context, name: String, args: JSONObject) {
        val service = ScreenControlService.instance ?: return
        if (scaleX == 0f || scaleY == 0f) initDisplayMetrics(context)

        when (name) {
            "tap_screen" -> {
                val x = args.optDouble("x", 500.0).toFloat() * scaleX
                val y = args.optDouble("y", 500.0).toFloat() * scaleY
                service.tap(x, y)
            }
            "double_tap" -> {
                val x = args.optDouble("x", 500.0).toFloat() * scaleX
                val y = args.optDouble("y", 500.0).toFloat() * scaleY
                service.doubleTap(x, y)
            }
            "long_press" -> {
                val x = args.optDouble("x", 500.0).toFloat() * scaleX
                val y = args.optDouble("y", 500.0).toFloat() * scaleY
                val duration = args.optLong("duration_ms", 600L)
                service.longPress(x, y, duration)
            }
            "swipe_screen" -> {
                val sx = args.optDouble("start_x", 500.0).toFloat() * scaleX
                val sy = args.optDouble("start_y", 500.0).toFloat() * scaleY
                val ex = args.optDouble("end_x", 500.0).toFloat() * scaleX
                val ey = args.optDouble("end_y", 500.0).toFloat() * scaleY
                val duration = args.optLong("duration_ms", 280L)
                service.swipe(sx, sy, ex, ey, duration)
            }
            "type_text" -> {
                val text = args.optString("text", "")
                if (text.isNotEmpty()) service.typeText(text)
            }
            "press_button" -> {
                when (args.optString("button").uppercase()) {
                    "HOME" -> service.goHome()
                    "BACK" -> service.goBack()
                    "RECENTS" -> service.openRecents()
                    "NOTIFICATIONS" -> service.openNotifications()
                    "QUICK_SETTINGS" -> service.openQuickSettings()
                }
            }
        }
    }
}
