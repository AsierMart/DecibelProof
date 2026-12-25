package com.asiermart.decibelproof.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asiermart.decibelproof.R
import com.asiermart.decibelproof.ui.theme.AcousticCyan
import com.asiermart.decibelproof.ui.theme.AcousticTeal
import com.asiermart.decibelproof.ui.theme.SlateSurface
import com.asiermart.decibelproof.ui.theme.WarningAmber

private data class OnboardingPageData(
    val icon: ImageVector,
    val titleRes: Int,
    val bodyRes: Int,
    val accentColor: androidx.compose.ui.graphics.Color
)

@Composable
fun OnboardingScreen(
    onFinishedToPaywall: () -> Unit,
    onSkipToFree: () -> Unit
) {
    val pages = listOf(
        OnboardingPageData(
            icon = Icons.Default.GraphicEq,
            titleRes = R.string.onboarding_step1_title,
            bodyRes = R.string.onboarding_step1_body,
            accentColor = AcousticTeal
        ),
        OnboardingPageData(
            icon = Icons.Default.NightsStay,
            titleRes = R.string.onboarding_step2_title,
            bodyRes = R.string.onboarding_step2_body,
            accentColor = AcousticCyan
        ),
        OnboardingPageData(
            icon = Icons.Default.Description,
            titleRes = R.string.onboarding_step3_title,
            bodyRes = R.string.onboarding_step3_body,
            accentColor = WarningAmber
        )
    )

    var step by rememberSaveable { mutableIntStateOf(0) }
    val current = pages[step]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DecibelProof",
                style = MaterialTheme.typography.titleMedium,
                color = AcousticTeal,
                fontWeight = FontWeight.Bold
            )
            TextButton(onClick = onSkipToFree) {
                Text(stringResource(R.string.onboarding_skip))
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(CircleShape)
                    .background(SlateSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = current.icon,
                    contentDescription = null,
                    tint = current.accentColor,
                    modifier = Modifier.size(56.dp)
                )
            }
            Spacer(modifier = Modifier.height(32.dp))
            Text(
                text = stringResource(current.titleRes),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(current.bodyRes),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                pages.indices.forEach { idx ->
                    Box(
                        modifier = Modifier
                            .height(8.dp)
                            .size(width = if (idx == step) 28.dp else 8.dp, height = 8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (idx == step) AcousticTeal
                                else MaterialTheme.colorScheme.outline
                            )
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = {
                    if (step < pages.lastIndex) {
                        step++
                    } else {
                        onFinishedToPaywall()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = if (step < pages.lastIndex) {
                        stringResource(R.string.onboarding_next)
                    } else {
                        stringResource(R.string.onboarding_get_started)
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
