package org.allpick.arruler

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

object AdManager {
    private const val PRE_USE_COOLDOWN_MS = 30_000L
    private const val POST_USE_COOLDOWN_MS = 45_000L
    private const val PRE_USE_LOAD_TIMEOUT_MS = 2_200L

    private val adLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingLoadCallbacks = CopyOnWriteArrayList<(InterstitialAd?) -> Unit>()

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var isLoading: Boolean = false

    @Volatile
    private var lastShownElapsedMs: Long = 0L

    private fun isRobolectric(): Boolean =
        Build.FINGERPRINT.contains("robolectric", ignoreCase = true)

    fun clearCachedAd() {
        synchronized(adLock) {
            interstitialAd = null
            isLoading = false
        }
        flushPendingCallbacks(null)
    }

    fun attachBanner(activity: Activity, container: ViewGroup?): AdView? {
        if (container == null) return null
        if (AdFreeBillingManager.isAdFree(activity)) {
            container.removeAllViews()
            container.visibility = View.GONE
            return null
        }
        if (isRobolectric()) return null
        return try {
            container.visibility = View.VISIBLE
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
        val appCtx = context.applicationContext
        if (AdFreeBillingManager.isAdFree(appCtx)) {
            synchronized(adLock) {
                interstitialAd = null
                isLoading = false
            }
            flushPendingCallbacks(null)
            return
        }
        if (isRobolectric()) {
            flushPendingCallbacks(null)
            return
        }

        val existingAd: InterstitialAd?
        synchronized(adLock) {
            existingAd = interstitialAd
            if (existingAd != null) {
                // Already loaded
            } else if (isLoading) {
                return
            } else {
                isLoading = true
            }
        }

        if (existingAd != null) {
            flushPendingCallbacks(existingAd)
            return
        }

        try {
            InterstitialAd.load(
                appCtx,
                BuildConfig.ADMOB_INTERSTITIAL_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        val usableAd = if (AdFreeBillingManager.isAdFree(appCtx)) null else ad
                        synchronized(adLock) {
                            interstitialAd = usableAd
                            isLoading = false
                        }
                        flushPendingCallbacks(usableAd)
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        synchronized(adLock) {
                            interstitialAd = null
                            isLoading = false
                        }
                        flushPendingCallbacks(null)
                    }
                }
            )
        } catch (_: Throwable) {
            synchronized(adLock) {
                isLoading = false
            }
            flushPendingCallbacks(null)
        }
    }

    fun showBeforeAction(activity: Activity, onProceed: () -> Unit) {
        if (AdFreeBillingManager.isAdFree(activity) || isRobolectric()) {
            onProceed()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val firstUse = lastShownElapsedMs == 0L
        val withinCooldown = !firstUse && (now - lastShownElapsedMs < PRE_USE_COOLDOWN_MS)
        if (withinCooldown) {
            preloadInterstitial(activity)
            onProceed()
            return
        }

        val readyAd = synchronized(adLock) {
            val current = interstitialAd
            interstitialAd = null
            current
        }
        if (readyAd != null) {
            showInterstitialInternal(activity, readyAd, onProceed)
            return
        }

        val handled = AtomicBoolean(false)
        var waiter: ((InterstitialAd?) -> Unit)? = null
        val timeoutRunnable = Runnable {
            if (handled.compareAndSet(false, true)) {
                waiter?.let { pendingLoadCallbacks.remove(it) }
                onProceed()
            }
        }

        val cb: (InterstitialAd?) -> Unit = { loadedAd ->
            if (handled.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                runOnMain {
                    val adToShow = if (loadedAd != null &&
                        !AdFreeBillingManager.isAdFree(activity) &&
                        !activity.isFinishing &&
                        !activity.isDestroyed
                    ) {
                        synchronized(adLock) {
                            if (interstitialAd === loadedAd) {
                                interstitialAd = null
                                loadedAd
                            } else {
                                null
                            }
                        }
                    } else {
                        null
                    }
                    if (adToShow != null) {
                        showInterstitialInternal(activity, adToShow, onProceed)
                    } else {
                        onProceed()
                    }
                }
            }
        }
        waiter = cb
        pendingLoadCallbacks.add(cb)
        mainHandler.postDelayed(timeoutRunnable, PRE_USE_LOAD_TIMEOUT_MS)
        preloadInterstitial(activity)
    }

    fun maybeShowInterstitial(activity: Activity, onComplete: () -> Unit) {
        if (AdFreeBillingManager.isAdFree(activity) || isRobolectric()) {
            onComplete()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val withinCooldown = lastShownElapsedMs != 0L && (now - lastShownElapsedMs < POST_USE_COOLDOWN_MS)
        if (withinCooldown) {
            preloadInterstitial(activity)
            onComplete()
            return
        }

        val ad = synchronized(adLock) {
            val current = interstitialAd
            interstitialAd = null
            current
        }
        if (ad == null) {
            preloadInterstitial(activity)
            onComplete()
            return
        }

        showInterstitialInternal(activity, ad, onComplete)
    }

    private fun showInterstitialInternal(
        activity: Activity,
        ad: InterstitialAd,
        onComplete: () -> Unit
    ) {
        val completed = AtomicBoolean(false)
        fun completeOnce() {
            if (completed.compareAndSet(false, true)) {
                onComplete()
            }
        }

        if (activity.isFinishing || activity.isDestroyed) {
            synchronized(adLock) {
                if (interstitialAd == null) {
                    interstitialAd = ad
                }
            }
            completeOnce()
            return
        }

        lastShownElapsedMs = SystemClock.elapsedRealtime()
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadInterstitial(activity)
                completeOnce()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                preloadInterstitial(activity)
                completeOnce()
            }
        }

        try {
            ad.show(activity)
        } catch (_: Throwable) {
            preloadInterstitial(activity)
            completeOnce()
        }
    }

    private fun flushPendingCallbacks(ad: InterstitialAd?) {
        if (pendingLoadCallbacks.isEmpty()) return
        val snapshot = ArrayList(pendingLoadCallbacks)
        pendingLoadCallbacks.removeAll(snapshot.toSet())
        for (cb in snapshot) {
            try {
                cb(ad)
            } catch (_: Throwable) {
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
