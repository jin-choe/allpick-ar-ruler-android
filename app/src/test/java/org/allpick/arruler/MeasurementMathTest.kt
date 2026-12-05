package org.allpick.arruler

import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasureMode
import org.allpick.arruler.engine.MeasurementMath
import org.allpick.arruler.engine.PointStabilizer
import org.allpick.arruler.engine.SavedPlan
import org.allpick.arruler.engine.Vec2
import org.allpick.arruler.engine.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class MeasurementMathTest {

    @Test
    fun distance3D_computesAccurateEuclideanAndScale() {
        val a = Vec3(0f, 0f, 0f)
        val b = Vec3(3f, 4f, 0f)
        assertEquals(5.0f, MeasurementMath.distance3D(a, b, 1.0f), 0.0001f)
        assertEquals(5.1f, MeasurementMath.distance3D(a, b, 1.02f), 0.001f)
    }

    @Test
    fun pointStabilizer_rejectsOutlierSpikeWithMedian() {
        val stab = PointStabilizer(windowSize = 7, maxSpreadMeters = 0.055f)
        stab.addSample(Vec3(1.000f, 0.000f, 2.000f))
        stab.addSample(Vec3(1.002f, 0.001f, 2.001f))
        stab.addSample(Vec3(0.999f, -0.001f, 1.999f))
        // Sudden 4cm depth noise spike
        stab.addSample(Vec3(1.040f, 0.030f, 2.040f))
        val out = stab.addSample(Vec3(1.001f, 0.000f, 2.000f))

        assertEquals(1.001f, out.x, 0.003f)
        assertEquals(0.000f, out.y, 0.003f)
        assertEquals(2.000f, out.z, 0.003f)
    }

    @Test
    fun snapOrthogonalXZ_snapsNear90DegreesToExactRightAngle() {
        val prev = Vec3(4.0f, 0f, 0.0f)
        val refDir = Vec2(1.0f, 0.0f) // +X axis
        // 86 degrees (~4 deg off 90°)
        val candidate = Vec3(4.20f, 0.05f, 3.00f)
        val snapped = MeasurementMath.snapOrthogonalXZ(prev, candidate, refDir, thresholdDeg = 7.5f)

        // Should snap x back to 4.0f and keep unified floor y = 0f
        assertEquals(4.0f, snapped.x, 0.001f)
        assertEquals(0.0f, snapped.y, 0.0001f)
        assertTrue(snapped.z > 2.99f)
    }

    @Test
    fun snapOrthogonalXZ_preservesDiagonal45Degrees() {
        val prev = Vec3(0f, 0f, 0f)
        val refDir = Vec2(1f, 0f)
        val candidate = Vec3(2.0f, 0f, 2.0f) // 45 degrees
        val out = MeasurementMath.snapOrthogonalXZ(prev, candidate, refDir, thresholdDeg = 7.5f)
        assertEquals(2.0f, out.x, 0.001f)
        assertEquals(2.0f, out.z, 0.001f)
    }

    @Test
    fun polygonAreaAndRoomMetrics_exactForRectangleAndPyeongConversion() {
        // 4.0m x 3.0m room = 12.0 m², perimeter = 14.0m, ceiling = 2.5m
        // wall area = 35.0 m², volume = 30.0 m³
        val room = listOf(
            Vec3(0f, 0.02f, 0f),
            Vec3(4f, -0.01f, 0f),
            Vec3(4f, 0.00f, 3f),
            Vec3(0f, 0.01f, 3f)
        )
        val metrics = MeasurementMath.computeRoomMetrics(room, closed = true, ceilingHeightMeters = 2.5f)
        assertEquals(12.0f, metrics.floorAreaSqM, 0.001f)
        assertEquals(14.0f, metrics.perimeterM, 0.001f)
        assertEquals(2.5f, metrics.ceilingHeightM, 0.001f)
        assertEquals(35.0f, metrics.wallAreaSqM, 0.001f)
        assertEquals(30.0f, metrics.volumeCubicM, 0.001f)
        assertEquals(4, metrics.wallLengthsM.size)

        // 12 m² / 3.305785 = 3.63 평
        assertEquals(3.63f, MeasurementMath.sqMetersToPyeong(12.0f), 0.01f)
        assertEquals(129.17f, MeasurementMath.sqMetersToSqFt(12.0f), 0.05f)
    }

    @Test
    fun calibrationFactor_computesCorrectRatioAndClampsSafely() {
        // Real credit card 8.56cm measured as 8.35cm -> 1.02515x
        val factor = MeasurementMath.computeCalibrationFactor(0.0835f, 0.0856f)
        assertEquals(1.0251f, factor, 0.002f)

        // Extreme typo safely clamped to [0.70, 1.30]
        assertEquals(MeasurementMath.MAX_CALIBRATION, MeasurementMath.computeCalibrationFactor(0.05f, 1.0f), 0.0001f)
        assertEquals(MeasurementMath.MIN_CALIBRATION, MeasurementMath.computeCalibrationFactor(1.0f, 0.1f), 0.0001f)
    }

    @Test
    fun magneticLoopClosure_requiresAtLeast3PointsAndCloseDistance() {
        val start = Vec3(0f, 0f, 0f)
        assertFalse(MeasurementMath.canAutoCloseLoop(start, Vec3(0.05f, 0f, 0.05f), existingPointCount = 2))
        assertTrue(MeasurementMath.canAutoCloseLoop(start, Vec3(0.05f, 0f, 0.05f), existingPointCount = 3))
        assertFalse(MeasurementMath.canAutoCloseLoop(start, Vec3(0.50f, 0f, 0.50f), existingPointCount = 4))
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
    fun unitFormatters_formatAllUnitsCleanly() {
        assertEquals("125.0 cm", MeasurementMath.formatLength(1.25f, LengthUnit.CM, Locale.US))
        assertEquals("1.25 m", MeasurementMath.formatLength(1.25f, LengthUnit.M, Locale.US))
        assertEquals("1250 mm", MeasurementMath.formatLength(1.25f, LengthUnit.MM, Locale.US))
        assertTrue(MeasurementMath.formatLength(1.0f, LengthUnit.FT, Locale.US).startsWith("3'"))
        assertEquals("3.63 평", MeasurementMath.formatArea(12.0f, AreaUnit.PYEONG, "평", "畳", Locale.US))
    }
}
