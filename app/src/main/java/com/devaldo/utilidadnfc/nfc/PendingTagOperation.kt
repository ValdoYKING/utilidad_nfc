package com.devaldo.utilidadnfc.nfc

import android.nfc.NdefMessage

/**
 * Operacion que la app queda esperando al acercar una etiqueta NFC.
 */
sealed class PendingTagOperation {

    /** No hay operacion pendiente: al acercar una etiqueta solo se lee. */
    object None : PendingTagOperation()

    /** Grabar un mensaje NDEF concreto. */
    data class Write(val message: NdefMessage) : PendingTagOperation()

    /** Mostrar la informacion tecnica de la etiqueta. */
    object Info : PendingTagOperation()

    /** Formatear como NDEF dejandola vacia. */
    object Format : PendingTagOperation()

    /** Borrar el contenido NDEF conservando el formateo. */
    object Erase : PendingTagOperation()

    val requiresTag: Boolean
        get() = this !is None

    val label: String
        get() = when (this) {
            is None -> ""
            is Write -> "Escribir contenido"
            is Info -> "Leer informacion"
            is Format -> "Formatear etiqueta"
            is Erase -> "Borrar contenido"
        }
}
