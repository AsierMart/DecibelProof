package com.asiermart.decibelproof.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asiermart.decibelproof.R
import com.asiermart.decibelproof.data.UserSettings
import com.asiermart.decibelproof.service.NightWatchRuntimeState
import com.asiermart.decibelproof.ui.theme.AcousticTeal
import com.asiermart.decibelproof.ui.theme.SlateSurface
import com.asiermart.decibelproof.ui.theme.WarningAmber
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: UserSettings,
    runtimeState: NightWatchRuntimeState,
    isPro: Boolean,
    onOffsetChanged: (Double) -> Unit,
    onSelectProfile: (String) -> Unit,
    onAddProfile: (String, Double) -> Unit,
    onLocationLabelChanged: (String) -> Unit,
    onOpenPaywall: () -> Unit,
    onRestorePurchases: () -> Unit
) {
    var showAddProfileDialog by remember { mutableStateOf(false) }
    val currentDb = runtimeState.snapshot.currentDb
    val offset = settings.activeCalibrationOffsetDb

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        // Pro Status / Upgrade Card (NO Demo unlock buttons!)
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = AcousticTeal
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isPro) {
                            stringResource(R.string.settings_pro_active)
                        } else {
                            stringResource(R.string.settings_free_tier)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (!isPro) {
                    Text(
                        text = stringResource(R.string.settings_upgrade_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpenPaywall, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.settings_upgrade_cta))
                        }
                        OutlinedButton(onClick = onRestorePurchases) {
                            Text(stringResource(R.string.paywall_restore))
                        }
                    }
                }
            }
        }

        // Calibration Assistant Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = AcousticTeal)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.calibration_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = stringResource(R.string.calibration_guide),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Calibration profiles row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    settings.calibrationProfiles.forEach { prof ->
                        FilterChip(
                            selected = prof.id == settings.activeCalibrationProfileId,
                            onClick = { onSelectProfile(prof.id) },
                            label = { Text("${prof.name} (${String.format(Locale.US, "%+.1f", prof.offsetDb)})") }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            if (isPro) showAddProfileDialog = true else onOpenPaywall()
                        }
                    ) {
                        Icon(
                            imageVector = if (isPro) Icons.Default.Add else Icons.Default.Lock,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.calibration_add_profile))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(
                            R.string.calibration_live_reading,
                            String.format(Locale.US, "%.1f dB", currentDb)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = AcousticTeal
                    )
                    Text(
                        text = String.format(Locale.US, "Offset: %+.1f dB", offset),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = WarningAmber
                    )
                }

                Slider(
                    value = offset.toFloat(),
                    onValueChange = { onOffsetChanged((it * 2).toInt() / 2.0) },
                    valueRange = -20f..20f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            // Align current live uncalibrated reading to a quiet bedroom reference (30 dBA)
                            if (currentDb > 0.0) {
                                val uncalibrated = currentDb - offset
                                onOffsetChanged(((30.0 - uncalibrated) * 2).toInt() / 2.0)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.calibration_quiet_room_btn))
                    }
                    TextButton(onClick = { onOffsetChanged(0.0) }) {
                        Text(stringResource(R.string.calibration_reset_btn))
                    }
                }
            }
        }

        // Report Header Metadata (Optional Address / Apartment Label)
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_report_location_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = settings.locationLabel,
                    onValueChange = onLocationLabelChanged,
                    placeholder = { Text(stringResource(R.string.settings_report_location_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Transparent Orientation & Privacy Disclaimer
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Info, contentDescription = null, tint = WarningAmber)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.settings_disclaimer_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.pdf_disclaimer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_offline_guarantee),
                        style = MaterialTheme.typography.labelMedium,
                        color = AcousticTeal
                    )
                }
            }
        }
    }

    if (showAddProfileDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddProfileDialog = false },
            title = { Text(stringResource(R.string.calibration_add_profile)) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.calibration_profile_name_hint)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onAddProfile(newName, offset)
                        showAddProfileDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddProfileDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
