package com.devaldo.utilidadnfc

import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.devaldo.utilidadnfc.data.AppPrefs
import com.devaldo.utilidadnfc.hue.HueRepository
import com.devaldo.utilidadnfc.nfc.AppTagPayload
import com.devaldo.utilidadnfc.nfc.HueActionCommand
import com.devaldo.utilidadnfc.nfc.NfcHelper
import com.devaldo.utilidadnfc.nfc.NfcParsedRecord
import com.devaldo.utilidadnfc.notify.NotificationIntents
import com.devaldo.utilidadnfc.notify.TagNotifier
import com.devaldo.utilidadnfc.ui.PERMISSION_ACCESS_LOCAL_NETWORK
import com.devaldo.utilidadnfc.ui.isLocalNetworkPermissionGranted
import kotlinx.coroutines.launch

/**
 * Actividad invisible que se lanza al acercar una etiqueta creada por esta app
 * desde fuera de la aplicacion (pantalla de inicio, otra app, etc.).
 *
 * No dibuja ninguna interfaz: ejecuta la accion y publica una notificacion
 * informando del resultado, y se cierra inmediatamente.
 */
class QuickActionActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val payload = pendingPayload
        if (granted && payload != null) {
            runPayload(payload)
        } else if (!granted) {
            TagNotifier.showError(
                this,
                "Falta el permiso de red local. Activalo en Ajustes > Apps > Utilidad NFC > Permisos."
            )
            finish()
        }
    }

    private var pendingPayload: AppTagPayload? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Sin setContent: la actividad no muestra interfaz.

        val payload = resolvePayloadFromIntent(intent)
        if (payload == null) {
            // No es una etiqueta de la app (o el contenido no se pudo leer).
            TagNotifier.showError(
                this,
                "La etiqueta no contiene una accion reconocible para esta app."
            )
            finish()
            return
        }

        pendingPayload = payload

        // Las acciones de red necesitan el permiso de red local (Android 17+).
        if (payload.type == AppTagPayload.Type.HUE && !isLocalNetworkPermissionGranted(this)) {
            permissionLauncher.launch(PERMISSION_ACCESS_LOCAL_NETWORK)
            return
        }

        runPayload(payload)
    }

    private fun runPayload(payload: AppTagPayload) {
        if (payload.type == AppTagPayload.Type.HUE) {
            executeHue(payload)
        } else {
            // El resto de acciones solo informan: la notificacion lleva el intent
            // para abrir la URL, marcar el numero, etc.
            notifyPayload(payload)
            finish()
        }
    }

    private fun notifyPayload(payload: AppTagPayload) {
        val intent = when (payload.type) {
            AppTagPayload.Type.URL -> NotificationIntents.openUrl(payload.value)
            AppTagPayload.Type.PHONE -> NotificationIntents.dial(payload.value)
            AppTagPayload.Type.EMAIL -> NotificationIntents.email(payload.value)
            AppTagPayload.Type.TEXT -> NotificationIntents.shareText(payload.value)
            AppTagPayload.Type.HUE -> null
        }

        TagNotifier.show(
            context = this,
            title = payload.displayLabel(),
            text = payload.displayValue(),
            actionIntent = intent
        )
    }

    private fun executeHue(payload: AppTagPayload) {
        val command = HueActionCommand(payload.lightId, payload.action)
        val bridgeIp = AppPrefs.getBridgeIp(this)

        lifecycleScope.launch {
            val result = HueRepository.executeCommand(bridgeIp, command)
            result.fold(
                onSuccess = { isOn ->
                    TagNotifier.show(
                        context = this@QuickActionActivity,
                        title = if (isOn) "Foco encendido" else "Foco apagado",
                        text = "Se ${if (isOn) "encendio" else "apago"} el foco seleccionado en el Bridge Philips Hue."
                    )
                },
                onFailure = { error ->
                    TagNotifier.showError(
                        this@QuickActionActivity,
                        error.localizedMessage ?: "No se pudo conectar con el Bridge Hue."
                    )
                }
            )
            finish()
        }
    }

    /**
     * Obtiene el payload propio de la etiqueta, ya sea desde los mensajes NDEF
     * del intent o leyendo directamente el Tag.
     */
    private fun resolvePayloadFromIntent(intent: Intent?): AppTagPayload? {
        if (intent == null) return null

        val rawMessages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
        }

        rawMessages?.filterIsInstance<NdefMessage>()?.forEach { message ->
            AppTagPayload.fromMessage(message)?.let { return it }
        }

        // Fallback: leer la etiqueta directamente.
        val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
        if (tag != null) {
            readNdef(tag)?.let { message ->
                AppTagPayload.fromMessage(message)?.let { return it }

                // Compatibilidad con etiquetas antiguas (solo MIME de accion Hue).
                NfcHelper.parseNdefMessage(message)
                    .filterIsInstance<NfcParsedRecord.HueAction>()
                    .firstOrNull()
                    ?.let { record ->
                        HueActionCommand.parse(record.rawData)?.let {
                            return AppTagPayload(
                                type = AppTagPayload.Type.HUE,
                                lightId = it.lightId,
                                action = it.action
                            )
                        }
                    }
            }
        }
        return null
    }

    private fun readNdef(tag: Tag): NdefMessage? {
        val ndef = android.nfc.tech.Ndef.get(tag) ?: return null
        return try {
            ndef.connect()
            ndef.ndefMessage
        } catch (e: Exception) {
            null
        } finally {
            try {
                ndef.close()
            } catch (_: Exception) {
            }
        }
    }
}
