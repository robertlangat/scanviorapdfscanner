package com.mobitechtechnologies.scanviora.cloud

import com.mobitechtechnologies.scanviora.BuildConfig

/**
 * Features that need external credentials stay disabled until configured at build
 * time (local.properties / CI secrets — never committed). See README "Integrations".
 * No document content, OCR text or passwords are ever sent to logs or analytics;
 * the app ships with no analytics SDK at all.
 */
object Integrations {
    val cloudConfigured: Boolean get() = BuildConfig.CLOUD_API_BASE_URL.isNotBlank() && BuildConfig.CLOUD_ANON_KEY.isNotBlank()
    val faxConfigured: Boolean get() = cloudConfigured && BuildConfig.FAX_ENABLED

    const val CLOUD_SETUP_HINT = "Cloud sync, protected links and the web portal need a Scanviora backend. " +
        "Set SCANVIORA_CLOUD_API_BASE_URL and SCANVIORA_CLOUD_ANON_KEY in local.properties and rebuild."
    const val FAX_SETUP_HINT = "Fax sending needs cloud setup plus a fax provider account configured on the backend " +
        "(the provider key stays on the server). Then set SCANVIORA_FAX_ENABLED=true."
}
