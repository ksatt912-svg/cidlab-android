package com.cidlab.app.engine

import android.content.Context
import org.json.JSONArray
import java.util.UUID

object PresetRepository {
    private const val PREFS_NAME = "cidlab_presets_v2"
    private const val KEY_PRESETS = "saved_presets_json"

    val starterPresets: List<SavedPreset> = listOf(
        SavedPreset(
            id = "starter_drama_shield1",
            name = "Drama Shield 1: 1.8s Out + 12fps + Zoom/Squeeze",
            isBuiltIn = true,
            config = LabConfig(
                playSec = 1.8f,
                playIsOutputTime = true,
                freezeSec = 1.0f,
                skipSec = 2.0f,
                targetFps = 12,
                speed = 0.80f,
                mirrorHorizontal = true,
                baseZoom = 1.12f,
                squeezeX = 0.94f,
                dynamicCamera = true,
                contrast = 0.08f,
                saturation = 10f,
                microGrain = 0.03f,
                overlayShimmer = 0.25f
            )
        ),
        SavedPreset(
            id = "starter_drama_glass",
            name = "Drama Shield 2: Living Card 12% + 15fps + 1.6s Out",
            isBuiltIn = true,
            config = LabConfig(
                playSec = 1.6f,
                playIsOutputTime = true,
                freezeSec = 1.2f,
                skipSec = 1.8f,
                targetFps = 15,
                speed = 0.85f,
                alternateSpeedEnabled = true,
                alternateSpeed = 1.12f,
                mirrorHorizontal = true,
                baseZoom = 1.08f,
                cardInsetPct = 0.12f,
                contrast = 0.06f,
                microGrain = 0.03f,
                overlayShimmer = 0.20f
            )
        ),
        SavedPreset(
            id = "starter_29_10_10",
            name = "Baseline: 2.0s Out / 1s Freeze / 1.5s Skip",
            isBuiltIn = true,
            config = LabConfig(
                playSec = 2.0f,
                playIsOutputTime = true,
                freezeSec = 1.0f,
                skipSec = 1.5f,
                speed = 1.0f
            )
        )
    )

    fun loadAll(context: Context): List<SavedPreset> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PRESETS, null)
        val userPresets = if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(SavedPreset.fromJson(it).copy(isBuiltIn = false)) }
                    }
                }
            }.getOrDefault(emptyList())
        }
        return userPresets + starterPresets
    }

    fun saveUserPreset(context: Context, name: String, config: LabConfig, existingId: String? = null): SavedPreset {
        val cleanName = name.trim().ifBlank { "My Preset" }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentUser = loadUserOnly(context).toMutableList()
        val targetId = existingId ?: UUID.randomUUID().toString().take(10)
        val newPreset = SavedPreset(id = targetId, name = cleanName, config = config, isBuiltIn = false)
        val idx = currentUser.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            currentUser[idx] = newPreset
        } else {
            currentUser.add(0, newPreset)
        }
        persistUserList(prefs, currentUser)
        return newPreset
    }

    fun deleteUserPreset(context: Context, id: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val filtered = loadUserOnly(context).filterNot { it.id == id }
        persistUserList(prefs, filtered)
    }

    private fun loadUserOnly(context: Context): List<SavedPreset> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PRESETS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(SavedPreset.fromJson(it).copy(isBuiltIn = false)) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistUserList(prefs: android.content.SharedPreferences, list: List<SavedPreset>) {
        val arr = JSONArray().apply {
            list.forEach { put(it.toJson()) }
        }
        prefs.edit().putString(KEY_PRESETS, arr.toString()).apply()
    }
}
