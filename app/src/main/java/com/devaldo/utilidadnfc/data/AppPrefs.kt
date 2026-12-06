package com.devaldo.utilidadnfc.data

import android.content.Context

/**
 * Preferencias compartidas entre la actividad principal y la pantalla rapida
 * (QuickActionActivity), para que las etiquetas funcionen fuera de la app.
 */
object AppPrefs {

    private const val PREFS_NAME = "nfc_hue_prefs"
    private const val KEY_BRIDGE_IP = "bridge_ip"
    const val DEFAULT_BRIDGE_IP = "192.168.0.111"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getBridgeIp(context: Context): String =
        prefs(context).getString(KEY_BRIDGE_IP, DEFAULT_BRIDGE_IP) ?: DEFAULT_BRIDGE_IP

    fun setBridgeIp(context: Context, ip: String) {
        prefs(context).edit().putString(KEY_BRIDGE_IP, ip).apply()
    }
}
