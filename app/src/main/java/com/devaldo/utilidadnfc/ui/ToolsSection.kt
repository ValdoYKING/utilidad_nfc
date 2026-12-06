package com.devaldo.utilidadnfc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devaldo.utilidadnfc.nfc.NfcParsedRecord
import com.devaldo.utilidadnfc.nfc.TagInfo

@Composable
fun ToolsSection(
    tagInfo: TagInfo?,
    pendingOperationLabel: String,
    statusMessage: String,
    onRequestInfo: () -> Unit,
    onRequestFormat: () -> Unit,
    onRequestErase: () -> Unit,
    onCancelPending: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        SectionHeader(
            icon = Icons.Default.Build,
            title = "Herramientas NFC",
            subtitle = "Inspecciona, formatea o borra tus etiquetas"
        )

        if (pendingOperationLabel.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            PendingBanner(
                label = pendingOperationLabel,
                onCancel = onCancelPending
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        TagToolCard(
            icon = Icons.Default.Info,
            title = "Información de la etiqueta",
            description = "UID, tecnologías, capacidad y contenido actual",
            enabled = pendingOperationLabel.isEmpty(),
            onClick = onRequestInfo
        )

        Spacer(modifier = Modifier.height(12.dp))

        TagToolCard(
            icon = Icons.Default.CleaningServices,
            title = "Formatear etiqueta",
            description = "Deja la etiqueta lista para NDEF y sin contenido",
            enabled = pendingOperationLabel.isEmpty(),
            onClick = onRequestFormat
        )

        Spacer(modifier = Modifier.height(12.dp))

        TagToolCard(
            icon = Icons.Default.DeleteForever,
            title = "Borrar contenido",
            description = "Elimina los datos sin cambiar el formato",
            enabled = pendingOperationLabel.isEmpty(),
            onClick = onRequestErase
        )

        Spacer(modifier = Modifier.height(24.dp))

        if (tagInfo != null) {
            TagInfoCard(tagInfo)
        } else {
            EmptyStateCard(
                text = "Aún no se ha inspeccionado ninguna etiqueta."
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        StatusCard(statusMessage)
    }
}

@Composable
private fun TagToolCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    ElevatedCard(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        color = if (enabled) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TagInfoCard(info: TagInfo) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "Detalles de la etiqueta",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(12.dp))

            InfoRow("UID", info.uid.ifEmpty { "—" })
            InfoRow("Tipo", info.type)
            InfoRow("NDEF", if (info.isNdef) "Sí" else "No (formateable: ${if (info.canFormat) "sí" else "no"})")
            InfoRow("Escribible", if (info.isWritable) "Sí" else "No")
            if (info.maxSize > 0) {
                InfoRow("Capacidad", "${info.usedSize} / ${info.maxSize} bytes")
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (info.usedSize.toFloat() / info.maxSize).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            InfoRow("Tecnologías", info.technologies.joinToString(", "))

            if (info.records.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Contenido (${info.records.size} registro/s)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                info.records.forEach { record ->
                    Text(
                        text = "• ${describeRecord(record)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

private fun describeRecord(record: NfcParsedRecord): String = when (record) {
    is NfcParsedRecord.Text -> "Texto: ${record.content}"
    is NfcParsedRecord.Uri -> "URL: ${record.url}"
    is NfcParsedRecord.Phone -> "Teléfono: ${record.number}"
    is NfcParsedRecord.Email -> "Correo: ${record.email}"
    is NfcParsedRecord.HueAction -> "Acción Hue: ${record.rawData}"
    is NfcParsedRecord.Generic -> "Datos: ${record.data}"
}

@Composable
fun EmptyStateCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Nfc,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun StatusCard(statusMessage: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
fun PendingBanner(label: String, onCancel: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Sensors,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Text(
                    text = "Acerca la etiqueta NFC al teléfono",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            TextButton(onClick = onCancel) {
                Text("Cancelar")
            }
        }
    }
}

@Composable
fun SectionHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
    }
}
