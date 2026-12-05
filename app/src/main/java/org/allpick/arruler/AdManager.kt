package org.allpick.arruler

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback

object AdManager {
    private var interstitialAd: InterstitialAd? = null
    private var lastShownMs: Long = 0L
    private const val COOLDOWN_MS = 90_000L

    private fun isRobolectric(): Boolean =
        Build.FINGERPRINT.contains("robolectric", ignoreCase = true)

    fun attachBanner(activity: Activity, container: ViewGroup?): AdView? {
        if (container == null || isRobolectric()) return null
        return try {
            val adView = AdView(activity).apply {
                adUnitId = BuildConfig.ADMOB_BANNER_ID
                setAdSize(AdSize.BANNER)
            }
            container.removeAllViews()
            val lp = if (container is FrameLayout) {
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_HORIZONTAL
                )
            } else {
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            container.addView(adView, lp)
            adView.loadAd(AdRequest.Builder().build())
            adView
        } catch (_: Throwable) {
            null
        }
    }

    fun preloadInterstitial(context: Context) {
        if (isRobolectric() || interstitialAd != null) return
        try {
            InterstitialAd.load(
                context.applicationContext,
                BuildConfig.ADMOB_INTERSTITIAL_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        interstitialAd = ad
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        interstitialAd = null
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    fun maybeShowInterstitial(activity: Activity, onComplete: () -> Unit) {
        val ad = interstitialAd
        val now = System.currentTimeMillis()
        if (ad == null || isRobolectric() || now - lastShownMs < COOLDOWN_MS) {
            onComplete()
            preloadInterstitial(activity)
            return
        }
        interstitialAd = null
        lastShownMs = now
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadInterstitial(activity)
                onComplete()
            }

            override fun onAdFailedToShowFullScreenContent(adError: com.google.android.gms.ads.AdError) {
                preloadInterstitial(activity)
                onComplete()
            }
        }
        try {
            ad.show(activity)
        } catch (_: Throwable) {
            onComplete()
        }
    }
}
