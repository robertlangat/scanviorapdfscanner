@file:OptIn(ExperimentalMaterial3Api::class)

package com.mobitechtechnologies.scanviora.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.mobitechtechnologies.scanviora.BuildConfig
import com.mobitechtechnologies.scanviora.ads.AdsManager
import com.mobitechtechnologies.scanviora.cloud.Integrations
import com.mobitechtechnologies.scanviora.data.AppSettings
import com.mobitechtechnologies.scanviora.ocr.OcrEngine
import com.mobitechtechnologies.scanviora.ui.common.SectionLabel
import com.mobitechtechnologies.scanviora.ui.common.appContainer
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val c = appContainer()
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val s by c.settings.settings.collectAsState(AppSettings())

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Settings") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            SectionLabel("Privacy")
            ToggleRow("App lock", "Require fingerprint, face or screen lock to open Scanviora", s.appLock) { on ->
                if (on && activity != null && !c.appLock.canUse(activity)) {
                    scope.launch { snackbar.showSnackbar("Set up a screen lock on this device first") }
                } else if (on && activity != null) {
                    // Confirm the user can authenticate before turning it on.
                    c.appLock.prompt(activity) { ok -> if (ok) scope.launch { c.settings.setAppLock(true) } }
                } else scope.launch { c.settings.setAppLock(false) }
            }
            InfoCard(
                "Documents are stored in app-private storage and excluded from device backups. Locked documents are encrypted " +
                    "with AES-256 using your password, hidden from search and shown without previews. Scanning, editing, search " +
                    "and export work fully offline. Your documents and their text are never uploaded and never shared with advertisers."
            )

            SectionLabel("Ads")
            InfoCard(
                "Scanviora is free and shows ads from Google AdMob. Ads may use your device's advertising ID and, " +
                    "where you've agreed, personalize ads. You can reset or delete the advertising ID in Android Settings › Privacy › Ads."
            )
            val privacyRequired by AdsManager.privacyOptionsRequired.collectAsState()
            if (privacyRequired && activity != null) OutlinedButton(onClick = { AdsManager.showPrivacyOptions(activity) }) { Text("Ad privacy choices") }
            OutlinedButton(onClick = {
                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(PRIVACY_POLICY_URL))) }
            }) { Text("Privacy policy") }

            SectionLabel("Text recognition")
            ToggleRow("Recognize text automatically", "Run OCR on every page after saving", s.autoOcr) { scope.launch { c.settings.setAutoOcr(it) } }
            InfoCard(OcrEngine.SUPPORTED_LANGUAGES_NOTE)
            OutlinedButton(onClick = { scope.launch { c.repository.reindexAll(); snackbar.showSnackbar("Search index rebuilt") } }) { Text("Rebuild search index") }

            SectionLabel("Cloud sync & desktop access")
            InfoCard(
                if (Integrations.cloudConfigured) "Backend configured: ${BuildConfig.CLOUD_API_BASE_URL}. Account sign-in and sync are not part of this build yet."
                else "Not configured. " + Integrations.CLOUD_SETUP_HINT + " Sync is always opt-in; nothing leaves this device until you sign in."
            )
            SectionLabel("Fax")
            InfoCard(if (Integrations.faxConfigured) "Fax provider configured on the backend." else "Not configured. " + Integrations.FAX_SETUP_HINT)

            SectionLabel("About")
            Text("Scanviora ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
            Text("© Mobitech Technologies", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun InfoCard(text: String) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium) }
}

const val PRIVACY_POLICY_URL = "https://robertlangat.github.io/scanviorapdfscanner/privacy-policy.html"
