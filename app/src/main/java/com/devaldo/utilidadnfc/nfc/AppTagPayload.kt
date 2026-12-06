package com.devaldo.utilidadnfc.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import org.json.JSONObject
import java.nio.charset.Charset

/**
 * Payload propio que marca una etiqueta como creada por esta app.
 *
 * Se graba como PRIMER registro con un MIME exclusivo, de modo que Android
 * entregue la etiqueta a esta app (y no al navegador o al marcador) aunque
 * el telefono este bloqueado o la app cerrada.
 *
 * Formato JSON (versionado para poder evolucionar):
 *
 *   {"v":1,"type":"URL","value":"https://..."}
 *   {"v":1,"type":"PHONE","value":"5512345678"}
 *   {"v":1,"type":"EMAIL","value":"correo@example.com"}
 *   {"v":1,"type":"TEXT","value":"Hola"}
 *   {"v":1,"type":"HUE","light":"<uuid>","action":"TOGGLE"}
 */
data class AppTagPayload(
    val type: Type,
    val value: String = "",
    val lightId: String = "",
    val action: HueActionCommand.Action = HueActionCommand.Action.TOGGLE
) {

    enum class Type {
        URL, PHONE, EMAIL, TEXT, HUE
    }

    fun toJson(): String = JSONObject().apply {
        put(KEY_VERSION, VERSION)
        put(KEY_TYPE, type.name)
        if (type == Type.HUE) {
            put(KEY_LIGHT, lightId)
            put(KEY_ACTION, action.name)
        } else {
            put(KEY_VALUE, value)
        }
    }.toString()

    fun toRecord(): NdefRecord = NdefRecord.createMime(
        MIME,
        toJson().toByteArray(Charset.forName("UTF-8"))
    )

    /** Etiqueta legible para mostrar al usuario en la notificacion. */
    fun displayLabel(): String = when (type) {
        Type.URL -> "Ir a la pagina"
        Type.PHONE -> "Llamar a un numero"
        Type.EMAIL -> "Enviar un correo"
        Type.TEXT -> "Compartir texto"
        Type.HUE -> when (action) {
            HueActionCommand.Action.ON -> "Encender foco"
            HueActionCommand.Action.OFF -> "Apagar foco"
            HueActionCommand.Action.TOGGLE -> "Encender / apagar foco"
        }
    }

    fun displayValue(): String = when (type) {
        Type.URL, Type.PHONE, Type.EMAIL, Type.TEXT -> value
        Type.HUE -> "Foco $lightId"
    }

    companion object {
        const val MIME = "application/vnd.devaldo.nfctag"

        private const val KEY_VERSION = "v"
        private const val KEY_TYPE = "type"
        private const val KEY_VALUE = "value"
        private const val KEY_LIGHT = "light"
        private const val KEY_ACTION = "action"
        private const val VERSION = 1

        fun fromJson(json: String): AppTagPayload? = try {
            val obj = JSONObject(json)
            val type = Type.entries.firstOrNull { it.name == obj.optString(KEY_TYPE) }
            if (type == null) {
                null
            } else if (type == Type.HUE) {
                val light = obj.optString(KEY_LIGHT)
                if (light.isEmpty()) {
                    null
                } else {
                    val action = HueActionCommand.Action
                        .from(obj.optString(KEY_ACTION)) ?: HueActionCommand.Action.TOGGLE
                    AppTagPayload(type, lightId = light, action = action)
                }
            } else {
                AppTagPayload(type, value = obj.optString(KEY_VALUE))
            }
        } catch (e: Exception) {
            null
        }

        /** Extrae el payload propio del mensaje NDEF, si lo hay. */
        fun fromMessage(message: NdefMessage?): AppTagPayload? {
            if (message == null) return null
            for (record in message.records) {
                if (record.tnf == NdefRecord.TNF_MIME_MEDIA &&
                    String(record.type, Charset.forName("UTF-8")) == MIME
                ) {
                    return fromJson(String(record.payload, Charset.forName("UTF-8")))
                }
            }
            return null
        }

        /**
         * Devuelve true si la etiqueta fue creada por esta app, ya sea por el
         * registro MIME propio o por el Android Application Record (AAR).
         */
        fun isAppTag(message: NdefMessage?, packageName: String): Boolean {
            if (message == null) return false
            if (fromMessage(message) != null) return true
            for (record in message.records) {
                if (record.tnf == NdefRecord.TNF_EXTERNAL_TYPE &&
                    String(record.type, Charset.forName("UTF-8")) == "android.com:pkg" &&
                    String(record.payload, Charset.forName("UTF-8")) == packageName
                ) {
                    return true
                }
            }
            return false
        }
    }
}
