package com.example.geminijoyride

import android.os.Looper
import android.os.Handler
import android.content.Context
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import org.json.JSONObject

object ActionParser {
    fun describeScreen(context: Context): String {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(metrics)
        return ScreenControlService.instance
            ?.describeScreen(metrics.widthPixels, metrics.heightPixels).orEmpty()
    }

    // Returns false when the action could not be carried out
    fun executeToolCall(context: Context, name: String, args: JSONObject): Boolean {
        val service = ScreenControlService.instance ?: return false
        // Full physical screen, matching the captured image, in the current rotation
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(metrics)
        val scaleX = metrics.widthPixels * 0.001f
        val scaleY = metrics.heightPixels * 0.001f

        when (name) {
            "read_screen", "look_at_screen" -> return true
            "open_app" -> return service.openApp(args.optString("name"))
            "tap_text" -> return service.tapText(args.optString("text"))
            "search" -> return service.search(args.optString("site"), args.optString("query"))
            "tap_element" -> return service.tapElement(args.optInt("id", -1))
            "tap_screen" -> {
                val x = args.optDouble("x", 500.0).toFloat() * scaleX
                val y = args.optDouble("y", 500.0).toFloat() * scaleY
                service.tapNear(x, y)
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
                val typed = text.isNotEmpty() && service.typeText(text, args.optInt("id", -1))
                if (typed && args.optBoolean("submit")) {
                    Handler(Looper.getMainLooper()).postDelayed({ service.pressEnter() }, 150)
                }
                return typed
            }
            "press_button" -> {
                when (args.optString("button").uppercase()) {
                    "HOME" -> service.goHome()
                    "BACK" -> service.goBack()
                    "ENTER" -> return service.pressEnter()
                    "RECENTS" -> service.openRecents()
                    "NOTIFICATIONS" -> service.openNotifications()
                    "QUICK_SETTINGS" -> service.openQuickSettings()
                    else -> return false
                }
            }
            else -> return false
        }
        return true
    }
}
