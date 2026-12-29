package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R

/** Native controls delegate to existing real routes; session advertising is
 *  explicit and deliberately does not masquerade as persisted CMP consent. */
@Composable
internal fun RelaxiaPrivacyPanel(
    adsChoice: Boolean?,
    onStopSessionAds: () -> Unit,
    onBlocked: () -> Unit,
    onAccount: () -> Unit,
    onReport: () -> Unit,
    onSupport: () -> Unit,
    onPermissions: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(uiText(R.string.privacy_title), style = MaterialTheme.typography.headlineMedium)
        Text(uiText(R.string.privacy_controls_intro), style = MaterialTheme.typography.bodyMedium)
        PrivacyAction(R.string.privacy_blocked_action, "privacy-blocked", onBlocked)
        PrivacyAction(R.string.privacy_account_action, "privacy-account", onAccount)
        PrivacyAction(R.string.privacy_report_action, "privacy-report", onReport)
        PrivacyAction(R.string.privacy_permissions_action, "privacy-permissions", onPermissions)
        PrivacyAction(R.string.privacy_support_action, "privacy-support", onSupport)
        HorizontalDivider()
        Text(uiText(R.string.privacy_ads_title),fontWeight=FontWeight.Bold)
        Text(uiText(if (adsChoice == true) R.string.privacy_ads_allowed else R.string.privacy_ads_not_allowed),
            style=MaterialTheme.typography.bodyMedium,modifier=Modifier.testTag("privacy-ad-status"))
        Text(uiText(R.string.privacy_ads_scope),style=MaterialTheme.typography.bodySmall)
        if (adsChoice != false) {
            PrivacyAction(R.string.privacy_ads_stop,"privacy-ads-stop",onStopSessionAds)
        }
        HorizontalDivider()
        PrivacySection(R.string.privacy_data_title,R.string.privacy_data_body)
        PrivacySection(R.string.privacy_public_title,R.string.privacy_public_body)
        PrivacySection(R.string.privacy_providers_title,R.string.privacy_providers_body)
        PrivacySection(R.string.privacy_age_title,R.string.privacy_age_body)
        PrivacySection(R.string.privacy_delete_title,R.string.privacy_delete_body)
        PrivacySection(R.string.privacy_rights_title,R.string.privacy_rights_body)
    }
}

@Composable
private fun PrivacyAction(label: Int, tag: String, action: () -> Unit) {
    OutlinedButton(onClick=action,modifier=Modifier.fillMaxWidth().testTag(tag)) { Text(uiText(label)) }
}

@Composable
private fun PrivacySection(title: Int, body: Int) {
    Text(uiText(title),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
    Text(uiText(body),style=MaterialTheme.typography.bodyMedium)
}
