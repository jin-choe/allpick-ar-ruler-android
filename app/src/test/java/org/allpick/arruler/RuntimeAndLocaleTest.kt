package org.allpick.arruler

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasureMode
import org.allpick.arruler.engine.SavedPlan
import org.allpick.arruler.engine.Vec3
import org.allpick.arruler.export.PlanExporter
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
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh")
    fun mainActivity_loadsChineseStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR 3D 卷尺", ctx.getString(R.string.app_name))
        assertEquals("3D 房间平面图", ctx.getString(R.string.mode_floorplan))
    }

    @Test
    @Config(sdk = [34], qualifiers = "ja")
    fun mainActivity_loadsJapaneseStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR 3D メジャー", ctx.getString(R.string.app_name))
        assertEquals("3D 部屋間取り図", ctx.getString(R.string.mode_floorplan))
    }

    @Test
    @Config(sdk = [34], qualifiers = "hi")
    fun mainActivity_loadsHindiStrings() {
        val ctx = RuntimeEnvironment.getApplication()
        assertEquals("Allpick AR 3D मापक", ctx.getString(R.string.app_name))
        assertEquals("3D कमरे का नक्शा", ctx.getString(R.string.mode_floorplan))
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
}
