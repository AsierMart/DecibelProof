package com.asiermart.decibelproof.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asiermart.decibelproof.R
import com.asiermart.decibelproof.data.UserSettings
import com.asiermart.decibelproof.dsp.WhoPreset
import com.asiermart.decibelproof.service.NightWatchRuntimeState
import com.asiermart.decibelproof.ui.theme.AcousticCyan
import com.asiermart.decibelproof.ui.theme.AcousticTeal
import com.asiermart.decibelproof.ui.theme.AlertCrimson
import com.asiermart.decibelproof.ui.theme.SlateSurface
import com.asiermart.decibelproof.ui.theme.WarningAmber
import java.util.Locale

@Composable
fun NightWatchScreen(
    runtimeState: NightWatchRuntimeState,
    settings: UserSettings,
    isPro: Boolean,
    hasMicPermission: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    onRequestMicPermission: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onToggleNightWatch: (Boolean) -> Unit,
    onWhoPresetChanged: (WhoPreset) -> Unit,
    onCustomThresholdChanged: (Double) -> Unit,
    onAutoScheduleChanged: (Boolean) -> Unit,
    onPreRollEnabledChanged: (Boolean) -> Unit,
    onOpenPaywall: () -> Unit
) {
    val isArmed = runtimeState.isNightWatchArmed
    val thresholdDb = settings.effectiveThresholdDb()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.nightwatch_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        // Hero Status Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = if (isArmed) Icons.Default.Shield else Icons.Default.NightsStay,
                        contentDescription = null,
                        tint = if (isArmed) AcousticTeal else AcousticCyan,
                        modifier = Modifier.size(38.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArmed) {
                                stringResource(R.string.nightwatch_status_armed)
                            } else {
                                stringResource(R.string.nightwatch_status_idle)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isArmed) AcousticTeal else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.nightwatch_crashsafe_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isArmed) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(
                                R.string.nightwatch_live_db,
                                String.format(Locale.US, "%.1f %s", runtimeState.snapshot.currentDb, settings.weightingMode.label)
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = colorForDecibels(runtimeState.snapshot.currentDb)
                        )
                        Text(
                            text = stringResource(
                                R.string.nightwatch_captured_count,
                                runtimeState.nightWatchCapturedCount
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = WarningAmber
                        )
                    }
                }

                // 5s Pre-roll circular RAM gauge
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.nightwatch_preroll_label),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = "${(runtimeState.preRollFillFraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = AcousticTeal
                        )
                    }
                    LinearProgressIndicator(
                        progress = { runtimeState.preRollFillFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = AcousticTeal
                    )
                }

                if (!isPro) {
                    Button(
                        onClick = onOpenPaywall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.nightwatch_unlock_pro_cta),
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else if (!hasMicPermission) {
                    Button(
                        onClick = onRequestMicPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(stringResource(R.string.permission_grant))
                    }
                } else {
                    Button(
                        onClick = { onToggleNightWatch(!isArmed) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isArmed) AlertCrimson else AcousticTeal
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isArmed) {
                                stringResource(R.string.nightwatch_stop_cta)
                            } else {
                                stringResource(R.string.nightwatch_start_cta)
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // WHO Threshold Presets & Custom Slider
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.nightwatch_threshold_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = String.format(Locale.US, "%.0f %s", thresholdDb, settings.weightingMode.label),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = WarningAmber
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = settings.whoPreset == WhoPreset.NIGHT_INDOOR_35,
                            onClick = { onWhoPresetChanged(WhoPreset.NIGHT_INDOOR_35) },
                            label = { Text(stringResource(R.string.preset_who_night_indoor)) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = settings.whoPreset == WhoPreset.NIGHT_OUTDOOR_45,
                            onClick = { onWhoPresetChanged(WhoPreset.NIGHT_OUTDOOR_45) },
                            label = { Text(stringResource(R.string.preset_who_night_outdoor)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = settings.whoPreset == WhoPreset.DAY_RESIDENTIAL_55,
                            onClick = { onWhoPresetChanged(WhoPreset.DAY_RESIDENTIAL_55) },
                            label = { Text(stringResource(R.string.preset_who_day)) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = settings.whoPreset == WhoPreset.CUSTOM,
                            onClick = { onWhoPresetChanged(WhoPreset.CUSTOM) },
                            label = { Text(stringResource(R.string.preset_custom)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Slider(
                    value = thresholdDb.toFloat(),
                    onValueChange = { onCustomThresholdChanged(it.toDouble()) },
                    valueRange = 30f..90f,
                    steps = 59
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.nightwatch_schedule_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = stringResource(R.string.nightwatch_schedule_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.autoDayNightSchedule,
                        onCheckedChange = onAutoScheduleChanged
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.nightwatch_preroll_toggle_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = stringResource(R.string.nightwatch_preroll_toggle_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.preRollEnabled,
                        onCheckedChange = onPreRollEnabledChanged
                    )
                }
            }
        }

        // Battery Optimization Card
        if (!isIgnoringBatteryOptimizations) {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.BatteryChargingFull,
                        contentDescription = null,
                        tint = WarningAmber
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.battery_opt_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.battery_opt_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(onClick = onRequestBatteryExemption) {
                            Text(stringResource(R.string.battery_opt_cta))
                        }
                    }
                }
            }
        }
    }
}
