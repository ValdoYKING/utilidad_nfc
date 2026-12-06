package com.devaldo.utilidadnfc

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.devaldo.utilidadnfc.notify.TagNotifier
import com.devaldo.utilidadnfc.ui.MainScreen
import com.devaldo.utilidadnfc.ui.theme.UtilidadNFCTheme

class MainActivity : ComponentActivity() {

    private var nfcAdapter: NfcAdapter? = null
    private var pendingIntent: PendingIntent? = null

    var currentTag by mutableStateOf<Tag?>(null)
        private set

    var currentNdefMessages by mutableStateOf<Array<NdefMessage>?>(null)
        private set

    /**
     * Se incrementa en cada lectura de etiqueta. Permite que la UI reaccione
     * aunque se acerque dos veces la misma etiqueta (mismo Tag y mismo contenido),
     * evitando que queden datos de una lectura anterior en pantalla.
     */
    var scanId by mutableStateOf(0L)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Canal de notificaciones + solicitud del permiso (Android 13+).
        TagNotifier.ensureChannel(this)
        requestNotificationPermissionIfNeeded()

        nfcAdapter = NfcAdapter.getDefaultAdapter(this)

        val intentFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }

        pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            intentFlag
        )

        handleNfcIntent(intent)

        setContent {
            UtilidadNFCTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(
                        currentTag = currentTag,
                        currentNdefMessages = currentNdefMessages,
                        scanId = scanId,
                        onTagConsumed = {
                            currentTag = null
                            currentNdefMessages = null
                        }
                    )
                }
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Si se deniega, simplemente no se muestran avisos. */ }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        nfcAdapter?.enableForegroundDispatch(this, pendingIntent, null, null)
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableForegroundDispatch(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNfcIntent(intent)
    }

    private fun handleNfcIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (NfcAdapter.ACTION_TAG_DISCOVERED == action ||
            NfcAdapter.ACTION_TECH_DISCOVERED == action ||
            NfcAdapter.ACTION_NDEF_DISCOVERED == action
        ) {
            val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
            }
            currentTag = tag

            val rawMessages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
            }

            var messages = rawMessages?.filterIsInstance<NdefMessage>()?.toTypedArray()

            // Si el intent no trae los mensajes NDEF (p. ej. ACTION_TAG_DISCOVERED
            // de una etiqueta vacia o desconocida) los leemos directamente del Tag.
            // Asi distinguimos "etiqueta vacia" de "sin datos nuevos".
            if (messages.isNullOrEmpty() && tag != null) {
                messages = readNdefFromTag(tag)
            }

            currentNdefMessages = messages
            // Fuerza la reaccion de la UI en cada escaneo, incluso si es la misma
            // etiqueta con el mismo contenido.
            scanId++
        }
    }

    /** Lee los mensajes NDEF conectandose directamente a la etiqueta. */
    private fun readNdefFromTag(tag: Tag): Array<NdefMessage>? {
        val ndef = Ndef.get(tag) ?: return null
        return try {
            ndef.connect()
            ndef.ndefMessage?.let { arrayOf(it) }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            try {
                ndef.close()
            } catch (_: Exception) {
            }
        }
    }
}
