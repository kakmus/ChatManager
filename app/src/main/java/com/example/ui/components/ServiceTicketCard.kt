package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ServiceTicketRepository
import com.example.model.AppSettings
import com.example.model.ServiceTicketDefaults
import com.example.viewmodel.ServiceTicketTestUiState

@Composable
fun ServiceTicketCard(
    settings: AppSettings,
    testState: ServiceTicketTestUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onSaveBaseUrl: (String) -> Unit,
    onTestConnection: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var draftUrl by rememberSaveable(settings.serviceTicketBaseUrl) {
        mutableStateOf(settings.serviceTicketBaseUrl)
    }

    val urlValidation = remember(draftUrl) {
        ServiceTicketRepository.validateAndNormalizeBaseUrl(draftUrl)
    }
    val validationError = urlValidation.exceptionOrNull()?.message
    val normalizedDraft = urlValidation.getOrNull()
    val hasChanges = normalizedDraft != null && normalizedDraft != settings.serviceTicketBaseUrl

    SectionCard(modifier = modifier) {
        SectionHeader(
            title = "Data Status Servis",
            icon = Icons.Filled.Build
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Text(
                    text = "Cek status servis",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Baca status tiket SRV-... dari tickets.json (cache 10 menit).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = settings.serviceTicketEnabled,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("switch_service_ticket_enabled")
            )
        }

        OutlinedTextField(
            value = draftUrl,
            onValueChange = { draftUrl = it },
            label = { Text("Alamat data servis") },
            placeholder = { Text(ServiceTicketDefaults.DEFAULT_BASE_URL) },
            singleLine = true,
            isError = validationError != null,
            textStyle = MaterialTheme.typography.labelMedium,
            supportingText = {
                val text = when {
                    validationError != null -> validationError
                    hasChanges -> "Akan dirapikan menjadi: $normalizedDraft"
                    else -> "Hanya HTTPS domain *.github.io (tanpa token)."
                }
                Text(
                    text = text,
                    color = if (validationError != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("service_ticket_url_input")
        )

        if (draftUrl.trim() != ServiceTicketDefaults.DEFAULT_BASE_URL) {
            TextButton(
                onClick = { draftUrl = ServiceTicketDefaults.DEFAULT_BASE_URL },
                modifier = Modifier.testTag("service_ticket_reset_default_button")
            ) {
                Text("Gunakan alamat bawaan")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { onTestConnection(draftUrl) },
                enabled = !testState.isTesting,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("service_ticket_test_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (testState.isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Menguji…", maxLines = 1)
                } else {
                    Icon(
                        imageVector = Icons.Filled.NetworkCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Tes koneksi", maxLines = 1)
                }
            }

            Button(
                onClick = { onSaveBaseUrl(draftUrl) },
                enabled = validationError == null,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("service_ticket_save_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Save,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Simpan", maxLines = 1)
            }
        }

        AnimatedVisibility(visible = !testState.message.isNullOrBlank()) {
            if (!testState.message.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("service_ticket_test_result"),
                    shape = RoundedCornerShape(12.dp),
                    color = if (testState.isSuccess) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    border = BorderStroke(
                        1.dp,
                        if (testState.isSuccess) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (testState.isSuccess) {
                                Icons.Filled.CheckCircle
                            } else {
                                Icons.Filled.ErrorOutline
                            },
                            contentDescription = null,
                            tint = if (testState.isSuccess) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = testState.message,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = if (testState.isSuccess) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = !testState.warningMessage.isNullOrBlank()) {
            if (!testState.warningMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("service_ticket_stale_warning"),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = testState.warningMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }

        Text(
            text = "Mengambil tickets.json dan menyertakan tautan ?kode=... tanpa mengirim token. Mengubah alamat akan menghapus cache lokal.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
