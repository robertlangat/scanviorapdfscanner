package com.mobitechtechnologies.scanviora.ads

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.mobitechtechnologies.scanviora.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * AdMob integration.
 * 1. Consent first: Google's User Messaging Platform shows the GDPR/US-state consent
 *    form where the law requires it. No ad request is made until consent allows it.
 * 2. Ads: one adaptive banner on the library screen, and an interstitial only at a
 *    natural break (leaving the export screen after a completed export), at most
 *    once every [INTERSTITIAL_GAP_MS]. Never during scanning, cropping or editing.
 * Ad requests carry no document content.
 */
object AdsManager {
    private const val INTERSTITIAL_GAP_MS = 3 * 60_000L

    private val started = AtomicBoolean(false)
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready
    private val _privacyOptionsRequired = MutableStateFlow(false)
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired

    private var consent: ConsentInformation? = null
    private var interstitial: InterstitialAd? = null
    private var loadingInterstitial = false
    private var lastInterstitialAt = 0L

    /** Call from the activity's onCreate. Safe to call repeatedly. */
    fun gatherConsentAndInit(activity: Activity) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        consent = info
        info.requestConsentInfoUpdate(
            activity, ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { _ ->
                    updatePrivacyStatus(info)
                    if (info.canRequestAds()) initialize(activity.applicationContext)
                }
            },
            { _ -> if (info.canRequestAds()) initialize(activity.applicationContext) },
        )
        // Consent obtained in an earlier session: start right away.
        if (info.canRequestAds()) initialize(activity.applicationContext)
    }

    private fun updatePrivacyStatus(info: ConsentInformation) {
        _privacyOptionsRequired.value =
            info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    /** Lets users change their ad consent at any time (required when the form applies to them). */
    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { _ -> consent?.let { updatePrivacyStatus(it) } }
    }

    private fun initialize(context: Context) {
        if (started.getAndSet(true)) return
        CoroutineScope(Dispatchers.IO).launch {
            MobileAds.initialize(context) {}
            withContext(Dispatchers.Main) {
                _ready.value = true
                loadInterstitial(context)
            }
        }
    }

    private fun loadInterstitial(context: Context) {
        if (interstitial != null || loadingInterstitial || !_ready.value) return
        loadingInterstitial = true
        InterstitialAd.load(context, BuildConfig.ADMOB_INTERSTITIAL_ID, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: InterstitialAd) { interstitial = ad; loadingInterstitial = false }
            override fun onAdFailedToLoad(error: LoadAdError) { interstitial = null; loadingInterstitial = false }
        })
    }

    /** Shows an interstitial if one is loaded and the frequency cap allows; always calls [then]. */
    fun showInterstitialThen(activity: Activity, then: () -> Unit) {
        val ad = interstitial
        val now = SystemClock.elapsedRealtime()
        if (ad == null || (lastInterstitialAt != 0L && now - lastInterstitialAt < INTERSTITIAL_GAP_MS)) {
            loadInterstitial(activity.applicationContext); then(); return
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { interstitial = null; loadInterstitial(activity.applicationContext); then() }
            override fun onAdFailedToShowFullScreenContent(error: AdError) { interstitial = null; loadInterstitial(activity.applicationContext); then() }
        }
        lastInterstitialAt = now
        ad.show(activity)
    }
}

/** Anchored adaptive banner; renders nothing until consent and SDK init allow ads. */
@Composable
fun BannerAd(modifier: Modifier = Modifier) {
    val ready by AdsManager.ready.collectAsState()
    if (!ready) return
    val context = LocalContext.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widthDp = maxWidth.value.toInt().coerceAtLeast(320)
        val adView = remember(widthDp) {
            AdView(context).apply {
                setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp))
                adUnitId = BuildConfig.ADMOB_BANNER_ID
                loadAd(AdRequest.Builder().build())
            }
        }
        DisposableEffect(adView) { onDispose { adView.destroy() } }
        AndroidView({ adView }, Modifier.fillMaxWidth())
    }
}
