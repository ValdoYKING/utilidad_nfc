package com.devaldo.utilidadnfc.ui

import android.content.Intent
import android.net.Uri
import android.nfc.NdefMessage
import android.nfc.Tag
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devaldo.utilidadnfc.data.AppPrefs
import com.devaldo.utilidadnfc.hue.HueLight
import com.devaldo.utilidadnfc.hue.HueRepository
import com.devaldo.utilidadnfc.nfc.HueActionCommand
import com.devaldo.utilidadnfc.nfc.NfcHelper
import com.devaldo.utilidadnfc.nfc.NfcParsedRecord
import com.devaldo.utilidadnfc.nfc.PendingTagOperation
import com.devaldo.utilidadnfc.nfc.TagInfo
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    currentTag: Tag?,
    currentNdefMessages: Array<NdefMessage>?,
    scanId: Long,
    onTagConsumed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }

    // Bridge IP settings (compartidas con QuickActionActivity)
    var bridgeIp by remember { mutableStateOf(AppPrefs.getBridgeIp(context)) }

    // Lights list state
    var lightsList by remember { mutableStateOf<List<HueLight>>(emptyList()) }
    var isFetchingLights by remember { mutableStateOf(false) }

    // Write state
    var writeMode by remember { mutableStateOf(WriteType.URL) }
    var urlInput by remember { mutableStateOf("https://www.google.com") }
    var phoneInput by remember { mutableStateOf("5512345678") }
    var emailInput by remember { mutableStateOf("correo@example.com") }
    var textInput by remember { mutableStateOf("Hola desde Utilidad NFC") }

    // Hue Action write state
    var selectedLightId by remember { mutableStateOf(HueRepository.FOQUITO_ID) }
    // Toggle por defecto: una misma tarjeta enciende y apaga
    var hueAction by remember { mutableStateOf(HueActionCommand.Action.TOGGLE) }

    // Status message
    var statusMessage by remember { mutableStateOf("Acerca una etiqueta NFC para leer o escribir.") }

    // Operación pendiente sobre la etiqueta (escribir / info / formatear / borrar)
    var pendingOperation by remember { mutableStateOf<PendingTagOperation>(PendingTagOperation.None) }

    // Read records state
    var scannedRecords by remember { mutableStateOf<List<NfcParsedRecord>>(emptyList()) }
    var tagInfo by remember { mutableStateOf<TagInfo?>(null) }

    // --- Permiso de red local (obligatorio desde Android 17 / API 37) ---
    // Sin el, las conexiones al Bridge Hue (192.168.x.x) se descartan y terminan
    // en SocketTimeoutException.
    var hasLocalNetPermission by remember { mutableStateOf(isLocalNetworkPermissionGranted(context)) }
    var fetchRequest by remember { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasLocalNetPermission = granted
        if (granted) {
            statusMessage = "Permiso de red local concedido. Conectando con el Bridge..."
            fetchRequest++
        } else {
            statusMessage = "Permiso de red local DENEGADO. Android 17 bloquea el acceso a 192.168.x.x, " +
                "por eso verás 'SocketTimeoutException'. Actívalo en Ajustes > Apps > Utilidad NFC > Permisos > " +
                "Dispositivos cercanos."
        }
    }

    // Pide el permiso si falta; si ya esta concedido, solo recarga los focos
    val requestLocalNetworkAccess: () -> Unit = {
        if (hasLocalNetPermission) {
            fetchRequest++
        } else {
            statusMessage = "Solicitando permiso de red local para alcanzar el Bridge Philips Hue..."
            permissionLauncher.launch(PERMISSION_ACCESS_LOCAL_NETWORK)
        }
    }

    // Fetch lights function
    val fetchLights: () -> Unit = { requestLocalNetworkAccess() }

    // Ejecuta la peticion de focos cada vez que se incrementa fetchRequest
    LaunchedEffect(fetchRequest, hasLocalNetPermission) {
        if (fetchRequest == 0 || !hasLocalNetPermission) return@LaunchedEffect
        isFetchingLights = true
        val res = HueRepository.getLights(bridgeIp)
        if (res.isSuccess) {
            lightsList = res.getOrDefault(emptyList())
            if (lightsList.isNotEmpty() && lightsList.none { it.id == selectedLightId }) {
                selectedLightId = lightsList[0].id
            }
            statusMessage = "Focos cargados correctamente (${lightsList.size} encontrados)."
        } else {
            statusMessage = "Error al obtener focos: ${res.exceptionOrNull()?.localizedMessage}"
        }
        isFetchingLights = false
    }

    // Initial fetch of lights
    LaunchedEffect(Unit) {
        requestLocalNetworkAccess()
    }

    // Handle incoming tag
    // scanId garantiza que se reaccione en CADA escaneo, aunque sea la misma
    // etiqueta con el mismo contenido (o una etiqueta vacia sin mensajes NDEF).
    LaunchedEffect(scanId, currentTag, currentNdefMessages) {
        if (currentTag != null) {
            val operation = pendingOperation
            // Limpiamos los datos de la lectura anterior antes de procesar la nueva,
            // para que una etiqueta vacia no muestre el contenido previo.
            if (operation is PendingTagOperation.None) {
                scannedRecords = emptyList()
            }
            if (operation is PendingTagOperation.Write) {
                val success = NfcHelper.writeNdefMessage(currentTag, operation.message)
                statusMessage = if (success) {
                    Toast.makeText(context, "Escritura NFC exitosa", Toast.LENGTH_SHORT).show()
                    "¡Etiqueta escrita exitosamente!"
                } else {
                    Toast.makeText(context, "Error al escribir", Toast.LENGTH_SHORT).show()
                    "Error al escribir en la etiqueta NFC. Verifica que sea escribible y tenga capacidad suficiente."
                }
                pendingOperation = PendingTagOperation.None
                onTagConsumed()
            } else if (operation is PendingTagOperation.Info) {
                tagInfo = NfcHelper.readTagInfo(currentTag)
                statusMessage = "Información de la etiqueta leída correctamente."
                pendingOperation = PendingTagOperation.None
                onTagConsumed()
            } else if (operation is PendingTagOperation.Format) {
                val success = NfcHelper.formatNdef(currentTag)
                statusMessage = if (success) "Etiqueta formateada y vacía." else "No se pudo formatear la etiqueta."
                Toast.makeText(context, if (success) "Etiqueta formateada" else "Error al formatear", Toast.LENGTH_SHORT).show()
                pendingOperation = PendingTagOperation.None
                if (success) tagInfo = NfcHelper.readTagInfo(currentTag)
                onTagConsumed()
            } else if (operation is PendingTagOperation.Erase) {
                val success = NfcHelper.eraseNdefMessage(currentTag)
                statusMessage = if (success) "Contenido borrado de la etiqueta." else "No se pudo borrar: la etiqueta puede estar bloqueada."
                Toast.makeText(context, if (success) "Contenido borrado" else "Error al borrar", Toast.LENGTH_SHORT).show()
                pendingOperation = PendingTagOperation.None
                if (success) tagInfo = NfcHelper.readTagInfo(currentTag)
                onTagConsumed()
            } else {
                val messages = currentNdefMessages
                if (messages.isNullOrEmpty()) {
                    // Etiqueta vacia o sin NDEF: limpiamos cualquier contenido previo.
                    scannedRecords = emptyList()
                    statusMessage = "Etiqueta vacía: no contiene datos NDEF. " +
                        "Usa la pestaña 'Escribir' para grabar contenido."
                } else {
                    val parsed = mutableListOf<NfcParsedRecord>()
                    for (msg in messages) {
                        parsed.addAll(NfcHelper.parseNdefMessage(msg))
                    }
                    scannedRecords = parsed
                    statusMessage = if (parsed.isEmpty()) {
                        "Etiqueta vacía: no contiene registros legibles."
                    } else {
                        "¡Etiqueta leída con éxito! (${parsed.size} registros)"
                    }

                    // Check if any record is a Hue Action
                    for (rec in parsed) {
                        if (rec is NfcParsedRecord.HueAction) {
                            val command = HueActionCommand.parse(rec.rawData) ?: continue
                            if (!hasLocalNetPermission) {
                                statusMessage = "Permiso de red local requerido para ejecutar la acción Hue. " +
                                    "Concédelo en la pestaña 'Focos Hue'."
                                permissionLauncher.launch(PERMISSION_ACCESS_LOCAL_NETWORK)
                                continue
                            }
                            scope.launch {
                                statusMessage = "Ejecutando acción Hue..."
                                val res = HueRepository.executeCommand(bridgeIp, command)
                                if (res.isSuccess) {
                                    val finalState = res.getOrDefault(false)
                                    statusMessage = "¡Foco ${if (finalState) "encendido" else "apagado"}!"
                                    Toast.makeText(context, "Foco actualizado", Toast.LENGTH_SHORT).show()
                                    fetchLights()
                                } else {
                                    statusMessage = "Error Hue: ${res.exceptionOrNull()?.localizedMessage}"
                                    Toast.makeText(context, "Error conectando al Bridge", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }
                onTagConsumed()
            }
        }
    }

    Scaffold(
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Utilidad NFC",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Philips Hue",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                },
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Nfc, contentDescription = "Leer") },
                    label = { Text("Leer") },
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Edit, contentDescription = "Escribir") },
                    label = { Text("Escribir") },
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Lightbulb, contentDescription = "Focos") },
                    label = { Text("Focos") },
                    selected = selectedTab == 2,
                    onClick = {
                        selectedTab = 2
                        fetchLights()
                    }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Default.Build, contentDescription = "Herramientas") },
                    label = { Text("Herramientas") },
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when (selectedTab) {
                0 -> ReadSection(
                    statusMessage = statusMessage,
                    scannedRecords = scannedRecords,
                    onOpenUrl = { url ->
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(context, "No se pudo abrir la URL", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onCallPhone = { phone ->
                        try {
                            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(context, "No se pudo marcar", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onSendEmail = { email ->
                        try {
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(context, "No se pudo abrir correo", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onTriggerHue = { lightId, turnOn ->
                        scope.launch {
                            statusMessage = "Cambiando estado del foco..."
                            val res = HueRepository.setLightState(bridgeIp, lightId, turnOn)
                            if (res.isSuccess) {
                                statusMessage = "¡Foco ${if (turnOn) "encendido" else "apagado"} con éxito!"
                                Toast.makeText(context, "Foco actualizado", Toast.LENGTH_SHORT).show()
                                fetchLights()
                            } else {
                                statusMessage = "Error Hue: ${res.exceptionOrNull()?.localizedMessage}"
                                Toast.makeText(context, "Error Bridge", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
                1 -> WriteSection(
                    writeMode = writeMode,
                    onWriteModeChanged = { writeMode = it },
                    urlInput = urlInput,
                    onUrlChanged = { urlInput = it },
                    phoneInput = phoneInput,
                    onPhoneChanged = { phoneInput = it },
                    emailInput = emailInput,
                    onEmailChanged = { emailInput = it },
                    textInput = textInput,
                    onTextChanged = { textInput = it },
                    lightsList = lightsList,
                    selectedLightId = selectedLightId,
                    onSelectedLightChanged = { selectedLightId = it },
                    hueAction = hueAction,
                    onHueActionChanged = { hueAction = it },
                    isWaitingForTag = pendingOperation is PendingTagOperation.Write,
                    statusMessage = statusMessage,
                    onStartWrite = {
                        val msg = when (writeMode) {
                            WriteType.URL -> NfcHelper.createUrlRecord(urlInput)
                            WriteType.PHONE -> NfcHelper.createPhoneRecord(phoneInput)
                            WriteType.EMAIL -> NfcHelper.createEmailRecord(emailInput)
                            WriteType.TEXT -> NfcHelper.createTextRecord(textInput)
                            WriteType.HUE_ACTION -> NfcHelper.createHueActionRecord(
                                HueActionCommand(selectedLightId, hueAction)
                            )
                        }
                        pendingOperation = PendingTagOperation.Write(msg)
                        statusMessage = "📱 Por favor, acerque una etiqueta NFC para escribir..."
                    }
                )
                2 -> ActionsHueSection(
                    bridgeIp = bridgeIp,
                    onBridgeIpChanged = {
                        bridgeIp = it
                        AppPrefs.setBridgeIp(context, it)
                    },
                    lightsList = lightsList,
                    isFetching = isFetchingLights,
                    hasLocalNetworkPermission = hasLocalNetPermission,
                    onRequestLocalNetworkPermission = {
                        permissionLauncher.launch(PERMISSION_ACCESS_LOCAL_NETWORK)
                    },
                    onRefresh = fetchLights,
                    onToggleLight = { lightId, turnOn ->
                        if (!hasLocalNetPermission) {
                            statusMessage = "Permiso de red local requerido para controlar el foco. " +
                                "Concédelo arriba con el botón 'Conceder permiso de red local'."
                            permissionLauncher.launch(PERMISSION_ACCESS_LOCAL_NETWORK)
                        } else {
                            scope.launch {
                                statusMessage = "Actualizando foco..."
                                val res = HueRepository.setLightState(bridgeIp, lightId, turnOn)
                                if (res.isSuccess) {
                                    statusMessage = "¡Foco ${if (turnOn) "encendido" else "apagado"} con éxito!"
                                    Toast.makeText(context, "Foco actualizado", Toast.LENGTH_SHORT).show()
                                    fetchLights()
                                } else {
                                    statusMessage = "Error Bridge IP: ${res.exceptionOrNull()?.localizedMessage}"
                                    Toast.makeText(context, "Verifica la IP del Bridge", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    statusMessage = statusMessage
                )
                3 -> ToolsSection(
                    tagInfo = tagInfo,
                    pendingOperationLabel = if (pendingOperation.requiresTag) pendingOperation.label else "",
                    statusMessage = statusMessage,
                    onRequestInfo = {
                        pendingOperation = PendingTagOperation.Info
                        statusMessage = "Acerca la etiqueta NFC para leer su información."
                    },
                    onRequestFormat = {
                        pendingOperation = PendingTagOperation.Format
                        statusMessage = "Acerca la etiqueta NFC para formatearla."
                    },
                    onRequestErase = {
                        pendingOperation = PendingTagOperation.Erase
                        statusMessage = "Acerca la etiqueta NFC para borrar su contenido."
                    },
                    onCancelPending = {
                        pendingOperation = PendingTagOperation.None
                        statusMessage = "Operación cancelada."
                    }
                )
            }
        }
    }
}

enum class WriteType {
    URL, PHONE, EMAIL, TEXT, HUE_ACTION
}

@Composable
private fun WriteTypeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
    )
}

@Composable
fun ReadSection(
    statusMessage: String,
    scannedRecords: List<NfcParsedRecord>,
    onOpenUrl: (String) -> Unit,
    onCallPhone: (String) -> Unit,
    onSendEmail: (String) -> Unit,
    onTriggerHue: (String, Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        SectionHeader(
            icon = Icons.Default.Sensors,
            title = "Lector NFC",
            subtitle = "Acerca una etiqueta para ver su contenido"
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Tarjeta de estado destacada
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        ) {
            Row(
                modifier = Modifier.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Nfc,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        if (scannedRecords.isEmpty()) {
            EmptyStateCard(text = "Sin lecturas todavía. Acerca una etiqueta NFC al teléfono.")
        } else {
            Text(
                text = "Contenido de la etiqueta",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(12.dp))

            scannedRecords.forEach { record ->
                RecordCard(record, onOpenUrl, onCallPhone, onSendEmail, onTriggerHue)
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun RecordCard(
    record: NfcParsedRecord,
    onOpenUrl: (String) -> Unit,
    onCallPhone: (String) -> Unit,
    onSendEmail: (String) -> Unit,
    onTriggerHue: (String, Boolean) -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            val (icon, label) = when (record) {
                is NfcParsedRecord.Text -> Icons.AutoMirrored.Filled.Notes to "Texto"
                is NfcParsedRecord.Uri -> Icons.Default.Link to "URL"
                is NfcParsedRecord.Phone -> Icons.Default.Phone to "Teléfono"
                is NfcParsedRecord.Email -> Icons.Default.Email to "Correo"
                is NfcParsedRecord.HueAction -> Icons.Default.Lightbulb to "Acción Hue"
                is NfcParsedRecord.Generic -> Icons.Default.DataObject to "Genérico"
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(label, fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (record) {
                is NfcParsedRecord.Text -> Text(record.content)
                is NfcParsedRecord.Uri -> {
                    Text(record.url, color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    FilledTonalButton(onClick = { onOpenUrl(record.url) }) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Abrir URL")
                    }
                }
                is NfcParsedRecord.Phone -> {
                    Text(record.number, color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    FilledTonalButton(onClick = { onCallPhone(record.number) }) {
                        Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Llamar")
                    }
                }
                is NfcParsedRecord.Email -> {
                    Text(record.email, color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    FilledTonalButton(onClick = { onSendEmail(record.email) }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Enviar correo")
                    }
                }
                is NfcParsedRecord.HueAction -> {
                    val command = HueActionCommand.parse(record.rawData)
                    val lightId = command?.lightId ?: HueRepository.FOQUITO_ID
                    val actionLabel = when (command?.action) {
                        HueActionCommand.Action.ON -> "Encender"
                        HueActionCommand.Action.OFF -> "Apagar"
                        else -> "Alternar (encender/apagar)"
                    }
                    Text("Acción guardada: $actionLabel")
                    Text(
                        text = "ID del foco: $lightId",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row {
                        Button(onClick = { onTriggerHue(lightId, true) }) {
                            Icon(Icons.Default.Lightbulb, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Encender")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(onClick = { onTriggerHue(lightId, false) }) {
                            Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Apagar")
                        }
                    }
                }
                is NfcParsedRecord.Generic -> Text(record.data)
            }
        }
    }
}

@Composable
fun WriteSection(
    writeMode: WriteType,
    onWriteModeChanged: (WriteType) -> Unit,
    urlInput: String,
    onUrlChanged: (String) -> Unit,
    phoneInput: String,
    onPhoneChanged: (String) -> Unit,
    emailInput: String,
    onEmailChanged: (String) -> Unit,
    textInput: String,
    onTextChanged: (String) -> Unit,
    lightsList: List<HueLight>,
    selectedLightId: String,
    onSelectedLightChanged: (String) -> Unit,
    hueAction: HueActionCommand.Action,
    onHueActionChanged: (HueActionCommand.Action) -> Unit,
    isWaitingForTag: Boolean,
    statusMessage: String,
    onStartWrite: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        SectionHeader(
            icon = Icons.Default.Edit,
            title = "Escribir etiqueta",
            subtitle = "Elige el contenido y acerca la etiqueta"
        )

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Tipo de contenido",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(10.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WriteTypeChip("URL", Icons.Default.Link, writeMode == WriteType.URL) { onWriteModeChanged(WriteType.URL) }
            WriteTypeChip("Teléfono", Icons.Default.Phone, writeMode == WriteType.PHONE) { onWriteModeChanged(WriteType.PHONE) }
            WriteTypeChip("Correo", Icons.Default.Email, writeMode == WriteType.EMAIL) { onWriteModeChanged(WriteType.EMAIL) }
            WriteTypeChip("Texto", Icons.AutoMirrored.Filled.Notes, writeMode == WriteType.TEXT) { onWriteModeChanged(WriteType.TEXT) }
            WriteTypeChip("Acción Hue", Icons.Default.Lightbulb, writeMode == WriteType.HUE_ACTION) { onWriteModeChanged(WriteType.HUE_ACTION) }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Input fields based on writeMode
        when (writeMode) {
            WriteType.URL -> {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = onUrlChanged,
                    label = { Text("URL (ej. https://...)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            WriteType.PHONE -> {
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = onPhoneChanged,
                    label = { Text("Número de Teléfono") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            WriteType.EMAIL -> {
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = onEmailChanged,
                    label = { Text("Correo Electrónico (mailto)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            WriteType.TEXT -> {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = onTextChanged,
                    label = { Text("Texto a escribir") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            WriteType.HUE_ACTION -> {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Acción Philips Hue: Controlar Foco", fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Selecciona el foco a controlar:")
                        Spacer(modifier = Modifier.height(4.dp))

                        if (lightsList.isEmpty()) {
                            Text("No hay focos cargados. Verifica la IP del Bridge en la pestaña 'Focos Hue'.", color = MaterialTheme.colorScheme.error)
                        } else {
                            lightsList.forEach { light ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    RadioButton(
                                        selected = selectedLightId == light.id,
                                        onClick = { onSelectedLightChanged(light.id) }
                                    )
                                    Text("${light.name} (${if (light.isOn) "Encendido" else "Apagado"})")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Acción al escanear:")
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = hueAction == HueActionCommand.Action.TOGGLE,
                                    onClick = { onHueActionChanged(HueActionCommand.Action.TOGGLE) }
                                )
                                Column {
                                    Text("Encender / Apagar (alternar)")
                                    Text(
                                        "La misma tarjeta invierte el estado del foco",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = hueAction == HueActionCommand.Action.ON,
                                    onClick = { onHueActionChanged(HueActionCommand.Action.ON) }
                                )
                                Text("Solo encender (ON)")
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = hueAction == HueActionCommand.Action.OFF,
                                    onClick = { onHueActionChanged(HueActionCommand.Action.OFF) }
                                )
                                Text("Solo apagar (OFF)")
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = onStartWrite,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (isWaitingForTag) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary)
        ) {
            Icon(Icons.Default.Nfc, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (isWaitingForTag) "Esperando etiqueta NFC..." else "Preparar Escritura NFC")
        }

        Spacer(modifier = Modifier.height(16.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = statusMessage,
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun ActionsHueSection(
    bridgeIp: String,
    onBridgeIpChanged: (String) -> Unit,
    lightsList: List<HueLight>,
    isFetching: Boolean,
    hasLocalNetworkPermission: Boolean,
    onRequestLocalNetworkPermission: () -> Unit,
    onRefresh: () -> Unit,
    onToggleLight: (String, Boolean) -> Unit,
    statusMessage: String
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        SectionHeader(
            icon = Icons.Default.Lightbulb,
            title = "Focos Philips Hue",
            subtitle = "${lightsList.size} foco(s) detectado(s) en el Bridge"
        )

        Spacer(modifier = Modifier.height(20.dp))

        if (!hasLocalNetworkPermission) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Falta el permiso de red local",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Desde Android 17 la app no puede conectarse a direcciones 192.168.x.x " +
                            "(tu Bridge Hue) sin el permiso ACCESS_LOCAL_NETWORK. Sin él verás " +
                            "'SocketTimeoutException: failed to connect'.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = onRequestLocalNetworkPermission) {
                        Text("Conceder permiso de red local")
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        OutlinedTextField(
            value = bridgeIp,
            onValueChange = onBridgeIpChanged,
            label = { Text("IP del Bridge Philips Hue") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            leadingIcon = { Icon(Icons.Default.Router, contentDescription = null) },
            supportingText = { Text("Ejemplo: 192.168.1.150") }
        )

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = onRefresh,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(16.dp),
            enabled = !isFetching
        ) {
            if (isFetching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text("Actualizando...")
            } else {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text("Listar focos")
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        if (lightsList.isEmpty()) {
            EmptyStateCard(text = "No se encontraron focos. Verifica la IP del Bridge y pulsa 'Listar focos'.")
        } else {
            Text(
                text = "Focos disponibles",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(12.dp))

            lightsList.forEach { light ->
                LightCard(light = light, onToggle = onToggleLight)
                Spacer(modifier = Modifier.height(10.dp))
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        StatusCard(statusMessage)
    }
}

@Composable
private fun LightCard(light: HueLight, onToggle: (String, Boolean) -> Unit) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (light.isOn) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(
                        color = if (light.isOn) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (light.isOn) Icons.Default.Lightbulb else Icons.Default.PowerSettingsNew,
                    contentDescription = null,
                    tint = if (light.isOn) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(light.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    text = if (light.isOn) "Encendido" else "Apagado",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = light.isOn,
                onCheckedChange = { checked -> onToggle(light.id, checked) }
            )
        }
    }
}
