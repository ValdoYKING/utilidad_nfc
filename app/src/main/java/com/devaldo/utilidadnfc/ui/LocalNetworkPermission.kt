package com.devaldo.utilidadnfc.ui

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * A partir de Android 17 (API 37) el acceso a la red local (LAN) esta bloqueado por
 * defecto. Sin este permiso, cualquier conexion a una IP tipo 192.168.x.x (por ejemplo
 * el Bridge de Philips Hue) se queda esperando y termina en SocketTimeoutException,
 * porque el sistema descarta los paquetes silenciosamente.
 */
const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

fun requiresLocalNetworkPermission(): Boolean = Build.VERSION.SDK_INT >= 37

fun isLocalNetworkPermissionGranted(context: Context): Boolean {
    if (!requiresLocalNetworkPermission()) return true
    return ContextCompat.checkSelfPermission(
        context,
        PERMISSION_ACCESS_LOCAL_NETWORK
    ) == PackageManager.PERMISSION_GRANTED
}
