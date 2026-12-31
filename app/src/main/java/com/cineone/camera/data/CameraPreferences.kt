package com.cineone.camera.data

import android.content.Context
import android.content.SharedPreferences

class CameraPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("cineone_prefs", Context.MODE_PRIVATE)

    // "Settings to keep" master toggles
    var keepMode: Boolean
        get() = prefs.getBoolean("keep_mode", true)
        set(value) = prefs.edit().putBoolean("keep_mode", value).apply()

    var keepFilters: Boolean
        get() = prefs.getBoolean("keep_filters", true)
        set(value) = prefs.edit().putBoolean("keep_filters", value).apply()

    var keepHdrCodec: Boolean
        get() = prefs.getBoolean("keep_hdr_codec", true)
        set(value) = prefs.edit().putBoolean("keep_hdr_codec", value).apply()

    var keepGridStab: Boolean
        get() = prefs.getBoolean("keep_grid_stab", true)
        set(value) = prefs.edit().putBoolean("keep_grid_stab", value).apply()

    // Saved values
    var savedMode: String?
        get() = prefs.getString("saved_mode", null)
        set(value) = prefs.edit().putString("saved_mode", value).apply()

    var savedFilter: String?
        get() = prefs.getString("saved_filter", null)
        set(value) = prefs.edit().putString("saved_filter", value).apply()

    var savedFilterIntensity: Float
        get() = prefs.getFloat("saved_filter_intensity", 0.8f)
        set(value) = prefs.edit().putFloat("saved_filter_intensity", value).apply()

    var savedHdr10Bit: Boolean
        get() = prefs.getBoolean("saved_hdr_10bit", false)
        set(value) = prefs.edit().putBoolean("saved_hdr_10bit", value).apply()

    var savedHdrColorMode: String?
        get() = prefs.getString("saved_hdr_color_mode", null)
        set(value) = prefs.edit().putString("saved_hdr_color_mode", value).apply()

    var savedCodec: String?
        get() = prefs.getString("saved_codec", null)
        set(value) = prefs.edit().putString("saved_codec", value).apply()

    var savedBitrate: String?
        get() = prefs.getString("saved_bitrate", null)
        set(value) = prefs.edit().putString("saved_bitrate", value).apply()

    var savedResLabel: String?
        get() = prefs.getString("saved_res_label", null)
        set(value) = prefs.edit().putString("saved_res_label", value).apply()

    var savedFps: Int
        get() = prefs.getInt("saved_fps", 30)
        set(value) = prefs.edit().putInt("saved_fps", value).apply()

    var savedGrid: Boolean
        get() = prefs.getBoolean("saved_grid", true)
        set(value) = prefs.edit().putBoolean("saved_grid", value).apply()

    var savedStabilization: Boolean
        get() = prefs.getBoolean("saved_stabilization", true)
        set(value) = prefs.edit().putBoolean("saved_stabilization", value).apply()

    var savedFocusPeaking: Boolean
        get() = prefs.getBoolean("saved_focus_peaking", false)
        set(value) = prefs.edit().putBoolean("saved_focus_peaking", value).apply()

    var savedAspectRatio: String?
        get() = prefs.getString("saved_aspect_ratio", null)
        set(value) = prefs.edit().putString("saved_aspect_ratio", value).apply()

    var savedScanQr: Boolean
        get() = prefs.getBoolean("saved_scan_qr", true)
        set(value) = prefs.edit().putBoolean("saved_scan_qr", value).apply()

    var savedHyperlapseSpeed: String?
        get() = prefs.getString("saved_hyperlapse_speed", null)
        set(value) = prefs.edit().putString("saved_hyperlapse_speed", value).apply()

    var savedMotionPhoto: Boolean
        get() = prefs.getBoolean("saved_motion_photo", false)
        set(value) = prefs.edit().putBoolean("saved_motion_photo", value).apply()
}
