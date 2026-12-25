package com.asiermart.decibelproof.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asiermart.decibelproof.R
import com.asiermart.decibelproof.billing.BillingOfferPrices
import com.asiermart.decibelproof.billing.ProPlanOption
import com.asiermart.decibelproof.ui.theme.AcousticTeal
import com.asiermart.decibelproof.ui.theme.SlateSurface
import com.asiermart.decibelproof.ui.theme.SlateSurfaceElevated
import com.asiermart.decibelproof.ui.theme.WarningAmber

@Composable
fun PaywallScreen(
    offerPrices: BillingOfferPrices,
    onSelectPurchase: (ProPlanOption) -> Unit,
    onRestorePurchases: () -> Unit,
    onDismissToFree: () -> Unit
) {
    var selectedPlan by rememberSaveable { mutableStateOf(ProPlanOption.ANNUAL) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.VerifiedUser,
                    contentDescription = null,
                    tint = AcousticTeal,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "DecibelProof PRO",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AcousticTeal
                )
            }
            IconButton(onClick = onDismissToFree) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.paywall_continue_free)
                )
            }
        }

        Text(
            text = stringResource(R.string.paywall_headline),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = stringResource(R.string.paywall_subheadline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val perks = listOf(
            R.string.paywall_perk_nightwatch,
            R.string.paywall_perk_pdf,
            R.string.paywall_perk_zip_csv,
            R.string.paywall_perk_unlimited
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                perks.forEach { perkRes ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = AcousticTeal,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(perkRes),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        // Plan 1: Annual (Highlighted with 3-day free trial)
        PlanOptionCard(
            title = stringResource(R.string.plan_annual_title),
            subtitle = stringResource(R.string.plan_annual_trial_desc),
            price = offerPrices.annualPrice ?: stringResource(R.string.plan_annual_fallback_price),
            badge = stringResource(R.string.plan_best_value_badge),
            selected = selectedPlan == ProPlanOption.ANNUAL,
            onClick = { selectedPlan = ProPlanOption.ANNUAL }
        )

        // Plan 2: Weekly
        PlanOptionCard(
            title = stringResource(R.string.plan_weekly_title),
            subtitle = stringResource(R.string.plan_weekly_desc),
            price = offerPrices.weeklyPrice ?: stringResource(R.string.plan_weekly_fallback_price),
            badge = null,
            selected = selectedPlan == ProPlanOption.WEEKLY,
            onClick = { selectedPlan = ProPlanOption.WEEKLY }
        )

        // Plan 3: Lifetime
        PlanOptionCard(
            title = stringResource(R.string.plan_lifetime_title),
            subtitle = stringResource(R.string.plan_lifetime_desc),
            price = offerPrices.lifetimePrice ?: stringResource(R.string.plan_lifetime_fallback_price),
            badge = stringResource(R.string.plan_onetime_badge),
            selected = selectedPlan == ProPlanOption.LIFETIME,
            onClick = { selectedPlan = ProPlanOption.LIFETIME }
        )

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = { onSelectPurchase(selectedPlan) },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            val ctaText = if (selectedPlan == ProPlanOption.ANNUAL && offerPrices.annualHasFreeTrial) {
                stringResource(R.string.paywall_cta_trial)
            } else {
                stringResource(R.string.paywall_cta_unlock)
            }
            Text(text = ctaText, fontWeight = FontWeight.Bold)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onRestorePurchases) {
                Text(stringResource(R.string.paywall_restore))
            }
            TextButton(onClick = onDismissToFree) {
                Text(stringResource(R.string.paywall_continue_free))
            }
        }

        Text(
            text = stringResource(R.string.paywall_legal_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PlanOptionCard(
    title: String,
    subtitle: String,
    price: String,
    badge: String?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val border = if (selected) {
        BorderStroke(2.dp, AcousticTeal)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        border = border,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) SlateSurfaceElevated else SlateSurface
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            if (badge != null) {
                Surface(
                    color = if (selected) AcousticTeal else WarningAmber,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = price,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AcousticTeal
                )
            }
        }
    }
}
