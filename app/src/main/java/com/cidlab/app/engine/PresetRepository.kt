package com.cidlab.app.engine

import android.content.Context
import org.json.JSONArray
import java.util.UUID

object PresetRepository {
    private const val PREFS_NAME = "cidlab_presets_v2"
    private const val KEY_PRESETS = "saved_presets_json"

    val starterPresets: List<SavedPreset> = listOf(
        SavedPreset(
            id = "starter_v3_clean",
            name = "V3 Clean (94% Proven • Smooth 30fps)",
            isBuiltIn = true,
            config = LabConfig(
                playSec = 1.8f,
                playIsOutputTime = true,
                freezeSec = 0.8f,
                skipSec = 2.5f,
                targetFps = 0,
                speed = 0.75f,
                mirrorHorizontal = true,
                baseZoom = 1.16f,
                dynamicCamera = true,
                cropMargins = CropMargins(left = 0.06f, top = 0.06f, right = 0.06f, bottom = 0.06f),
                contrast = 0.06f,
                saturation = 7f,
                hueDeg = 5f,
                microGrain = 0.024f,
                vignette = 0.19f,
                v3InsetEnabled = true,
                v3CardScale = 0.86f,
                v3TemporalBlend = 0.15f,
                v3DissolveMs = 180,
                v3MicroGrid = 0.022f
            )
        ),
        SavedPreset(
            id = "starter_v3_jumpcut",
            name = "V3 Smooth JumpCut (No Freeze • 30fps)",
            isBuiltIn = true,
            config = LabConfig(
                playSec = 1.8f,
                playIsOutputTime = true,
                freezeSec = 0.0f,
                skipSec = 3.0f,
                targetFps = 0,
                speed = 0.75f,
                mirrorHorizontal = true,
                baseZoom = 1.16f,
                dynamicCamera = true,
                cropMargins = CropMargins(left = 0.06f, top = 0.06f, right = 0.06f, bottom = 0.06f),
                contrast = 0.06f,
                saturation = 7f,
                hueDeg = 5f,
                microGrain = 0.024f,
                vignette = 0.19f,
                v3InsetEnabled = true,
                v3CardScale = 0.86f,
                v3TemporalBlend = 0.15f,
                v3DissolveMs = 180,
                v3MicroGrid = 0.022f
            )
        ),
        SavedPreset(
            id = "starter_clean_fullscreen",
            name = "Clean Full-Screen (No Card • 30fps)",
            isBuiltIn = true,
            config = LabConfig(
                playSec = 1.9f,
                playIsOutputTime = true,
                freezeSec = 0.8f,
                skipSec = 2.5f,
                targetFps = 0,
                speed = 0.80f,
                mirrorHorizontal = true,
                baseZoom = 1.18f,
                dynamicCamera = true,
                cropMargins = CropMargins(left = 0.06f, top = 0.06f, right = 0.06f, bottom = 0.06f),
                contrast = 0.06f,
                saturation = 7f,
                hueDeg = 5f,
                microGrain = 0.02f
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
