package com.example.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class AgentTaskStatus { RUNNING, DONE, FAILED }

data class AgentTask(
    val id: String,
    val instruction: String,
    val status: AgentTaskStatus,
    val result: String,
    val createdAt: Long,
    val finishedAt: Long = 0L
)

/**
 * v3 Phase 2 fix #24 — agent tasks: Rio gives a job in plain words, the
 * AI works on it in the background and the result is saved here to read
 * any time. Stored on the phone only (SharedPreferences, JSON), never in
 * the cloud. The AI only FINDS things — it never buys anything by itself.
 */
class AgentTaskStore(context: Context) {
    private val prefs = context.getSharedPreferences("voicepilot_agent_tasks", Context.MODE_PRIVATE)

    fun list(): List<AgentTask> {
        val raw = prefs.getString("tasks_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                AgentTask(
                    id = o.optString("id"),
                    instruction = o.optString("instruction"),
                    status = runCatching { AgentTaskStatus.valueOf(o.optString("status")) }
                        .getOrDefault(AgentTaskStatus.RUNNING),
                    result = o.optString("result"),
                    createdAt = o.optLong("createdAt"),
                    finishedAt = o.optLong("finishedAt")
                )
            }.sortedByDescending { it.createdAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(task: AgentTask) {
        val current = list().filterNot { it.id == task.id }.toMutableList()
        current.add(0, task)
        val arr = JSONArray()
        current.take(30).forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("instruction", t.instruction)
                put("status", t.status.name)
                put("result", t.result)
                put("createdAt", t.createdAt)
                put("finishedAt", t.finishedAt)
            })
        }
        prefs.edit().putString("tasks_json", arr.toString()).apply()
    }

    fun delete(id: String) {
        val current = list().filterNot { it.id == id }
        val arr = JSONArray()
        current.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("instruction", t.instruction)
                put("status", t.status.name)
                put("result", t.result)
                put("createdAt", t.createdAt)
                put("finishedAt", t.finishedAt)
            })
        }
        prefs.edit().putString("tasks_json", arr.toString()).apply()
    }
}
