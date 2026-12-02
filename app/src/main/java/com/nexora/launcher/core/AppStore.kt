package com.nexora.launcher.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A program or game that can be launched on the Linux desktop. */
data class AppEntry(val name: String, val command: String)

/** Keeps the user's list of apps and games on the device. */
class AppStore(context: Context) {

    private val prefs = context.getSharedPreferences("nexora", Context.MODE_PRIVATE)

    fun load(): List<AppEntry> {
        val raw = prefs.getString(KEY, null) ?: return defaults()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                AppEntry(o.getString("name"), o.getString("command"))
            }
        } catch (e: Exception) {
            defaults()
        }
    }

    fun save(list: List<AppEntry>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("name", it.name).put("command", it.command)) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private fun defaults() = listOf(AppEntry("Terminal (xterm)", "xterm"))

    private companion object {
        const val KEY = "apps"
    }
}
