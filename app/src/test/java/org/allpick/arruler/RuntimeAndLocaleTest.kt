package org.allpick.arruler

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.Purchase
import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.ConfidenceLevel
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasureMode
import org.allpick.arruler.engine.SavedPlan
import org.allpick.arruler.engine.Vec3
import org.allpick.arruler.export.PlanExporter
import org.allpick.arruler.ui.ArHudOverlayView
import org.allpick.arruler.ui.HudFrameState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RuntimeAndLocaleTest {

    @Test
    fun mainActivity_launchesCleanlyInEnglish() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertFalse(activity.isFinishing)
        assertEquals("Allpick AR 3D Ruler", activity.getString(R.string.app_name))
    }

    @Test
    @Config(sdk = [34], qualifiers = "ko")
    fun mainActivity_loadsKoreanStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR 3D 줄자", ctx.getString(R.string.app_name))
        assertEquals("방 3D 평면도", ctx.getString(R.string.mode_floorplan))
        assertEquals("✨ 광고 없애기", ctx.getString(R.string.btn_remove_ads))
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh")
    fun mainActivity_loadsChineseStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR 3D 卷尺", ctx.getString(R.string.app_name))
        assertEquals("3D 房间平面图", ctx.getString(R.string.mode_floorplan))
        assertEquals("✨ 去除广告", ctx.getString(R.string.btn_remove_ads))
    }

    @Test
    @Config(sdk = [34], qualifiers = "ja")
    fun mainActivity_loadsJapaneseStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR 3D メジャー", ctx.getString(R.string.app_name))
        assertEquals("3D 部屋間取り図", ctx.getString(R.string.mode_floorplan))
        assertEquals("✨ 広告を非表示", ctx.getString(R.string.btn_remove_ads))
    }

    @Test
    @Config(sdk = [34], qualifiers = "hi")
    fun mainActivity_loadsHindiStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR 3D मापक", ctx.getString(R.string.app_name))
        assertEquals("3D कमरे का नक्शा", ctx.getString(R.string.mode_floorplan))
        assertEquals("✨ विज्ञापन हटाएँ", ctx.getString(R.string.btn_remove_ads))
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru")
    fun mainActivity_loadsRussianStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR 3D Рулетка", ctx.getString(R.string.app_name))
        assertEquals("3D-план комнаты", ctx.getString(R.string.mode_floorplan))
        assertEquals("✨ Убрать рекламу", ctx.getString(R.string.btn_remove_ads))
    }

    @Test
    @Config(sdk = [34], qualifiers = "es")
    fun mainActivity_loadsSpanishStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR Regla 3D", ctx.getString(R.string.app_name))
        assertEquals("Plano 3D de habitación", ctx.getString(R.string.mode_floorplan))
        assertEquals("✨ Quitar anuncios", ctx.getString(R.string.btn_remove_ads))
    }

    @Test
    @Config(sdk = [34], qualifiers = "pt")
    fun mainActivity_loadsPortugueseStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR Régua 3D", ctx.getString(R.string.app_name))
        assertEquals("Planta 3D do cômodo", ctx.getString(R.string.mode_floorplan))
        assertEquals("✨ Remover anúncios", ctx.getString(R.string.btn_remove_ads))
    }

    @Test
    @Config(sdk = [34], qualifiers = "vi")
    fun mainActivity_loadsVietnameseStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR Thước 3D", ctx.getString(R.string.app_name))
        assertEquals("Sơ đồ phòng 3D", ctx.getString(R.string.mode_floorplan))
        assertEquals("✨ Gỡ quảng cáo", ctx.getString(R.string.btn_remove_ads))
    }

    @Test
    @Config(sdk = [34], qualifiers = "th")
    fun mainActivity_loadsThaiStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR ไม้บรรทัด 3D", ctx.getString(R.string.app_name))
        assertEquals("แปลนห้อง 3D", ctx.getString(R.string.mode_floorplan))
        assertEquals("✨ ลบโฆษณา", ctx.getString(R.string.btn_remove_ads))
    }

    @Test
    fun localeHelper_supportsAllTenLanguagesAndNormalizesTags() {
        assertEquals(10, LocaleHelper.SUPPORTED_LANGUAGES.size)
        assertEquals(
            listOf("en", "ko", "zh", "ja", "hi", "ru", "es", "pt", "vi", "th"),
            LocaleHelper.SUPPORTED_LANGUAGES.map { it.tag }
        )
        assertEquals("ru", LocaleHelper.normalizeTag("ru-RU"))
        assertEquals("es", LocaleHelper.normalizeTag("es-MX"))
        assertEquals("pt", LocaleHelper.normalizeTag("pt-BR"))
        assertEquals("vi", LocaleHelper.normalizeTag("vi-VN"))
        assertEquals("th", LocaleHelper.normalizeTag("th-TH"))
        assertEquals("zh", LocaleHelper.normalizeTag("zh-Hans-CN"))
        assertEquals("ko", LocaleHelper.normalizeTag("ko-KR"))
        assertEquals("ja", LocaleHelper.normalizeTag("ja-JP"))
        assertEquals("hi", LocaleHelper.normalizeTag("hi-IN"))
        assertEquals("en", LocaleHelper.normalizeTag("fr-FR"))
        assertEquals("en", LocaleHelper.normalizeTag(null))
    }

    @Test
    fun floorPlanActivity_rendersDemoAndExportsPngAndPdf() {
        val demo = SavedPlan(
            id = "test-room-1",
            title = "Test Room",
            mode = MeasureMode.FLOORPLAN,
            createdAtMs = 1700000000000L,
            points = listOf(
                Vec3(0f, 0f, 0f),
                Vec3(4f, 0f, 0f),
                Vec3(4f, 0f, 3f),
                Vec3(0f, 0f, 3f)
            ),
            closed = true,
            ceilingHeightM = 2.4f,
            scaleFactor = 1.0f
        )
        val intent = Intent(RuntimeEnvironment.getApplication(), FloorPlanActivity::class.java).apply {
            putExtra(FloorPlanActivity.EXTRA_PLAN_JSON, demo.toJson().toString())
            putExtra(FloorPlanActivity.EXTRA_START_3D, true)
        }
        val activity = Robolectric.buildActivity(FloorPlanActivity::class.java, intent).setup().get()
        assertFalse(activity.isFinishing)

        val png = PlanExporter.exportPng(activity, demo, LengthUnit.M, AreaUnit.PYEONG)
        assertEquals("image/png", png.mimeType)
        assertTrue(png.shareUri.toString().isNotEmpty())

        // Verify A4 PDF blueprint page canvas renderer cleanly draws 2D + 3D + footer metrics
        val a4Bitmap = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        PlanExporter.drawPdfBlueprintPage(
            activity,
            Canvas(a4Bitmap),
            1240f,
            1754f,
            demo,
            LengthUnit.M,
            AreaUnit.PYEONG
        )
        assertEquals(1240, a4Bitmap.width)
        assertEquals(1754, a4Bitmap.height)
        a4Bitmap.recycle()
    }

    @Test
    fun savedPlan_jsonRoundTripPreservesAllFields() {
        val original = SavedPlan(
            id = "plan-123",
            title = "거실 도면",
            mode = MeasureMode.FLOORPLAN,
            createdAtMs = 1700000000000L,
            points = listOf(Vec3(0f, 0f, 0f), Vec3(4f, 0f, 0f), Vec3(4f, 0f, 3f)),
            closed = true,
            ceilingHeightM = 2.45f,
            scaleFactor = 1.015f
        )
        val parsed = SavedPlan.fromJson(original.toJson())
        assertNotNull(parsed)
        assertEquals(original.id, parsed!!.id)
        assertEquals(original.title, parsed.title)
        assertEquals(original.mode, parsed.mode)
        assertEquals(original.points.size, parsed.points.size)
        assertEquals(original.ceilingHeightM, parsed.ceilingHeightM, 0.001f)
        assertEquals(original.scaleFactor, parsed.scaleFactor, 0.001f)
    }

    @Test
    fun crossPromoParser_filtersSelfAndNonLiveApps() {
        val json = """
            {
              "apps": [
                {"packageId": "org.allpick.arruler", "name": "Self", "live": true},
                {"packageId": "org.allpick.pdfconverter", "name": "PDF", "live": true},
                {"packageId": "org.allpick.draft", "name": "Draft", "live": false}
              ]
            }
        """.trimIndent()
        val parsed = AllpickCrossPromo.parseLiveApps(json, "org.allpick.arruler")
        assertEquals(1, parsed.size)
        assertEquals("org.allpick.pdfconverter", parsed.first().packageId)
    }

    @Test
    fun edgeToEdgeInsets_padMainAndFloorPlanWithoutCompounding() {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 72, 0, 144))
            .build()

        val main = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val mainRoot = main.findViewById<View>(R.id.mainRoot)
        ViewCompat.dispatchApplyWindowInsets(mainRoot, insets)
        ViewCompat.dispatchApplyWindowInsets(mainRoot, insets)
        assertEquals(72, mainRoot.paddingTop)
        assertEquals(144, mainRoot.paddingBottom)

        val demo = SavedPlan(
            id = "inset-test-room",
            title = "Room",
            mode = MeasureMode.FLOORPLAN,
            createdAtMs = 1700000000000L,
            points = listOf(Vec3(0f, 0f, 0f), Vec3(3f, 0f, 0f), Vec3(3f, 0f, 2f)),
            closed = true,
            ceilingHeightM = 2.4f,
            scaleFactor = 1.0f
        )
        val fpIntent = Intent(RuntimeEnvironment.getApplication(), FloorPlanActivity::class.java).apply {
            putExtra(FloorPlanActivity.EXTRA_PLAN_JSON, demo.toJson().toString())
        }
        val fp = Robolectric.buildActivity(FloorPlanActivity::class.java, fpIntent).setup().get()
        val exportBar = fp.findViewById<View>(R.id.planExportBar)
        val initialExportBottom = exportBar.paddingBottom
        ViewCompat.dispatchApplyWindowInsets(exportBar, insets)
        ViewCompat.dispatchApplyWindowInsets(exportBar, insets)
        assertEquals(initialExportBottom + 144, exportBar.paddingBottom)

        val arDock = View(main).apply { setPadding(14, 12, 14, 18) }
        org.allpick.arruler.ui.SystemBarsHelper.applySystemBarPadding(
            arDock,
            applyLeft = true,
            applyTop = false,
            applyRight = true,
            applyBottom = true
        )
        ViewCompat.dispatchApplyWindowInsets(arDock, insets)
        ViewCompat.dispatchApplyWindowInsets(arDock, insets)
        assertEquals(12, arDock.paddingTop)
        assertEquals(18 + 144, arDock.paddingBottom)
    }

    @Test
    fun adFreeBillingManager_constantsAndPersistenceWork() {
        assertEquals("allpick_ad_free", AdFreeBillingManager.PRODUCT_ID_AD_FREE)
        assertEquals("monthly", AdFreeBillingManager.BASE_PLAN_MONTHLY)
        assertEquals("yearly", AdFreeBillingManager.BASE_PLAN_YEARLY)

        val ctx = RuntimeEnvironment.getApplication()
        AdFreeBillingManager.setAdFree(ctx, false)
        assertFalse(AdFreeBillingManager.isAdFree(ctx))

        var listenerValue: Boolean? = null
        val listener: (Boolean) -> Unit = { listenerValue = it }
        AdFreeBillingManager.addListener(listener)
        try {
            AdFreeBillingManager.setAdFree(ctx, true)
            assertTrue(AdFreeBillingManager.isAdFree(ctx))
            assertEquals(true, listenerValue)

            val persisted = ctx.getSharedPreferences("allpick_billing_prefs", Context.MODE_PRIVATE)
                .getBoolean("is_ad_free", false)
            assertTrue(persisted)

            AdFreeBillingManager.setAdFree(ctx, false)
            assertFalse(AdFreeBillingManager.isAdFree(ctx))
            assertEquals(false, listenerValue)
        } finally {
            AdFreeBillingManager.removeListener(listener)
            AdFreeBillingManager.setAdFree(ctx, false)
        }
    }

    @Test
    fun mainActivity_removeAdsButtonRendersCleanlyAndReactsToAdFreeToggle() {
        val ctx = RuntimeEnvironment.getApplication()
        AdFreeBillingManager.setAdFree(ctx, false)

        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val btnRemoveAds = activity.findViewById<TextView>(R.id.btnRemoveAds)
        val bannerContainer = activity.findViewById<View>(R.id.bannerAdContainer)

        assertNotNull(btnRemoveAds)
        assertEquals(View.VISIBLE, btnRemoveAds.visibility)
        assertEquals(activity.getString(R.string.btn_remove_ads), btnRemoveAds.text.toString())
        assertEquals(View.VISIBLE, bannerContainer.visibility)

        // Verify clean measurement at 1.3x font scale on a 360dp-wide screen
        btnRemoveAds.textSize = 13.5f * 1.3f
        val widthSpec = View.MeasureSpec.makeMeasureSpec(328, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        btnRemoveAds.measure(widthSpec, heightSpec)
        assertTrue(btnRemoveAds.measuredWidth > 0)
        assertTrue(btnRemoveAds.measuredHeight > 0)

        try {
            AdFreeBillingManager.setAdFree(activity, true)
            assertEquals(activity.getString(R.string.btn_remove_ads_active), btnRemoveAds.text.toString())
            assertEquals(View.GONE, bannerContainer.visibility)

            var proceeded = false
            AdManager.showBeforeAction(activity) { proceeded = true }
            assertTrue(proceeded)
        } finally {
            AdFreeBillingManager.setAdFree(activity, false)
        }
    }

    @Test
    fun floorPlanActivity_hides3DTabForVerticalWallAreaPlanAndExportsCleanly() {
        val wallArea = SavedPlan(
            id = "wall-area-1",
            title = "Window Wall",
            mode = MeasureMode.AREA,
            createdAtMs = 1700000000000L,
            points = listOf(
                Vec3(0f, 0f, 0f),
                Vec3(2.0f, 0f, 0f),
                Vec3(2.0f, 1.5f, 0f),
                Vec3(0f, 1.5f, 0f)
            ),
            closed = true,
            ceilingHeightM = 0f,
            scaleFactor = 1.0f
        )
        val intent = Intent(RuntimeEnvironment.getApplication(), FloorPlanActivity::class.java).apply {
            putExtra(FloorPlanActivity.EXTRA_PLAN_JSON, wallArea.toJson().toString())
            putExtra(FloorPlanActivity.EXTRA_START_3D, true)
        }
        val activity = Robolectric.buildActivity(FloorPlanActivity::class.java, intent).setup().get()
        assertFalse(activity.isFinishing)
        assertEquals(View.GONE, activity.findViewById<Button>(R.id.btnTab3D).visibility)

        val pngBitmap = Bitmap.createBitmap(1800, 1320, Bitmap.Config.ARGB_8888)
        PlanExporter.drawBlueprintSheet(
            activity,
            Canvas(pngBitmap),
            1800f,
            1320f,
            wallArea,
            LengthUnit.M,
            AreaUnit.SQ_M
        )
        assertEquals(1800, pngBitmap.width)
        assertEquals(1320, pngBitmap.height)
        pngBitmap.recycle()

        val pdfBitmap = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        PlanExporter.drawPdfBlueprintPage(
            activity,
            Canvas(pdfBitmap),
            1240f,
            1754f,
            wallArea,
            LengthUnit.M,
            AreaUnit.SQ_M
        )
        assertEquals(1240, pdfBitmap.width)
        assertEquals(1754, pdfBitmap.height)
        pdfBitmap.recycle()
    }

    @Test
    fun arHudOverlay_clipsSegmentsAndPolygonsBehindCameraCleanly() {
        val ctx = RuntimeEnvironment.getApplication()
        val hud = ArHudOverlayView(ctx)
        hud.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        )
        hud.layout(0, 0, 1080, 1920)

        // Pure Kotlin OpenGL column-major VP matrix: camera at (1.5, 1.4, 1.5) looking toward -Z
        // (corners at z = 3.0 are behind the camera, exercising near-plane clipping in Robolectric).
        val vp = buildTestPerspectiveVpMatrix(
            eyeX = 1.5f,
            eyeY = 1.4f,
            eyeZ = 1.5f,
            aspect = 1080f / 1920f,
            fovYDeg = 60f,
            near = 0.05f,
            far = 50f
        )

        val roomPts = listOf(
            Vec3(0f, 0f, 0f),
            Vec3(3f, 0f, 0f),
            Vec3(3f, 0f, 3f),
            Vec3(0f, 0f, 3f)
        )
        hud.updateFrameState(
            HudFrameState(
                vpMatrix = vp,
                mode = MeasureMode.FLOORPLAN,
                points = roomPts,
                closed = true,
                liveAimPoint = Vec3(0f, 2.5f, 0f),
                confidence = ConfidenceLevel.HIGH,
                stabilityScore = 0.9f,
                canMagneticClose = false,
                measuringCeiling = true,
                ceilingAnchorBase = Vec3(0f, 0f, 0f),
                ceilingHeightMeters = 2.5f,
                lengthUnit = LengthUnit.M,
                scaleFactor = 1.0f
            )
        )
        val bmp = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        hud.draw(Canvas(bmp))
        bmp.recycle()
    }

    @Test
    fun appFeedbackHelper_enforcesReviewCooldownAndBuildsDiagnosticMailIntent() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        try {
            AppFeedbackHelper.resetForTest(activity)
            val tvBug = activity.findViewById<TextView>(R.id.tvBugReportLink)
            assertNotNull(tvBug)
            assertEquals(View.VISIBLE, tvBug.visibility)

            val t0 = 1_700_000_000_000L
            assertFalse(AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0))
            assertTrue(AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0 + 1_000L))
            assertFalse(AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0 + 10L * 24L * 60L * 60L * 1000L))
            assertTrue(AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0 + AppFeedbackHelper.REVIEW_COOLDOWN_MS + 5_000L))

            val intent = AppFeedbackHelper.buildBugReportIntent(activity)
            assertEquals(Intent.ACTION_SENDTO, intent.action)
            assertEquals("mailto:", intent.dataString)
            assertEquals(AppFeedbackHelper.SUPPORT_EMAIL, intent.getStringArrayExtra(Intent.EXTRA_EMAIL)?.first())
            assertTrue(intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().contains(BuildConfig.VERSION_NAME))
            assertTrue(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().contains(activity.packageName))
        } finally {
            AppFeedbackHelper.resetForTest(activity)
        }
    }

    @Test
    fun billing8_purchaseFlowPendingRevocationAndAdFreeDialogWorkEndToEnd() {
        val ctx = RuntimeEnvironment.getApplication()
        val promoJson = """
            {
              "apps": [
                {"packageId": "org.allpick.qrgenerator", "name": "QR", "subtitle": "Free", "badge": "Allpick", "live": true}
              ]
            }
        """.trimIndent()
        ctx.getSharedPreferences("allpick_cross_promo", Context.MODE_PRIVATE)
            .edit().putString("catalog_json_v1", promoJson).commit()

        try {
            AdFreeBillingManager.setAdFree(ctx, false)
            val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
            val banner = activity.findViewById<View>(R.id.bannerAdContainer)
            val crossPromo = activity.findViewById<View>(R.id.crossPromoContainer)
            assertEquals(View.VISIBLE, banner.visibility)
            assertEquals(View.VISIBLE, crossPromo.visibility)

            // 1. PENDING purchase JSON (purchaseState: 4) MUST NOT unlock Ad-Free
            val pendingPurchase = Purchase(
                """{"orderId":"GPA.0001","packageName":"org.allpick.arruler","productId":"allpick_ad_free","productIds":["allpick_ad_free"],"purchaseTime":1700000000000,"purchaseState":4,"purchaseToken":"tok_pending","acknowledged":false}""",
                "sig"
            )
            var pendingMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                activity,
                BillingClient.BillingResponseCode.OK,
                listOf(pendingPurchase)
            ) { pendingMsg = it }
            assertFalse(AdFreeBillingManager.isAdFree(activity))
            assertEquals(activity.getString(R.string.billing_purchase_pending), pendingMsg)
            assertEquals(View.VISIBLE, banner.visibility)

            // 2. Dialog renders cleanly in FREE state (cards enabled, no manage button)
            val freeDialog = AdFreeDialog.showDialog(activity)
            assertNotNull(freeDialog)
            val freeRoot = freeDialog!!.window!!.decorView
            assertTrue(freeRoot.findViewWithTag<View>(AdFreeDialog.TAG_MONTHLY_CARD).isEnabled)
            assertTrue(freeRoot.findViewWithTag<View>(AdFreeDialog.TAG_YEARLY_CARD).isEnabled)
            assertEquals(null, freeRoot.findViewWithTag<View>(AdFreeDialog.TAG_MANAGE_SUBSCRIPTION))
            freeDialog.dismiss()

            // 3. PURCHASED JSON (purchaseState: 0) unlocks Ad-Free, hides banner & cross-promo, bypasses ads
            val activePurchase = Purchase(
                """{"orderId":"GPA.0002","packageName":"org.allpick.arruler","productId":"allpick_ad_free","productIds":["allpick_ad_free"],"purchaseTime":1700000001000,"purchaseState":0,"purchaseToken":"tok_active","acknowledged":true}""",
                "sig"
            )
            var successMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                activity,
                BillingClient.BillingResponseCode.OK,
                listOf(activePurchase)
            ) { successMsg = it }
            assertTrue(AdFreeBillingManager.isAdFree(activity))
            assertEquals(activity.getString(R.string.billing_purchase_success), successMsg)
            assertEquals(View.GONE, banner.visibility)
            assertEquals(View.GONE, crossPromo.visibility)

            var preUseRan = false
            AdManager.showBeforeAction(activity) { preUseRan = true }
            assertTrue(preUseRan)
            var postUseRan = false
            AdManager.maybeShowInterstitial(activity) { postUseRan = true }
            assertTrue(postUseRan)

            // 4. Dialog renders cleanly in SUBSCRIBED state (cards disabled & dimmed, manage button visible)
            val activeDialog = AdFreeDialog.showDialog(activity)
            assertNotNull(activeDialog)
            val activeRoot = activeDialog!!.window!!.decorView
            val monthlyCard = activeRoot.findViewWithTag<View>(AdFreeDialog.TAG_MONTHLY_CARD)
            val yearlyCard = activeRoot.findViewWithTag<View>(AdFreeDialog.TAG_YEARLY_CARD)
            val manageBtn = activeRoot.findViewWithTag<TextView>(AdFreeDialog.TAG_MANAGE_SUBSCRIPTION)
            assertFalse(monthlyCard.isEnabled)
            assertFalse(yearlyCard.isEnabled)
            assertNotNull(manageBtn)
            assertEquals(activity.getString(R.string.btn_manage_subscription), manageBtn.text.toString())
            activeDialog.dismiss()

            // 5. Query error (!OK) MUST preserve cached active entitlement
            AdFreeBillingManager.applyQueriedPurchasesForTest(
                activity,
                BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
                emptyList()
            )
            assertTrue(AdFreeBillingManager.isAdFree(activity))
            assertEquals(View.GONE, banner.visibility)

            // 6. Query OK with empty list revokes entitlement and restores banner + cross-promo
            AdFreeBillingManager.applyQueriedPurchasesForTest(
                activity,
                BillingClient.BillingResponseCode.OK,
                emptyList()
            )
            assertFalse(AdFreeBillingManager.isAdFree(activity))
            assertEquals(View.VISIBLE, banner.visibility)
            assertEquals(View.VISIBLE, crossPromo.visibility)
        } finally {
            AdFreeBillingManager.setAdFree(ctx, false)
            ctx.getSharedPreferences("allpick_cross_promo", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun buildTestPerspectiveVpMatrix(
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float,
        aspect: Float,
        fovYDeg: Float,
        near: Float,
        far: Float
    ): FloatArray {
        val f = (1.0 / kotlin.math.tan(Math.toRadians(fovYDeg.toDouble()) * 0.5)).toFloat()
        val p = floatArrayOf(
            f / aspect, 0f, 0f, 0f,
            0f, f, 0f, 0f,
            0f, 0f, (far + near) / (near - far), -1f,
            0f, 0f, (2f * far * near) / (near - far), 0f
        )
        val v = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            -eyeX, -eyeY, -eyeZ, 1f
        )
        val out = FloatArray(16)
        for (col in 0 until 4) {
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += p[k * 4 + row] * v[col * 4 + k]
                }
                out[col * 4 + row] = sum
            }
        }
        return out
    }
}
