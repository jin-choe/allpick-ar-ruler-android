package org.allpick.arruler

import android.content.Intent
import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasureMode
import org.allpick.arruler.engine.SavedPlan
import org.allpick.arruler.engine.Vec3
import org.allpick.arruler.export.PlanExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

        val pdf = PlanExporter.exportPdf(activity, demo, LengthUnit.M, AreaUnit.PYEONG)
        assertEquals("application/pdf", pdf.mimeType)
        assertTrue(pdf.shareUri.toString().isNotEmpty())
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
}
