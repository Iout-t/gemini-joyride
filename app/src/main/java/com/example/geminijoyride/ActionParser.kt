package com.example.geminijoyride

import android.content.Context
import org.json.JSONObject

object ActionParser {
    @Volatile private var scaleX = 0f
    @Volatile private var scaleY = 0f

    fun initDisplayMetrics(context: Context) {
        val metrics = context.resources.displayMetrics
        scaleX = metrics.widthPixels / 1000f
        scaleY = metrics.heightPixels / 1000f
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
            "swipe_screen" -> {
                val sx = args.optDouble("start_x", 500.0).toFloat() * scaleX
                val sy = args.optDouble("start_y", 500.0).toFloat() * scaleY
                val ex = args.optDouble("end_x", 500.0).toFloat() * scaleX
                val ey = args.optDouble("end_y", 500.0).toFloat() * scaleY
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
