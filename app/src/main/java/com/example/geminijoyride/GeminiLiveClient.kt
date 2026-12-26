package com.example.geminijoyride

import android.content.Context
import android.util.Log
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject

class GeminiLiveClient(
    private val context: Context,
    private val apiKey: String,
    private val onTranscript: (String, Boolean) -> Unit = { _, _ -> }
) {
    private val client = OkHttpClient()
    private var webSocket: WebSocket? = null

    fun connect() {
        val host = "generativelanguage" + ".googleapis.com"
        val path = "/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent"
        val url = "wss://$host$path?key=$apiKey"
        val request = Request.Builder().url(url).build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d("GeminiLiveClient", "Connected to Gemini Live API")
                sendSetupMessage(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e("GeminiLiveClient", "WebSocket error: ${t.message}")
            }
        })
    }

    private fun sendSetupMessage(ws: WebSocket) {
        val xyProps = JSONObject()
            .put("x", JSONObject().put("type", "INTEGER").put("description", "0 to 1000"))
            .put("y", JSONObject().put("type", "INTEGER").put("description", "0 to 1000"))

        val tapParams = JSONObject().put("type", "OBJECT")
            .put("properties", xyProps)
            .put("required", JSONArray().put("x").put("y"))

        val longPressParams = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("x", JSONObject().put("type", "INTEGER").put("description", "0 to 1000"))
                .put("y", JSONObject().put("type", "INTEGER").put("description", "0 to 1000"))
                .put("duration_ms", JSONObject().put("type", "INTEGER").put("description", "Duration in ms (default 500)"))
            ).put("required", JSONArray().put("x").put("y"))

        val swipeParams = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("start_x", JSONObject().put("type", "INTEGER").put("description", "0 to 1000"))
                .put("start_y", JSONObject().put("type", "INTEGER").put("description", "0 to 1000"))
                .put("end_x", JSONObject().put("type", "INTEGER").put("description", "0 to 1000"))
                .put("end_y", JSONObject().put("type", "INTEGER").put("description", "0 to 1000"))
                .put("duration_ms", JSONObject().put("type", "INTEGER").put("description", "Duration in ms (default 180)"))
            ).put("required", JSONArray().put("start_x").put("start_y").put("end_x").put("end_y"))

        val typeParams = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("text", JSONObject().put("type", "STRING").put("description", "Text to type into focused field"))
            ).put("required", JSONArray().put("text"))

        val buttonParams = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject()
                .put("button", JSONObject().put("type", "STRING").put("enum",
                    JSONArray().put("HOME").put("BACK").put("RECENTS").put("NOTIFICATIONS").put("QUICK_SETTINGS")
                ))
            ).put("required", JSONArray().put("button"))

        val tools = JSONArray().put(
            JSONObject().put(
                "functionDeclarations", JSONArray()
                    .put(JSONObject().put("name", "tap_screen").put("description", "Tap screen coordinate (0-1000).").put("parameters", tapParams))
                    .put(JSONObject().put("name", "double_tap").put("description", "Double tap screen coordinate (0-1000).").put("parameters", tapParams))
                    .put(JSONObject().put("name", "long_press").put("description", "Long press screen coordinate (0-1000).").put("parameters", longPressParams))
                    .put(JSONObject().put("name", "swipe_screen").put("description", "Swipe from start to end coordinate (0-1000).").put("parameters", swipeParams))
                    .put(JSONObject().put("name", "type_text").put("description", "Type text into the currently focused input field.").put("parameters", typeParams))
                    .put(JSONObject().put("name", "press_button").put("description", "Press system button.").put("parameters", buttonParams))
            )
        )

        val setup = JSONObject().put(
            "setup", JSONObject()
                .put("model", "models/gemini-2.0-flash-exp")
                .put("tools", tools)
                .put("inputAudioTranscription", JSONObject())
                .put("outputAudioTranscription", JSONObject())
        )
        ws.send(setup.toString())
    }

    fun sendImageFrame(base64Jpeg: String) {
        val payload = JSONObject().put(
            "realtimeInput", JSONObject().put(
                "mediaChunks", JSONArray().put(
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", base64Jpeg)
                )
            )
        )
        webSocket?.send(payload.toString())
    }

    private fun handleServerMessage(text: String) {
        try {
            val json = JSONObject(text)
            val serverContent = json.optJSONObject("serverContent")
            serverContent?.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
                onTranscript(it, true)
            }
            serverContent?.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
                onTranscript(it, false)
            }

            val toolCall = json.optJSONObject("toolCall") ?: return
            val calls = toolCall.optJSONArray("functionCalls") ?: return
            for (i in 0 until calls.length()) {
                val call = calls.getJSONObject(i)
                val name = call.getString("name")
                val args = call.optJSONObject("args") ?: JSONObject()
                ActionParser.executeToolCall(context, name, args)
            }
        } catch (e: Exception) {
            Log.e("GeminiLiveClient", "Parse error: ${e.message}")
        }
    }

    fun disconnect() {
        webSocket?.close(1000, "User stopped")
        webSocket = null
    }
}
