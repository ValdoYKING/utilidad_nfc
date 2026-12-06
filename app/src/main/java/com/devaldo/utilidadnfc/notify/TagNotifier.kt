package com.devaldo.utilidadnfc.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.devaldo.utilidadnfc.MainActivity
import com.devaldo.utilidadnfc.R

/**
 * Muestra el resultado de una etiqueta NFC como notificacion, sin abrir la app.
 */
object TagNotifier {

    private const val CHANNEL_ID = "nfc_actions"
    private const val CHANNEL_NAME = "Acciones NFC"
    private const val NOTIFICATION_ID = 1001

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Avisos de las acciones ejecutadas al escanear etiquetas NFC"
        }
        manager.createNotificationChannel(channel)
    }

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * Publica el resultado de una accion.
     *
     * @param title  Texto principal, p. ej. "Foco encendido"
     * @param text   Detalle, p. ej. nombre del foco o URL
     * @param actionIntent Intento opcional al pulsar la notificacion.
     */
    fun show(
        context: Context,
        title: String,
        text: String,
        actionIntent: Intent? = null,
        autoCancel: Boolean = true
    ) {
        ensureChannel(context)
        if (!canNotify(context)) return

        val contentIntent = actionIntent?.let {
            PendingIntent.getActivity(
                context,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } ?: PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setAutoCancel(autoCancel)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    /** Notificacion de error al ejecutar la accion. */
    fun showError(context: Context, text: String) {
        show(context, "No se pudo ejecutar la accion", text)
    }
}

/** Intents de utilidad para las acciones de las notificaciones. */
object NotificationIntents {

    fun openUrl(url: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun dial(phone: String): Intent =
        Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun email(address: String): Intent =
        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$address")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun shareText(text: String): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
