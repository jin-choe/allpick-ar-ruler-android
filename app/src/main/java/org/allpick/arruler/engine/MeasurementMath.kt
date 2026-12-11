package org.allpick.arruler.engine

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )
    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else Vec3(0f, 0f, 0f)
    }
}

data class Vec2(val x: Float, val y: Float)

data class CeilingRayEstimate(
    val anchorBase: Vec3,
    val topPoint: Vec3,
    val heightMeters: Float,
    val alignmentCos: Float
)

enum class LengthUnit(val code: String) {
    CM("cm"),
    M("m"),
    MM("mm"),
    INCH("in"),
    FT("ft");

    fun next(): LengthUnit {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        fun fromCode(code: String?): LengthUnit =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: CM
    }
}

enum class AreaUnit(val code: String) {
    SQ_M("m²"),
    PYEONG("pyeong"),
    SQ_FT("ft²"),
    TATAMI("tatami");

    fun next(): AreaUnit {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        fun fromCode(code: String?): AreaUnit =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: SQ_M
    }
}

enum class MeasureMode(val id: String) {
    STRAIGHT("straight"),
    AREA("area"),
    FLOORPLAN("floorplan");

    companion object {
        fun fromId(id: String?): MeasureMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: STRAIGHT
    }
}

enum class ConfidenceLevel {
    HIGH,
    MEDIUM,
    LOW
}

enum class HitSource {
    PLANE_POLYGON,
    RAW_DEPTH,
    DEPTH_POINT,
    FEATURE_POINT,
    NONE
}

data class RoomMetrics(
    val floorAreaSqM: Float,
    val perimeterM: Float,
    val ceilingHeightM: Float,
    val wallAreaSqM: Float,
    val volumeCubicM: Float,
    val wallLengthsM: List<Float>
)

data class SavedPlan(
    val id: String,
    val title: String,
    val mode: MeasureMode,
    val createdAtMs: Long,
    val points: List<Vec3>,
    val closed: Boolean,
    val ceilingHeightM: Float,
    val scaleFactor: Float
) {
    fun toJson(): JSONObject {
        val arr = JSONArray()
        for (p in points) {
            arr.put(JSONObject().apply {
                put("x", p.x.toDouble())
                put("y", p.y.toDouble())
                put("z", p.z.toDouble())
            })
        }
        return JSONObject().apply {
            put("id", id)
            put("title", title)
            put("mode", mode.id)
            put("createdAtMs", createdAtMs)
            put("points", arr)
            put("closed", closed)
            put("ceilingHeightM", ceilingHeightM.toDouble())
            put("scaleFactor", scaleFactor.toDouble())
        }
    }

    companion object {
        fun fromJson(obj: JSONObject): SavedPlan? {
            return try {
                val id = obj.optString("id", "").trim()
                if (id.isEmpty()) return null
                val arr = obj.optJSONArray("points") ?: JSONArray()
                val pts = ArrayList<Vec3>(arr.length())
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    pts.add(
                        Vec3(
                            p.optDouble("x", 0.0).toFloat(),
                            p.optDouble("y", 0.0).toFloat(),
                            p.optDouble("z", 0.0).toFloat()
                        )
                    )
                }
                SavedPlan(
                    id = id,
                    title = obj.optString("title", "Room Plan"),
                    mode = MeasureMode.fromId(obj.optString("mode", "floorplan")),
                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                    points = pts,
                    closed = obj.optBoolean("closed", true),
                    ceilingHeightM = obj.optDouble("ceilingHeightM", 2.4).toFloat(),
                    scaleFactor = obj.optDouble("scaleFactor", 1.0).toFloat().coerceIn(0.70f, 1.30f)
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * Rolling temporal median filter that smooths multi-frame 3D world points to remove
 * ARCore hand jitter and raw depth spikes before locking a measurement vertex.
 */
class PointStabilizer(
    private val windowSize: Int = 7,
    private val maxSpreadMeters: Float = 0.055f
) {
    private val buffer = ArrayDeque<Vec3>()

    fun clear() {
        buffer.clear()
    }

    fun addSample(sample: Vec3): Vec3 {
        if (buffer.isNotEmpty()) {
            val last = buffer.last()
            val jump = MeasurementMath.distance3D(last, sample, 1.0f)
            // If user deliberately aimed at a completely different area (> 8cm jump), reset window immediately.
            if (jump > maxSpreadMeters * 1.6f) {
                buffer.clear()
            }
        }
        buffer.addLast(sample)
        while (buffer.size > windowSize) {
            buffer.removeFirst()
        }
        return stabilizedPoint() ?: sample
    }

    fun sampleCount(): Int = buffer.size

    fun stabilizedPoint(): Vec3? {
        if (buffer.isEmpty()) return null
        if (buffer.size == 1) return buffer.first()
        val xs = buffer.map { it.x }.sorted()
        val ys = buffer.map { it.y }.sorted()
        val zs = buffer.map { it.z }.sorted()
        val mid = buffer.size / 2
        return if (buffer.size % 2 == 1) {
            Vec3(xs[mid], ys[mid], zs[mid])
        } else {
            Vec3(
                (xs[mid - 1] + xs[mid]) * 0.5f,
                (ys[mid - 1] + ys[mid]) * 0.5f,
                (zs[mid - 1] + zs[mid]) * 0.5f
            )
        }
    }

    /**
     * Returns stability ratio in [0f, 1f]: 1.0 means tightly clustered across frames.
     */
    fun stabilityScore(): Float {
        if (buffer.size < 2) return 0.5f
        val center = stabilizedPoint() ?: return 0f
        var maxDist = 0f
        for (p in buffer) {
            val d = MeasurementMath.distance3D(center, p, 1.0f)
            if (d > maxDist) maxDist = d
        }
        return (1f - (maxDist / maxSpreadMeters)).coerceIn(0f, 1f)
    }
}

object MeasurementMath {
    const val PYEONG_SQ_M = 3.305785f
    const val SQ_FT_PER_SQ_M = 10.76391f
    const val TATAMI_SQ_M = 1.6562f
    const val MIN_CALIBRATION = 0.70f
    const val MAX_CALIBRATION = 1.30f

    fun distance3D(a: Vec3, b: Vec3, scaleFactor: Float = 1.0f): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val dz = b.z - a.z
        return sqrt(dx * dx + dy * dy + dz * dz) * scaleFactor
    }

    fun distanceXZ(a: Vec3, b: Vec3, scaleFactor: Float = 1.0f): Float {
        return hypot((b.x - a.x).toDouble(), (b.z - a.z).toDouble()).toFloat() * scaleFactor
    }

    fun medianY(points: List<Vec3>): Float {
        if (points.isEmpty()) return 0f
        val sortedY = points.map { it.y }.sorted()
        val mid = sortedY.size / 2
        return if (sortedY.size % 2 == 1) sortedY[mid] else (sortedY[mid - 1] + sortedY[mid]) * 0.5f
    }

    /**
     * Projects all floor vertices onto a single unified median Y floor plane so
     * slight vertical AR drift never distorts room floorplan geometry.
     */
    fun projectToFloorPlane(points: List<Vec3>): List<Vec3> {
        if (points.isEmpty()) return emptyList()
        val floorY = medianY(points)
        return points.map { Vec3(it.x, floorY, it.z) }
    }

    /**
     * Intersects a 3D camera center ray (rayOrigin + t * rayDir) with the horizontal plane y = planeY.
     * Ensures reticle-aligned floor corner placement even when hit-tests miss dark corners or strike walls.
     */
    fun intersectRayWithHorizontalPlane(
        rayOrigin: Vec3,
        rayDir: Vec3,
        planeY: Float,
        minDistance: Float = 0.20f,
        maxDistance: Float = 12.0f
    ): Vec3? {
        val dir = rayDir.normalized()
        if (abs(dir.y) < 0.03f) return null
        val t = (planeY - rayOrigin.y) / dir.y
        if (t < minDistance || t > maxDistance) return null
        return Vec3(
            x = rayOrigin.x + dir.x * t,
            y = planeY,
            z = rayOrigin.z + dir.z * t
        )
    }

    /**
     * Estimates ceiling height along the vertical axis rising from the floor corner best aligned
     * with the camera center ray. Works reliably even on featureless white ceilings without requiring
     * ARCore plane or depth hits on the ceiling itself.
     */
    fun estimateCeilingHeightFromRay(
        rayOrigin: Vec3,
        rayDir: Vec3,
        floorPoints: List<Vec3>,
        floorY: Float,
        preferredAnchor: Vec3? = null,
        minHeightMeters: Float = 0.25f,
        maxHeightMeters: Float = 8.0f
    ): CeilingRayEstimate? {
        if (floorPoints.isEmpty()) return null
        val dir = rayDir.normalized()
        val horizLenSq = dir.x * dir.x + dir.z * dir.z
        if (horizLenSq < 1e-4f) return null
        val horizLen = sqrt(horizLenSq)
        val fwdX = dir.x / horizLen
        val fwdZ = dir.z / horizLen

        var bestPt: Vec3? = null
        var bestScore = Float.NEGATIVE_INFINITY
        var bestAlign = -1f

        for (pt in floorPoints) {
            val dx = pt.x - rayOrigin.x
            val dz = pt.z - rayOrigin.z
            val distXZ = hypot(dx.toDouble(), dz.toDouble()).toFloat()
            if (distXZ < 0.12f) continue
            val align = (dx * fwdX + dz * fwdZ) / distXZ
            if (align < 0.20f) continue
            val stickyBonus = if (preferredAnchor != null && distanceXZ(pt, preferredAnchor, 1.0f) < 0.05f) {
                0.08f
            } else {
                0f
            }
            val score = align + stickyBonus
            if (score > bestScore) {
                bestScore = score
                bestAlign = align
                bestPt = pt
            }
        }

        val anchor = bestPt ?: return null
        val t = ((anchor.x - rayOrigin.x) * dir.x + (anchor.z - rayOrigin.z) * dir.z) / horizLenSq
        if (t < 0.15f || t > 15.0f) return null

        val ceilY = rayOrigin.y + t * dir.y
        val rawHeight = ceilY - floorY
        if (rawHeight < 0.05f) return null

        val clampedHeight = rawHeight.coerceIn(minHeightMeters, maxHeightMeters)
        val anchorBase = Vec3(anchor.x, floorY, anchor.z)
        val topPoint = Vec3(anchor.x, floorY + clampedHeight, anchor.z)
        return CeilingRayEstimate(
            anchorBase = anchorBase,
            topPoint = topPoint,
            heightMeters = clampedHeight,
            alignmentCos = bestAlign
        )
    }

    /**
     * Snaps candidate vertex on the XZ plane so the segment (prev -> candidate) aligns
     * to 0° / 90° / 180° / 270° relative to [referenceDirXZ] when within [thresholdDeg].
     */
    fun snapOrthogonalXZ(
        prev: Vec3,
        candidate: Vec3,
        referenceDirXZ: Vec2,
        thresholdDeg: Float = 7.5f
    ): Vec3 {
        val dx = candidate.x - prev.x
        val dz = candidate.z - prev.z
        val dist = hypot(dx.toDouble(), dz.toDouble()).toFloat()
        if (dist < 0.03f) return candidate

        val refLen = hypot(referenceDirXZ.x.toDouble(), referenceDirXZ.y.toDouble()).toFloat()
        if (refLen < 1e-4f) return candidate

        val refAngle = atan2(referenceDirXZ.y.toDouble(), referenceDirXZ.x.toDouble())
        val candAngle = atan2(dz.toDouble(), dx.toDouble())
        val relAngle = normalizeAngleRad(candAngle - refAngle)
        val step = PI / 2.0
        val nearestMultiple = (relAngle / step).roundToInt() * step
        val diffDeg = Math.toDegrees(abs(relAngle - nearestMultiple))

        if (diffDeg <= thresholdDeg) {
            val snappedAngle = refAngle + nearestMultiple
            return Vec3(
                x = prev.x + (cos(snappedAngle) * dist).toFloat(),
                y = prev.y,
                z = prev.z + (sin(snappedAngle) * dist).toFloat()
            )
        }
        return Vec3(candidate.x, prev.y, candidate.z)
    }

    private fun normalizeAngleRad(rad: Double): Double {
        var r = rad
        while (r <= -PI) r += 2.0 * PI
        while (r > PI) r -= 2.0 * PI
        return r
    }

    /**
     * Magnetic loop closure check when user moves near the first corner in Polygon/Room mode.
     */
    fun canAutoCloseLoop(
        firstPoint: Vec3,
        candidate: Vec3,
        existingPointCount: Int,
        thresholdMeters: Float = 0.14f
    ): Boolean {
        if (existingPointCount < 3) return false
        return distanceXZ(firstPoint, candidate, 1.0f) <= thresholdMeters
    }

    /**
     * Scales magnetic close radius to the polygon's segment scale (3.5cm..14cm) so small desktop
     * objects do not prematurely snap closed while full rooms retain a generous 14cm snap zone.
     */
    fun adaptiveCloseThresholdMeters(
        points: List<Vec3>,
        use3D: Boolean = false
    ): Float {
        if (points.size < 2) return 0.14f
        var totalLen = 0f
        var count = 0
        for (i in 0 until points.size - 1) {
            val seg = if (use3D) distance3D(points[i], points[i + 1], 1.0f)
            else distanceXZ(points[i], points[i + 1], 1.0f)
            if (seg > 0.01f) {
                totalLen += seg
                count++
            }
        }
        if (count == 0) return 0.14f
        val avgSeg = totalLen / count
        return (avgSeg * 0.18f).coerceIn(0.035f, 0.14f)
    }

    fun canAutoCloseLoopAdaptive(
        points: List<Vec3>,
        candidate: Vec3,
        use3D: Boolean = false
    ): Boolean {
        if (points.size < 3) return false
        val threshold = adaptiveCloseThresholdMeters(points, use3D)
        val dist = if (use3D) distance3D(points.first(), candidate, 1.0f)
        else distanceXZ(points.first(), candidate, 1.0f)
        return dist <= threshold
    }

    /**
     * Computes the Newell normal vector of a 3D polygon. Its magnitude equals 2 * area on the
     * polygon's best-fit plane (works for floors, vertical walls, and tilted surfaces alike).
     */
    fun polygonNewellNormal(points: List<Vec3>): Vec3 {
        if (points.size < 3) return Vec3(0f, 1f, 0f)
        var nx = 0.0
        var ny = 0.0
        var nz = 0.0
        val n = points.size
        for (i in 0 until n) {
            val a = points[i]
            val b = points[(i + 1) % n]
            nx += (a.y.toDouble() - b.y.toDouble()) * (a.z.toDouble() + b.z.toDouble())
            ny += (a.z.toDouble() - b.z.toDouble()) * (a.x.toDouble() + b.x.toDouble())
            nz += (a.x.toDouble() - b.x.toDouble()) * (a.y.toDouble() + b.y.toDouble())
        }
        return Vec3(nx.toFloat(), ny.toFloat(), nz.toFloat())
    }

    fun isHorizontalPlane(points: List<Vec3>): Boolean {
        if (points.size < 2) return true
        if (points.size == 2) {
            val dy = abs(points[1].y - points[0].y)
            val dxz = distanceXZ(points[0], points[1], 1.0f)
            return dxz > 0.01f && dy <= maxOf(0.10f, dxz * 0.22f)
        }
        val normal = polygonNewellNormal(points)
        val len = normal.length()
        if (len < 1e-6f) {
            val ySpread = (points.maxOf { it.y } - points.minOf { it.y })
            return ySpread <= 0.15f
        }
        return abs(normal.y / len) >= 0.78f
    }

    /**
     * Computes polygon area in square meters on the XZ floor plane using the Shoelace formula.
     */
    fun polygonAreaSqMeters(points: List<Vec3>, scaleFactor: Float = 1.0f): Float {
        if (points.size < 3) return 0f
        var sum = 0.0
        val n = points.size
        for (i in 0 until n) {
            val a = points[i]
            val b = points[(i + 1) % n]
            sum += (a.x.toDouble() * b.z.toDouble()) - (b.x.toDouble() * a.z.toDouble())
        }
        return (abs(sum) * 0.5 * scaleFactor * scaleFactor).toFloat()
    }

    /**
     * Computes polygon area in square meters on an arbitrary 3D plane (floors, walls, slopes)
     * using Newell's method. Matches [polygonAreaSqMeters] identically on horizontal floors.
     */
    fun polygonArea3DSqMeters(points: List<Vec3>, scaleFactor: Float = 1.0f): Float {
        if (points.size < 3) return 0f
        val normal = polygonNewellNormal(points)
        return (normal.length().toDouble() * 0.5 * scaleFactor * scaleFactor).toFloat()
    }

    fun polygonPerimeterMeters(
        points: List<Vec3>,
        closed: Boolean,
        scaleFactor: Float = 1.0f
    ): Float {
        if (points.size < 2) return 0f
        var total = 0f
        for (i in 0 until points.size - 1) {
            total += distanceXZ(points[i], points[i + 1], scaleFactor)
        }
        if (closed && points.size >= 3) {
            total += distanceXZ(points.last(), points.first(), scaleFactor)
        }
        return total
    }

    fun polygonPerimeter3DMeters(
        points: List<Vec3>,
        closed: Boolean,
        scaleFactor: Float = 1.0f
    ): Float {
        if (points.size < 2) return 0f
        var total = 0f
        for (i in 0 until points.size - 1) {
            total += distance3D(points[i], points[i + 1], scaleFactor)
        }
        if (closed && points.size >= 3) {
            total += distance3D(points.last(), points.first(), scaleFactor)
        }
        return total
    }

    fun computeRoomMetrics(
        floorPoints: List<Vec3>,
        closed: Boolean,
        ceilingHeightMeters: Float,
        scaleFactor: Float = 1.0f,
        use3DPlane: Boolean = false
    ): RoomMetrics {
        val workingPts = if (use3DPlane) floorPoints else projectToFloorPlane(floorPoints)
        val safeHeight = (ceilingHeightMeters * scaleFactor).coerceAtLeast(0f)
        val wallLengths = ArrayList<Float>()
        if (workingPts.size >= 2) {
            for (i in 0 until workingPts.size - 1) {
                val seg = if (use3DPlane) {
                    distance3D(workingPts[i], workingPts[i + 1], scaleFactor)
                } else {
                    distanceXZ(workingPts[i], workingPts[i + 1], scaleFactor)
                }
                wallLengths.add(seg)
            }
            if (closed && workingPts.size >= 3) {
                val closeSeg = if (use3DPlane) {
                    distance3D(workingPts.last(), workingPts.first(), scaleFactor)
                } else {
                    distanceXZ(workingPts.last(), workingPts.first(), scaleFactor)
                }
                wallLengths.add(closeSeg)
            }
        }
        val perimeter = wallLengths.sum()
        val floorArea = if (workingPts.size >= 3) {
            if (use3DPlane) polygonArea3DSqMeters(workingPts, scaleFactor)
            else polygonAreaSqMeters(workingPts, scaleFactor)
        } else {
            0f
        }
        val wallArea = perimeter * safeHeight
        val volume = floorArea * safeHeight
        return RoomMetrics(
            floorAreaSqM = floorArea,
            perimeterM = perimeter,
            ceilingHeightM = safeHeight,
            wallAreaSqM = wallArea,
            volumeCubicM = volume,
            wallLengthsM = wallLengths
        )
    }

    fun computePlanMetrics(plan: SavedPlan): RoomMetrics {
        val use3D = plan.mode == MeasureMode.STRAIGHT ||
            (plan.mode == MeasureMode.AREA && !isHorizontalPlane(plan.points))
        return computeRoomMetrics(
            floorPoints = plan.points,
            closed = plan.closed,
            ceilingHeightMeters = plan.ceilingHeightM,
            scaleFactor = plan.scaleFactor,
            use3DPlane = use3D
        )
    }

    /**
     * Computes scale calibration multiplier from a user's known-object measurement.
     * E.g. if a real 8.56 cm credit card measured as 8.35 cm, factor = 8.56 / 8.35 = 1.0251.
     */
    fun computeCalibrationFactor(
        rawMeasuredMeters: Float,
        knownActualMeters: Float
    ): Float {
        if (rawMeasuredMeters <= 0.005f || knownActualMeters <= 0.005f) return 1.0f
        return (knownActualMeters / rawMeasuredMeters).coerceIn(MIN_CALIBRATION, MAX_CALIBRATION)
    }

    fun formatLength(
        meters: Float,
        unit: LengthUnit,
        locale: Locale = Locale.getDefault()
    ): String {
        val safe = meters.coerceAtLeast(0f)
        return when (unit) {
            LengthUnit.CM -> String.format(locale, "%.1f cm", safe * 100f)
            LengthUnit.M -> String.format(locale, "%.2f m", safe)
            LengthUnit.MM -> String.format(locale, "%.0f mm", safe * 1000f)
            LengthUnit.INCH -> String.format(locale, "%.1f in", safe * 39.37008f)
            LengthUnit.FT -> {
                val totalInches = safe * 39.37008f
                val feet = (totalInches / 12f).toInt()
                val inches = totalInches - feet * 12f
                String.format(locale, "%d' %.1f\"", feet, inches)
            }
        }
    }

    fun sqMetersToPyeong(sqM: Float): Float = sqM / PYEONG_SQ_M
    fun sqMetersToSqFt(sqM: Float): Float = sqM * SQ_FT_PER_SQ_M
    fun sqMetersToTatami(sqM: Float): Float = sqM / TATAMI_SQ_M

    fun formatArea(
        sqMeters: Float,
        unit: AreaUnit,
        pyeongLabel: String = "평",
        tatamiLabel: String = "畳",
        locale: Locale = Locale.getDefault()
    ): String {
        val safe = sqMeters.coerceAtLeast(0f)
        return when (unit) {
            AreaUnit.SQ_M -> if (safe > 0f && safe < 0.01f) {
                String.format(locale, "%.1f cm²", safe * 10000f)
            } else {
                String.format(locale, "%.2f m²", safe)
            }
            AreaUnit.PYEONG -> String.format(locale, "%.2f %s", sqMetersToPyeong(safe), pyeongLabel)
            AreaUnit.SQ_FT -> String.format(locale, "%.1f ft²", sqMetersToSqFt(safe))
            AreaUnit.TATAMI -> String.format(locale, "%.1f %s", sqMetersToTatami(safe), tatamiLabel)
        }
    }

    fun formatVolume(cubicMeters: Float, locale: Locale = Locale.getDefault()): String {
        return String.format(locale, "%.2f m³", cubicMeters.coerceAtLeast(0f))
    }

    /**
     * Normalizes 3D floor points into 2D architectural coordinates centered at origin.
     */
    fun toCentered2D(points: List<Vec3>): List<Vec2> {
        if (points.isEmpty()) return emptyList()
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        for (p in points) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.z < minZ) minZ = p.z
            if (p.z > maxZ) maxZ = p.z
        }
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        return points.map { Vec2(it.x - cx, it.z - cz) }
    }

    /**
     * Projects any 3D plan polygon into centered 2D blueprint coordinates.
     * Horizontal floors keep standard XZ top-down layout; vertical walls or tilted polygons
     * are unfolded onto their own best-fit 2D plane so blueprints never collapse into a line.
     */
    fun toCentered2DForPlan(points: List<Vec3>, mode: MeasureMode): List<Vec2> {
        if (points.isEmpty()) return emptyList()
        if (mode == MeasureMode.FLOORPLAN || isHorizontalPlane(points)) {
            return toCentered2D(projectToFloorPlane(points))
        }
        if (points.size == 2) {
            val len = distance3D(points[0], points[1], 1.0f)
            return listOf(Vec2(-len * 0.5f, 0f), Vec2(len * 0.5f, 0f))
        }

        val normal = polygonNewellNormal(points).normalized()
        if (normal.length() < 0.5f) {
            return toCentered2D(points)
        }

        val worldUp = Vec3(0f, 1f, 0f)
        var uAxis = worldUp.cross(normal).normalized()
        if (uAxis.length() < 0.5f) {
            uAxis = Vec3(1f, 0f, 0f).cross(normal).normalized()
        }
        var vAxis = normal.cross(uAxis).normalized()
        if (vAxis.y < 0f) {
            vAxis = vAxis * -1f
        }

        // Screen Y points downward, so negate vAxis to keep world-up at the top of the 2D blueprint.
        val raw2d = points.map { p -> Vec2(p.dot(uAxis), -p.dot(vAxis)) }
        var minU = Float.MAX_VALUE
        var maxU = -Float.MAX_VALUE
        var minV = Float.MAX_VALUE
        var maxV = -Float.MAX_VALUE
        for (p in raw2d) {
            if (p.x < minU) minU = p.x
            if (p.x > maxU) maxU = p.x
            if (p.y < minV) minV = p.y
            if (p.y > maxV) maxV = p.y
        }
        val cu = (minU + maxU) * 0.5f
        val cv = (minV + maxV) * 0.5f
        return raw2d.map { Vec2(it.x - cu, it.y - cv) }
    }
}
