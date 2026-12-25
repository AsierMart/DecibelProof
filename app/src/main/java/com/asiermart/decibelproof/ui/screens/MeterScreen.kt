package com.asiermart.decibelproof.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.asiermart.decibelproof.R
import com.asiermart.decibelproof.billing.BillingProducts
import com.asiermart.decibelproof.data.NoiseCategory
import com.asiermart.decibelproof.data.UserSettings
import com.asiermart.decibelproof.dsp.TimeWeighting
import com.asiermart.decibelproof.dsp.WeightingMode
import com.asiermart.decibelproof.service.NightWatchRuntimeState
import com.asiermart.decibelproof.ui.theme.AcousticCyan
import com.asiermart.decibelproof.ui.theme.AcousticTeal
import com.asiermart.decibelproof.ui.theme.AlertCrimson
import com.asiermart.decibelproof.ui.theme.SlateOutline
import com.asiermart.decibelproof.ui.theme.SlateSurface
import com.asiermart.decibelproof.ui.theme.WarningAmber
import java.util.Locale

@Composable
fun MeterScreen(
    runtimeState: NightWatchRuntimeState,
    settings: UserSettings,
    isPro: Boolean,
    incidentCount: Int,
    hasMicPermission: Boolean,
    categoryLabel: (NoiseCategory) -> String,
    onRequestMicPermission: () -> Unit,
    onWeightingChanged: (WeightingMode) -> Unit,
    onTimeWeightingChanged: (TimeWeighting) -> Unit,
    onResetMetrics: () -> Unit,
    onStartManualIncident: (NoiseCategory) -> Unit,
    onStopManualIncident: () -> Unit,
    onOpenVideoHud: () -> Unit,
    onOpenCalibration: () -> Unit,
    onOpenPaywall: () -> Unit
) {
    var selectedCategory by rememberSaveable { mutableStateOf(NoiseCategory.FOOTSTEPS_IMPACTS) }
    val snap = runtimeState.snapshot
    val dbColor = colorForDecibels(snap.currentDb)
    val freeLimitReached = !isPro && incidentCount >= BillingProducts.FREE_MAX_INCIDENTS

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "DecibelProof",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${settings.activeCalibrationProfile.name} (${String.format(Locale.US, "%+.1f dB", settings.activeCalibrationOffsetDb)})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenCalibration) {
                    Icon(Icons.Default.Tune, contentDescription = stringResource(R.string.nav_settings))
                }
                IconButton(onClick = onResetMetrics) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.meter_reset))
                }
            }
        }

        if (!hasMicPermission) {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = null,
                        tint = AcousticTeal,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = stringResource(R.string.permission_mic_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.permission_mic_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onRequestMicPermission,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.permission_grant))
                    }
                }
            }
            return@Column
        }

        // Main Decibel Arc Gauge Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                ) {
                    Canvas(modifier = Modifier.size(205.dp)) {
                        val strokeW = 18.dp.toPx()
                        val pad = strokeW / 2f
                        val arcSize = Size(size.width - strokeW, size.height - strokeW)
                        val topLeft = Offset(pad, pad)

                        // Background track
                        drawArc(
                            color = SlateOutline,
                            startAngle = 140f,
                            sweepAngle = 260f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )

                        // Active level arc (20..110 dB mapped to 0..260 deg)
                        val fraction = ((snap.currentDb - 20.0) / 90.0).toFloat().coerceIn(0f, 1f)
                        drawArc(
                            color = dbColor,
                            startAngle = 140f,
                            sweepAngle = 260f * fraction,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = String.format(Locale.US, "%.1f", snap.currentDb),
                            fontSize = 52.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = dbColor
                        )
                        Text(
                            text = "${settings.weightingMode.label}  •  ${settings.timeWeighting.label}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            color = dbColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = stringResource(whoZoneLabelRes(snap.currentDb)),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = dbColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                // Weighting & Time-Weighting pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    FilterChip(
                        selected = settings.weightingMode == WeightingMode.DBA,
                        onClick = { onWeightingChanged(WeightingMode.DBA) },
                        label = { Text("dBA") }
                    )
                    FilterChip(
                        selected = settings.weightingMode == WeightingMode.DBC,
                        onClick = { onWeightingChanged(WeightingMode.DBC) },
                        label = { Text("dBC") }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    FilterChip(
                        selected = settings.timeWeighting == TimeWeighting.FAST,
                        onClick = { onTimeWeightingChanged(TimeWeighting.FAST) },
                        label = { Text(stringResource(R.string.meter_fast)) }
                    )
                    FilterChip(
                        selected = settings.timeWeighting == TimeWeighting.SLOW,
                        onClick = { onTimeWeightingChanged(TimeWeighting.SLOW) },
                        label = { Text(stringResource(R.string.meter_slow)) }
                    )
                }
            }
        }

        // Lmin / Leq / Lmax KPI Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricKpiCard(
                label = "Lmin",
                value = String.format(Locale.US, "%.1f", snap.lMin),
                accent = AcousticCyan,
                modifier = Modifier.weight(1f)
            )
            MetricKpiCard(
                label = "Leq",
                value = String.format(Locale.US, "%.1f", snap.lEq),
                accent = AcousticTeal,
                modifier = Modifier.weight(1f)
            )
            MetricKpiCard(
                label = "Lmax",
                value = String.format(Locale.US, "%.1f", snap.lMax),
                accent = if (snap.lMax >= settings.effectiveThresholdDb()) AlertCrimson else WarningAmber,
                modifier = Modifier.weight(1f)
            )
        }

        // Live 20-Band Spectrum & Rolling Timeline Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.meter_live_spectrum),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(
                            R.string.meter_preroll_ready,
                            (runtimeState.preRollFillFraction * 5f)
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = AcousticTeal
                    )
                }

                // Spectrum bars
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    val bands = snap.spectrumBands
                    if (bands.isNotEmpty()) {
                        val gap = 4.dp.toPx()
                        val barW = (size.width - gap * (bands.size - 1)) / bands.size
                        bands.forEachIndexed { idx, level ->
                            val barH = (size.height * level.coerceIn(0.05f, 1f))
                            val left = idx * (barW + gap)
                            val barColor = when {
                                level >= 0.72f -> AlertCrimson
                                level >= 0.48f -> WarningAmber
                                else -> AcousticTeal
                            }
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(left, size.height - barH),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                            )
                        }
                    }
                }

                // Rolling dB timeline
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .background(MaterialTheme.colorScheme.background, RoundedCornerShape(8.dp))
                ) {
                    val threshold = settings.effectiveThresholdDb().toFloat()
                    val thresholdY = size.height * (1f - ((threshold - 20f) / 90f).coerceIn(0f, 1f))
                    drawLine(
                        color = AlertCrimson.copy(alpha = 0.55f),
                        start = Offset(0f, thresholdY),
                        end = Offset(size.width, thresholdY),
                        strokeWidth = 1.5.dp.toPx()
                    )

                    val hist = snap.recentHistoryDb
                    if (hist.size >= 2) {
                        val path = Path()
                        val dx = size.width / (hist.size - 1).coerceAtLeast(1)
                        hist.forEachIndexed { i, db ->
                            val norm = ((db - 20f) / 90f).coerceIn(0f, 1f)
                            val x = i * dx
                            val y = size.height * (1f - norm)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(
                            path = path,
                            color = AcousticCyan,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
            }
        }

        // Quick Manual Incident Capture with Category Selector
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.meter_quick_log_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (!isPro) {
                        Text(
                            text = stringResource(
                                R.string.free_incident_quota,
                                incidentCount,
                                BillingProducts.FREE_MAX_INCIDENTS
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (freeLimitReached) AlertCrimson else WarningAmber
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    NoiseCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(categoryLabel(cat)) }
                        )
                    }
                }

                if (runtimeState.isManualRecording) {
                    val elapsedSec = runtimeState.activeIncidentElapsedMs / 1000L
                    Button(
                        onClick = onStopManualIncident,
                        colors = ButtonDefaults.buttonColors(containerColor = AlertCrimson),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.meter_stop_save_incident, elapsedSec),
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else if (freeLimitReached) {
                    OutlinedButton(
                        onClick = onOpenPaywall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.meter_unlock_unlimited),
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Button(
                        onClick = { onStartManualIncident(selectedCategory) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.FiberManualRecord, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.meter_log_incident_cta),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                OutlinedButton(
                    onClick = onOpenVideoHud,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Videocam, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.video_hud_open_cta))
                }
            }
        }
    }
}

@Composable
private fun MetricKpiCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "$value dB",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
    }
}

fun colorForDecibels(db: Double): Color = when {
    db >= 70.0 -> AlertCrimson
    db >= 55.0 -> WarningAmber
    db >= 40.0 -> AcousticCyan
    else -> AcousticTeal
}

private fun whoZoneLabelRes(db: Double): Int = when {
    db >= 70.0 -> R.string.zone_severe
    db >= 55.0 -> R.string.zone_loud
    db >= 40.0 -> R.string.zone_moderate
    else -> R.string.zone_quiet
}
