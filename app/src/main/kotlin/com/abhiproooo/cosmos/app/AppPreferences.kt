package com.abhiproooo.cosmos.app

import android.content.Context

/**
 * Small SharedPreferences-backed store for device/input preferences that are
 * not part of a saved `.cosmos` project.
 */
class AppPreferences(context: Context) {

    private val preferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    var eraserSize: Float
        get() = preferences.getFloat(KEY_ERASER_SIZE, DEFAULT_ERASER_SIZE)
        set(value) {
            preferences.edit().putFloat(KEY_ERASER_SIZE, value.coerceIn(1f, 240f)).apply()
        }

    var stylusOnlyDrawing: Boolean
        get() = preferences.getBoolean(KEY_STYLUS_ONLY, false)
        set(value) {
            preferences.edit().putBoolean(KEY_STYLUS_ONLY, value).apply()
        }

    private companion object {
        const val PREFERENCES_NAME = "cosmos_app_settings"
        const val KEY_ERASER_SIZE = "eraser_size_px"
        const val KEY_STYLUS_ONLY = "stylus_only_drawing"
        const val DEFAULT_ERASER_SIZE = 16f
    }
}
