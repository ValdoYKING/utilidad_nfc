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

    fun createUrlRecord(url: String): NdefMessage {
        val record = NdefRecord.createUri(url)
        return NdefMessage(arrayOf(record))
    }

    fun createPhoneRecord(phone: String): NdefMessage {
        val record = NdefRecord.createUri("tel:$phone")
        return NdefMessage(arrayOf(record))
    }

    fun createEmailRecord(email: String): NdefMessage {
        val record = NdefRecord.createUri("mailto:$email")
        return NdefMessage(arrayOf(record))
    }

    fun createTextRecord(text: String): NdefMessage {
        val lang = Locale.getDefault().language.toByteArray(Charset.forName("US-ASCII"))
        val textBytes = text.toByteArray(Charset.forName("UTF-8"))
        val payload = ByteArray(1 + lang.size + textBytes.size)
        payload[0] = lang.size.toByte()
        System.arraycopy(lang, 0, payload, 1, lang.size)
        System.arraycopy(textBytes, 0, payload, 1 + lang.size, textBytes.size)

        val record = NdefRecord(
            NdefRecord.TNF_WELL_KNOWN,
            NdefRecord.RTD_TEXT,
            ByteArray(0),
            payload
        )
        return NdefMessage(arrayOf(record))
    }

    /**
     * Crea el mensaje NDEF de una accion Philips Hue.
     *
     * Incluye un Android Application Record (AAR) al final para que, al acercar la
     * etiqueta, Android abra esta app aunque no este en primer plano: asi la accion
     * se ejecuta "fuera de la app" y solo se muestra la animacion.
     */
    fun createHueActionRecord(command: HueActionCommand): NdefMessage {
        val payloadStr = command.toPayload()
        val record = NdefRecord.createMime(
            MIME_HUE_ACTION,
            payloadStr.toByteArray(Charset.forName("UTF-8"))
        )
        return NdefMessage(arrayOf(record, createAppRecord()))
    }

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
