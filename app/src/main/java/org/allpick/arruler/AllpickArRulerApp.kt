package org.allpick.arruler

import android.app.Application
import android.os.Build
import com.google.android.gms.ads.MobileAds

class AllpickArRulerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AdFreeBillingManager.init(this)
        if (!Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) {
            try {
                MobileAds.initialize(this) {}
            } catch (_: Throwable) {
            }
        }
    }
}
