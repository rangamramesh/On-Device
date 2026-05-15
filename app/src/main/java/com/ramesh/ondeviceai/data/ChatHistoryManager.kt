package com.ramesh.ondeviceai.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

/**
 * Manages persistence of chat history to local storage using JSON.
 */
object ChatHistoryManager {
    private const val HISTORY_FILE = "chat_history_v1.json"
    private val gson = Gson()

    fun saveMessages(context: Context, messages: List<ChatMessage>) {
        val json = gson.toJson(messages)
        context.openFileOutput(HISTORY_FILE, Context.MODE_PRIVATE).use {
            it.write(json.toByteArray())
        }
    }

    fun loadMessages(context: Context): List<ChatMessage> {
        val file = File(context.filesDir, HISTORY_FILE)
        if (!file.exists()) return emptyList()

        return try {
            val json = file.readText()
            val type = object : TypeToken<List<ChatMessage>>() {}.type
            gson.fromJson(json, type)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clearHistory(context: Context) {
        val file = File(context.filesDir, HISTORY_FILE)
        if (file.exists()) file.delete()
    }
}
