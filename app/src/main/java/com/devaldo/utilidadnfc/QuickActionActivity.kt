package com.devaldo.utilidadnfc

import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.devaldo.utilidadnfc.data.AppPrefs
import com.devaldo.utilidadnfc.hue.HueRepository
import com.devaldo.utilidadnfc.nfc.HueActionCommand
import com.devaldo.utilidadnfc.nfc.NfcHelper
import com.devaldo.utilidadnfc.nfc.NfcParsedRecord
import com.devaldo.utilidadnfc.ui.PERMISSION_ACCESS_LOCAL_NETWORK
import com.devaldo.utilidadnfc.ui.isLocalNetworkPermissionGranted
import com.devaldo.utilidadnfc.ui.theme.UtilidadNFCTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pantalla ligera que se abre al acercar una etiqueta NFC con accion Philips Hue,
 * incluso si la app principal no estaba abierta. Ejecuta la accion, muestra una
 * animacion y se cierra sola.
 */
class QuickActionActivity : ComponentActivity() {

    private var uiState by mutableStateOf<QuickActionState>(QuickActionState.WaitingTag)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            uiState.let { state ->
                if (state is QuickActionState.PendingCommand) executeCommand(state.command)
            }
        } else {
            uiState = QuickActionState.Failure(
                "Falta el permiso de red local.\nActívalo en Ajustes > Apps > Utilidad NFC > Permisos."
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val command = resolveCommandFromIntent(intent)

        setContent {
            UtilidadNFCTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    QuickActionScreen(
                        state = uiState,
                        onFinished = { finish() }
                    )
                }
            }
        }

        if (command == null) {
            uiState = QuickActionState.WaitingTag
            // Sin accion en el intent: cerramos tras un momento para no dejar
            // una pantalla muerta abierta.
            lifecycleScope.launch {
                delay(2000)
                finish()
            }
        } else {
            runCommand(command)
        }
    }

    private fun runCommand(command: HueActionCommand) {
        if (!isLocalNetworkPermissionGranted(this)) {
            uiState = QuickActionState.PendingCommand(command)
            permissionLauncher.launch(PERMISSION_ACCESS_LOCAL_NETWORK)
            return
        }
        executeCommand(command)
    }

    private fun executeCommand(command: HueActionCommand) {
        uiState = QuickActionState.Executing(command.action)
        val bridgeIp = AppPrefs.getBridgeIp(this)

        lifecycleScope.launch {
            val result = HueRepository.executeCommand(bridgeIp, command)
            result.fold(
                onSuccess = { isOn ->
                    uiState = QuickActionState.Success(isOn)
                },
                onFailure = { error ->
                    uiState = QuickActionState.Failure(
                        error.localizedMessage ?: "No se pudo conectar con el foco."
                    )
                }
            )
            // Dejamos ver la animacion final y cerramos.
            delay(1800)
            finish()
        }
    }

    private fun resolveCommandFromIntent(intent: android.content.Intent?): HueActionCommand? {
        if (intent == null) return null

        // 1) Intento directo por mensaje NDEF
        val rawMessages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
        }
        rawMessages?.filterIsInstance<NdefMessage>()?.forEach { message ->
            NfcHelper.parseNdefMessage(message)
                .filterIsInstance<NfcParsedRecord.HueAction>()
                .firstOrNull()
                ?.let { record -> HueActionCommand.parse(record.rawData)?.let { return it } }
        }

        // 2) Fallback: leer la etiqueta directamente con Ndef
        val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
        if (tag != null) {
            val ndef = android.nfc.tech.Ndef.get(tag)
            if (ndef != null) {
                try {
                    ndef.connect()
                    ndef.ndefMessage?.let { message ->
                        NfcHelper.parseNdefMessage(message)
                            .filterIsInstance<NfcParsedRecord.HueAction>()
                            .firstOrNull()
                            ?.let { record -> HueActionCommand.parse(record.rawData)?.let { return it } }
                    }
                } catch (_: Exception) {
                } finally {
                    try {
                        ndef.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }
        return null
    }
}

sealed class QuickActionState {
    object WaitingTag : QuickActionState()
    data class PendingCommand(val command: HueActionCommand) : QuickActionState()
    data class Executing(val action: HueActionCommand.Action) : QuickActionState()
    data class Success(val isOn: Boolean) : QuickActionState()
    data class Failure(val message: String) : QuickActionState()
}

@Composable
fun QuickActionScreen(state: QuickActionState, onFinished: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")

    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    val glowAlpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow"
    )

    val isSuccess = state is QuickActionState.Success
    val isFailure = state is QuickActionState.Failure
    val isWorking = state is QuickActionState.Executing || state is QuickActionState.PendingCommand

    val accent = when {
        isSuccess -> MaterialTheme.colorScheme.primary
        isFailure -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }

    val title = when (state) {
        is QuickActionState.WaitingTag -> "Acerca una etiqueta NFC"
        is QuickActionState.PendingCommand -> "Permiso requerido"
        is QuickActionState.Executing -> "Cambiando el foco..."
        is QuickActionState.Success -> if (state.isOn) "Foco encendido" else "Foco apagado"
        is QuickActionState.Failure -> "No se pudo ejecutar"
    }

    val subtitle = when (state) {
        is QuickActionState.WaitingTag -> "Esperando una etiqueta con acción Hue"
        is QuickActionState.PendingCommand -> "Concédelo para controlar el foco"
        is QuickActionState.Executing -> "Conectando con el Bridge Philips Hue"
        is QuickActionState.Success -> if (state.isOn) "Philips Hue" else "Philips Hue"
        is QuickActionState.Failure -> state.message
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            // Halo pulsante
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(200.dp)
                        .scale(pulse)
                        .background(accent.copy(alpha = glowAlpha * 0.25f), CircleShape)
                )
                Box(
                    modifier = Modifier
                        .size(140.dp)
                        .scale(pulse)
                        .background(accent.copy(alpha = glowAlpha * 0.45f), CircleShape)
                )
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .background(accent.copy(alpha = 0.9f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(56.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 4.dp
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                isSuccess -> Icons.Default.CheckCircle
                                isFailure -> Icons.Default.ErrorOutline
                                else -> Icons.Default.Lightbulb
                            },
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(40.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(32.dp))

            if (isFailure) {
                Button(onClick = onFinished) {
                    Text("Cerrar")
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Nfc,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Philips Hue · NFC",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
