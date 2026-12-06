package com.devaldo.utilidadnfc.nfc

/**
 * Comando grabado en la etiqueta NFC.
 *
 * Formato del payload (dentro del registro MIME application/vnd.devaldo.hueaction):
 *
 *     HUE_ACTION:<lightId>:<accion>
 *
 * donde <accion> puede ser:
 *  - "ON"     -> siempre encender
 *  - "OFF"    -> siempre apagar
 *  - "TOGGLE" -> invertir el estado actual (una misma tarjeta enciende y apaga)
 *
 * Se aceptan tambien "true"/"false" de versiones anteriores para no romper
 * etiquetas ya grabadas.
 */
data class HueActionCommand(
    val lightId: String,
    val action: Action
) {

    enum class Action {
        ON, OFF, TOGGLE;

        companion object {
            fun from(raw: String): Action? = when (raw.trim().uppercase()) {
                "ON", "TRUE", "ENCENDER" -> ON
                "OFF", "FALSE", "APAGAR" -> OFF
                "TOGGLE", "SWITCH", "ALTERNAR" -> TOGGLE
                else -> null
            }
        }
    }

    fun toPayload(): String = "$PREFIX:$lightId:${action.name}"

    companion object {
        const val PREFIX = "HUE_ACTION"

        fun parse(raw: String): HueActionCommand? {
            val parts = raw.split(":")
            if (parts.size < 2) return null
            val lightId = parts[1].trim()
            if (lightId.isEmpty()) return null
            val action = if (parts.size >= 3) {
                Action.from(parts[2]) ?: Action.TOGGLE
            } else {
                // Etiquetas antiguas sin accion: comportamiento por defecto
                Action.TOGGLE
            }
            return HueActionCommand(lightId, action)
        }
    }
}
