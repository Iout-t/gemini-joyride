package com.example.geminijoyride

import android.content.Context
import org.json.JSONObject

object ActionParser {

    fun executeToolCall(context: Context, name: String, args: JSONObject) {
        val service = ScreenControlService.instance ?: return
        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels.toFloat()
        val height = metrics.heightPixels.toFloat()

        when (name) {
            "tap_screen" -> {
                val x = (args.optDouble("x", 500.0).toFloat() / 1000f) * width
                val y = (args.optDouble("y", 500.0).toFloat() / 1000f) * height
                service.tap(x, y)
            }
            "swipe_screen" -> {
                val sx = (args.optDouble("start_x", 500.0).toFloat() / 1000f) * width
                val sy = (args.optDouble("start_y", 500.0).toFloat() / 1000f) * height
                val ex = (args.optDouble("end_x", 500.0).toFloat() / 1000f) * width
                val ey = (args.optDouble("end_y", 500.0).toFloat() / 1000f) * height
                service.swipe(sx, sy, ex, ey)
            }
            "press_button" -> {
                when (args.optString("button").uppercase()) {
                    "HOME" -> service.goHome()
                    "BACK" -> service.goBack()
                }
            }
        }
    }
}
