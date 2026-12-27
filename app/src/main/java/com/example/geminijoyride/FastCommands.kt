package com.example.geminijoyride

import android.content.Context
import org.json.JSONObject

// Simple spoken commands run on the phone at once, with no trip to Gemini.
// Only an exact whole sentence counts; anything else goes to Gemini as before.
object FastCommands {
    private val buttons = mapOf("back" to "BACK", "go back" to "BACK", "home" to "HOME", "go home" to "HOME",
        "recent apps" to "RECENTS", "open recent apps" to "RECENTS", "open notifications" to "NOTIFICATIONS")

    fun run(context: Context, heard: String): Boolean {
        val words = heard.lowercase().replace(Regex("[^a-z0-9 ]"), " ").trim().replace(Regex(" +"), " ")
            .removePrefix("please ").removeSuffix(" please")
        fun act(tool: String, args: JSONObject) = ActionParser.executeToolCall(context, tool, args)
        buttons[words]?.let { return act("press_button", JSONObject().put("button", it)) }
        // Scrolling down means the finger moves up
        val swipe = when (words) {
            "scroll down" -> intArrayOf(500, 750, 500, 250)
            "scroll up" -> intArrayOf(500, 250, 500, 750)
            "swipe left" -> intArrayOf(850, 500, 150, 500)
            "swipe right" -> intArrayOf(150, 500, 850, 500)
            else -> null
        }
        if (swipe != null) return act("swipe_screen", JSONObject()
            .put("start_x", swipe[0]).put("start_y", swipe[1]).put("end_x", swipe[2]).put("end_y", swipe[3]))
        if (words.startsWith("open ")) {
            return ScreenControlService.instance?.openApp(words.removePrefix("open "), exact = true) == true
        }
        return false
    }
}
