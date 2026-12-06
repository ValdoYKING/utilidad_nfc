package com.devaldo.utilidadnfc.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import java.nio.charset.Charset
import java.util.Locale

object NfcHelper {

    const val MIME_HUE_ACTION = "application/vnd.devaldo.hueaction"

    /**
     * Construye el mensaje NDEF de cualquier contenido creado por la app.
     *
     * Orden de registros:
     *  1. Registro MIME propio (AppTagPayload) -> identifica la etiqueta como "de la app"
     *     y permite que Android la entregue a nuestra actividad sin abrir el navegador.
     *  2. Registro estandar legible por otras apps (URI, texto, etc.), para que la
     *     etiqueta siga siendo util fuera de esta app.
     *  3. Android Application Record -> garantiza el lanzamiento de la app.
     */
    private fun buildAppTagMessage(payload: AppTagPayload, vararg extra: NdefRecord?): NdefMessage {
        val records = mutableListOf<NdefRecord>()
        records.add(payload.toRecord())
        extra.filterNotNull().forEach { records.add(it) }
        records.add(createAppRecord())
        return NdefMessage(records.toTypedArray())
    }

    fun createUrlRecord(url: String): NdefMessage = buildAppTagMessage(
        AppTagPayload(AppTagPayload.Type.URL, value = url),
        NdefRecord.createUri(url)
    )

    fun createPhoneRecord(phone: String): NdefMessage = buildAppTagMessage(
        AppTagPayload(AppTagPayload.Type.PHONE, value = phone),
        NdefRecord.createUri("tel:$phone")
    )

    fun createEmailRecord(email: String): NdefMessage = buildAppTagMessage(
        AppTagPayload(AppTagPayload.Type.EMAIL, value = email),
        NdefRecord.createUri("mailto:$email")
    )

    fun createTextRecord(text: String): NdefMessage = buildAppTagMessage(
        AppTagPayload(AppTagPayload.Type.TEXT, value = text),
        createPlainTextRecord(text)
    )

    /** Registro de texto estandar (RTD_TEXT), legible por cualquier app. */
    fun createPlainTextRecord(text: String): NdefRecord {
        val lang = Locale.getDefault().language.toByteArray(Charset.forName("US-ASCII"))
        val textBytes = text.toByteArray(Charset.forName("UTF-8"))
        val payload = ByteArray(1 + lang.size + textBytes.size)
        payload[0] = lang.size.toByte()
        System.arraycopy(lang, 0, payload, 1, lang.size)
        System.arraycopy(textBytes, 0, payload, 1 + lang.size, textBytes.size)

        return NdefRecord(
            NdefRecord.TNF_WELL_KNOWN,
            NdefRecord.RTD_TEXT,
            ByteArray(0),
            payload
        )
    }

    /**
     * Crea el mensaje NDEF de una accion Philips Hue marcado como etiqueta propia.
     */
    fun createHueActionRecord(command: HueActionCommand): NdefMessage = buildAppTagMessage(
        AppTagPayload(
            type = AppTagPayload.Type.HUE,
            lightId = command.lightId,
            action = command.action
        ),
        NdefRecord.createMime(
            MIME_HUE_ACTION,
            command.toPayload().toByteArray(Charset.forName("UTF-8"))
        )
    )

    /** Android Application Record: fuerza la apertura de esta app al leer la etiqueta. */
    fun createAppRecord(): NdefRecord = NdefRecord.createApplicationRecord(APP_PACKAGE)

    fun writeNdefMessage(tag: Tag, message: NdefMessage): Boolean {
        try {
            val ndef = Ndef.get(tag)
            if (ndef != null) {
                ndef.connect()
                try {
                    if (!ndef.isWritable) return false
                    if (ndef.maxSize < message.toByteArray().size) return false
                    ndef.writeNdefMessage(message)
                    return true
                } finally {
                    ndef.close()
                }
            } else {
                val formatable = NdefFormatable.get(tag) ?: return false
                formatable.connect()
                try {
                    formatable.format(message)
                    return true
                } finally {
                    formatable.close()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return false
    }

    /** Borra el contenido NDEF escribiendo un mensaje vacio (la etiqueta queda formateada y vacia). */
    fun eraseNdefMessage(tag: Tag): Boolean {
        try {
            val ndef = Ndef.get(tag) ?: return false
            ndef.connect()
            try {
                if (!ndef.isWritable) return false
                ndef.writeNdefMessage(NdefMessage(arrayOf()))
                return true
            } finally {
                ndef.close()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return false
    }

    /** Formatea la etiqueta como NDEF si aun no lo esta (contenido vacio). */
    fun formatNdef(tag: Tag): Boolean {
        try {
            val ndef = Ndef.get(tag)
            if (ndef != null) {
                // Ya es NDEF: formatear equivale a dejarla vacia.
                return eraseNdefMessage(tag)
            }
            val formatable = NdefFormatable.get(tag) ?: return false
            formatable.connect()
            try {
                formatable.format(NdefMessage(arrayOf()))
                return true
            } finally {
                formatable.close()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return false
    }

    /** Devuelve informacion legible de la etiqueta para la pantalla de herramientas. */
    fun readTagInfo(tag: Tag): TagInfo {
        val techList = tag.techList.map { it.substringAfterLast('.') }
        val uid = tag.id.joinToString(":") { "%02X".format(it) }

        val ndef = Ndef.get(tag)
        if (ndef != null) {
            var isWritable = false
            var maxSize = 0
            var usedSize = 0
            var message: NdefMessage? = null
            try {
                ndef.connect()
                isWritable = ndef.isWritable
                maxSize = ndef.maxSize
                message = ndef.ndefMessage
                usedSize = message?.toByteArray()?.size ?: 0
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                try {
                    ndef.close()
                } catch (_: Exception) {
                }
            }
            return TagInfo(
                uid = uid,
                technologies = techList,
                isNdef = true,
                isWritable = isWritable,
                maxSize = maxSize,
                usedSize = usedSize,
                type = ndef.type,
                canFormat = false,
                records = message?.let { parseNdefMessage(it) } ?: emptyList()
            )
        }

        val canFormat = NdefFormatable.get(tag) != null
        val type = when {
            MifareUltralight.get(tag) != null -> "Mifare Ultralight"
            MifareClassic.get(tag) != null -> "Mifare Classic"
            else -> "Desconocido"
        }
        return TagInfo(
            uid = uid,
            technologies = techList,
            isNdef = false,
            isWritable = canFormat,
            maxSize = 0,
            usedSize = 0,
            type = type,
            canFormat = canFormat,
            records = emptyList()
        )
    }

    fun parseNdefMessage(message: NdefMessage): List<NfcParsedRecord> {
        val records = mutableListOf<NfcParsedRecord>()
        for (record in message.records) {
            try {
                when {
                    record.tnf == NdefRecord.TNF_WELL_KNOWN && java.util.Arrays.equals(record.type, NdefRecord.RTD_TEXT) -> {
                        val payload = record.payload
                        val textEncoding = if ((payload[0].toInt() and 128) == 0) Charset.forName("UTF-8") else Charset.forName("UTF-16")
                        val langCodeLen = payload[0].toInt() and 63
                        val text = String(payload, 1 + langCodeLen, payload.size - 1 - langCodeLen, textEncoding)
                        records.add(NfcParsedRecord.Text(text))
                    }
                    record.tnf == NdefRecord.TNF_WELL_KNOWN && java.util.Arrays.equals(record.type, NdefRecord.RTD_URI) -> {
                        val uri = record.toUri()
                        if (uri != null) {
                            val uriString = uri.toString()
                            when {
                                uriString.startsWith("tel:") -> records.add(NfcParsedRecord.Phone(uriString.removePrefix("tel:")))
                                uriString.startsWith("mailto:") -> records.add(NfcParsedRecord.Email(uriString.removePrefix("mailto:")))
                                else -> records.add(NfcParsedRecord.Uri(uriString))
                            }
                        }
                    }
                    record.tnf == NdefRecord.TNF_MIME_MEDIA && String(record.type, Charset.forName("UTF-8")) == MIME_HUE_ACTION -> {
                        val payloadStr = String(record.payload, Charset.forName("UTF-8"))
                        records.add(NfcParsedRecord.HueAction(payloadStr))
                    }
                    record.tnf == NdefRecord.TNF_MIME_MEDIA && String(record.type, Charset.forName("UTF-8")) == AppTagPayload.MIME -> {
                        // Marca interna de la app: se ignora en la presentacion,
                        // el contenido real viene en los registros siguientes.
                    }
                    record.tnf == NdefRecord.TNF_EXTERNAL_TYPE -> {
                        // Android Application Record: se ignora en la presentacion
                    }
                    else -> {
                        val payloadStr = String(record.payload, Charset.forName("UTF-8"))
                        if (payloadStr.isNotBlank()) records.add(NfcParsedRecord.Generic(payloadStr))
                    }
                }
            } catch (e: Exception) {
                records.add(NfcParsedRecord.Generic("Error parsing record"))
            }
        }
        return records
    }

    private const val APP_PACKAGE = "com.devaldo.utilidadnfc"
}

data class TagInfo(
    val uid: String,
    val technologies: List<String>,
    val isNdef: Boolean,
    val isWritable: Boolean,
    val maxSize: Int,
    val usedSize: Int,
    val type: String,
    val canFormat: Boolean,
    val records: List<NfcParsedRecord>
)

sealed class NfcParsedRecord {
    data class Text(val content: String) : NfcParsedRecord()
    data class Uri(val url: String) : NfcParsedRecord()
    data class Phone(val number: String) : NfcParsedRecord()
    data class Email(val email: String) : NfcParsedRecord()
    data class HueAction(val rawData: String) : NfcParsedRecord()
    data class Generic(val data: String) : NfcParsedRecord()
}
