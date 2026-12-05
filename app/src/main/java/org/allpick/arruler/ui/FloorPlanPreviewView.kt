package org.allpick.arruler.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasurementMath
import org.allpick.arruler.engine.SavedPlan
import org.allpick.arruler.engine.Vec2
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Interactive 2D Architectural Blueprint + 3D Isometric Rotatable Room Preview View.
 * Drag horizontally/vertically in 3D mode to inspect walls and ceiling volume from any angle!
 */
class FloorPlanPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var is3DMode: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var lengthUnit: LengthUnit = LengthUnit.M
        set(value) {
            field = value
            invalidate()
        }

    var areaUnit: AreaUnit = AreaUnit.SQ_M
        set(value) {
            field = value
            invalidate()
        }

    var pyeongLabel: String = "평"
    var tatamiLabel: String = "畳"

    private var plan: SavedPlan? = null
    private var yawDeg: Float = 38f
    private var pitchDeg: Float = 28f
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    fun setPlan(savedPlan: SavedPlan) {
        plan = savedPlan
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!is3DMode) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastTouchX = event.x
                lastTouchY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                lastTouchX = event.x
                lastTouchY = event.y
                yawDeg = (yawDeg + dx * 0.45f) % 360f
                pitchDeg = (pitchDeg + dy * 0.35f).coerceIn(10f, 72f)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val p = plan ?: return
        renderPlanToCanvas(
            canvas = canvas,
            bounds = RectF(0f, 0f, width.toFloat(), height.toFloat()),
            plan = p,
            is3D = is3DMode,
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            lengthUnit = lengthUnit,
            areaUnit = areaUnit,
            pyeongLabel = pyeongLabel,
            tatamiLabel = tatamiLabel,
            lightBlueprintTheme = false
        )
    }

    companion object {
        /**
         * Shared high-precision renderer used by both the live interactive View and
         * offline PNG / PDF architectural blueprint exporter!
         */
        fun renderPlanToCanvas(
            canvas: Canvas,
            bounds: RectF,
            plan: SavedPlan,
            is3D: Boolean,
            yawDeg: Float,
            pitchDeg: Float,
            lengthUnit: LengthUnit,
            areaUnit: AreaUnit,
            pyeongLabel: String,
            tatamiLabel: String,
            lightBlueprintTheme: Boolean
        ) {
            val w = bounds.width()
            val h = bounds.height()
            if (w <= 10f || h <= 10f) return
            val scaleUnit = min(w, h) / 400f
            val locale = Locale.getDefault()

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (lightBlueprintTheme) Color.parseColor("#F8FAFC") else Color.parseColor("#0B1324")
            }
            canvas.drawRect(bounds, bgPaint)

            // Blueprint grid lines
            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (lightBlueprintTheme) Color.parseColor("#E2E8F0") else Color.argb(38, 56, 189, 248)
                strokeWidth = max(1f, 0.8f * scaleUnit)
            }
            val gridStep = max(24f, min(w, h) / 14f)
            var gx = bounds.left + gridStep
            while (gx < bounds.right) {
                canvas.drawLine(gx, bounds.top, gx, bounds.bottom, gridPaint)
                gx += gridStep
            }
            var gy = bounds.top + gridStep
            while (gy < bounds.bottom) {
                canvas.drawLine(bounds.left, gy, bounds.right, gy, gridPaint)
                gy += gridStep
            }

            val projectedFloor = MeasurementMath.projectToFloorPlane(plan.points)
            val centered = MeasurementMath.toCentered2D(projectedFloor)
            if (centered.size < 2) return

            val metrics = MeasurementMath.computeRoomMetrics(
                floorPoints = projectedFloor,
                closed = plan.closed,
                ceilingHeightMeters = plan.ceilingHeightM,
                scaleFactor = plan.scaleFactor
            )

            if (is3D) {
                draw3DIsometric(
                    canvas, bounds, centered, plan.closed,
                    metrics.ceilingHeightM.coerceAtLeast(0.5f),
                    metrics.wallLengthsM,
                    yawDeg, pitchDeg, lengthUnit, scaleUnit, lightBlueprintTheme, locale
                )
            } else {
                draw2DBlueprint(
                    canvas, bounds, centered, plan.closed,
                    metrics.floorAreaSqM, metrics.wallLengthsM,
                    lengthUnit, areaUnit, pyeongLabel, tatamiLabel,
                    scaleUnit, lightBlueprintTheme, locale
                )
            }
        }

        private fun draw2DBlueprint(
            canvas: Canvas,
            bounds: RectF,
            pts: List<Vec2>,
            closed: Boolean,
            floorAreaSqM: Float,
            wallLengthsM: List<Float>,
            lengthUnit: LengthUnit,
            areaUnit: AreaUnit,
            pyeongLabel: String,
            tatamiLabel: String,
            scaleUnit: Float,
            lightTheme: Boolean,
            locale: Locale
        ) {
            var maxAbsX = 0.05f
            var maxAbsY = 0.05f
            for (p in pts) {
                maxAbsX = max(maxAbsX, kotlin.math.abs(p.x))
                maxAbsY = max(maxAbsY, kotlin.math.abs(p.y))
            }
            val pad = min(bounds.width(), bounds.height()) * 0.19f
            val availW = (bounds.width() - pad * 2f).coerceAtLeast(40f)
            val availH = (bounds.height() - pad * 2f).coerceAtLeast(40f)
            val pxPerMeter = min(availW / (maxAbsX * 2f), availH / (maxAbsY * 2f))
            val cx = bounds.centerX()
            val cy = bounds.centerY()

            fun toScreen(v: Vec2): Pair<Float, Float> = (cx + v.x * pxPerMeter) to (cy + v.y * pxPerMeter)
            val screenPts = pts.map { toScreen(it) }

            // Floor polygon fill
            if (pts.size >= 3) {
                val path = Path()
                path.moveTo(screenPts[0].first, screenPts[0].second)
                for (i in 1 until screenPts.size) {
                    path.lineTo(screenPts[i].first, screenPts[i].second)
                }
                path.close()
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = if (lightTheme) Color.argb(38, 2, 132, 199) else Color.argb(48, 56, 189, 248)
                }
                canvas.drawPath(path, fillPaint)
            }

            val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(3f, 4.2f * scaleUnit)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = if (lightTheme) Color.parseColor("#0F172A") else Color.parseColor("#38BDF8")
            }

            val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = if (lightTheme) Color.WHITE else Color.parseColor("#0F172A")
            }
            val labelStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, 1.2f * scaleUnit)
                color = if (lightTheme) Color.parseColor("#0284C7") else Color.parseColor("#38BDF8")
            }
            val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (lightTheme) Color.parseColor("#0F172A") else Color.WHITE
                textSize = max(11f, 12.5f * scaleUnit)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }

            val segCount = if (closed && pts.size >= 3) pts.size else pts.size - 1
            for (i in 0 until segCount) {
                val a = screenPts[i]
                val b = screenPts[(i + 1) % screenPts.size]
                canvas.drawLine(a.first, a.second, b.first, b.second, wallPaint)

                val lenM = wallLengthsM.getOrNull(i) ?: 0f
                val text = MeasurementMath.formatLength(lenM, lengthUnit, locale)
                val mx = (a.first + b.first) * 0.5f
                val my = (a.second + b.second) * 0.5f

                // Push dimension label slightly outward from room center
                val vx = mx - cx
                val vy = my - cy
                val vLen = hypot(vx.toDouble(), vy.toDouble()).toFloat().coerceAtLeast(1f)
                val offset = 16f * scaleUnit
                val lx = (mx + (vx / vLen) * offset).coerceIn(bounds.left + 44f * scaleUnit, bounds.right - 44f * scaleUnit)
                val ly = (my + (vy / vLen) * offset).coerceIn(bounds.top + 20f * scaleUnit, bounds.bottom - 20f * scaleUnit)

                val tw = labelTextPaint.measureText(text)
                val fm = labelTextPaint.fontMetrics
                val th = fm.descent - fm.ascent
                val rect = RectF(
                    lx - tw * 0.5f - 8f * scaleUnit,
                    ly - th * 0.5f - 4f * scaleUnit,
                    lx + tw * 0.5f + 8f * scaleUnit,
                    ly + th * 0.5f + 4f * scaleUnit
                )
                canvas.drawRoundRect(rect, rect.height() * 0.5f, rect.height() * 0.5f, labelBgPaint)
                canvas.drawRoundRect(rect, rect.height() * 0.5f, rect.height() * 0.5f, labelStrokePaint)
                canvas.drawText(text, lx, ly - (fm.ascent + fm.descent) * 0.5f, labelTextPaint)
            }

            // Corner markers
            val dotOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (lightTheme) Color.parseColor("#0284C7") else Color.WHITE
            }
            val dotInner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (lightTheme) Color.WHITE else Color.parseColor("#0284C7")
            }
            for (pt in screenPts) {
                canvas.drawCircle(pt.first, pt.second, 5.5f * scaleUnit, dotOuter)
                canvas.drawCircle(pt.first, pt.second, 3f * scaleUnit, dotInner)
            }

            // Center floor area callout
            if (floorAreaSqM > 0.01f) {
                val primaryArea = MeasurementMath.formatArea(floorAreaSqM, AreaUnit.SQ_M, pyeongLabel, tatamiLabel, locale)
                val secondaryArea = if (areaUnit != AreaUnit.SQ_M) {
                    MeasurementMath.formatArea(floorAreaSqM, areaUnit, pyeongLabel, tatamiLabel, locale)
                } else {
                    MeasurementMath.formatArea(floorAreaSqM, AreaUnit.PYEONG, pyeongLabel, tatamiLabel, locale)
                }
                val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (lightTheme) Color.parseColor("#0F172A") else Color.WHITE
                    textSize = max(15f, 18f * scaleUnit)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (lightTheme) Color.parseColor("#0284C7") else Color.parseColor("#34D399")
                    textSize = max(12f, 13.5f * scaleUnit)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(primaryArea, cx, cy - 2f * scaleUnit, bigPaint)
                canvas.drawText(secondaryArea, cx, cy + 16f * scaleUnit, subPaint)
            }
        }

        private fun draw3DIsometric(
            canvas: Canvas,
            bounds: RectF,
            pts: List<Vec2>,
            closed: Boolean,
            ceilingHeightM: Float,
            wallLengthsM: List<Float>,
            yawDeg: Float,
            pitchDeg: Float,
            lengthUnit: LengthUnit,
            scaleUnit: Float,
            lightTheme: Boolean,
            locale: Locale
        ) {
            val yawRad = Math.toRadians(yawDeg.toDouble())
            val pitchRad = Math.toRadians(pitchDeg.toDouble())
            val cosY = cos(yawRad).toFloat()
            val sinY = sin(yawRad).toFloat()
            val cosP = cos(pitchRad).toFloat()
            val sinP = sin(pitchRad).toFloat()

            // Project 3D (x, y-up, z) -> rotated camera space (rx, ry, depth)
            fun rot(x: Float, y: Float, z: Float): Triple<Float, Float, Float> {
                val x1 = x * cosY - z * sinY
                val z1 = x * sinY + z * cosY
                val y2 = y * cosP - z1 * sinP
                val z2 = y * sinP + z1 * cosP
                return Triple(x1, y2, z2)
            }

            val halfH = ceilingHeightM * 0.5f
            val floorRot = pts.map { rot(it.x, -halfH, it.y) }
            val ceilRot = pts.map { rot(it.x, +halfH, it.y) }
            val allRot = floorRot + ceilRot

            var minX = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (r in allRot) {
                if (r.first < minX) minX = r.first
                if (r.first > maxX) maxX = r.first
                if (r.second < minY) minY = r.second
                if (r.second > maxY) maxY = r.second
            }
            val spanX = (maxX - minX).coerceAtLeast(0.5f)
            val spanY = (maxY - minY).coerceAtLeast(0.5f)
            val pad = min(bounds.width(), bounds.height()) * 0.16f
            val pxPerMeter = min((bounds.width() - pad * 2f) / spanX, (bounds.height() - pad * 2f) / spanY)
            val midX = (minX + maxX) * 0.5f
            val midY = (minY + maxY) * 0.5f
            val cx = bounds.centerX()
            val cy = bounds.centerY()

            fun toScreen(r: Triple<Float, Float, Float>): Pair<Float, Float> {
                return (cx + (r.first - midX) * pxPerMeter) to (cy - (r.second - midY) * pxPerMeter)
            }

            val floor2D = floorRot.map { toScreen(it) }
            val ceil2D = ceilRot.map { toScreen(it) }

            // Floor fill
            if (pts.size >= 3) {
                val floorPath = Path()
                floorPath.moveTo(floor2D[0].first, floor2D[0].second)
                for (i in 1 until floor2D.size) floorPath.lineTo(floor2D[i].first, floor2D[i].second)
                floorPath.close()
                val floorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = if (lightTheme) Color.argb(72, 16, 185, 129) else Color.argb(66, 16, 185, 129)
                }
                canvas.drawPath(floorPath, floorPaint)
            }

            // Sort walls back-to-front by average depth (painter's algorithm)
            val segCount = if (closed && pts.size >= 3) pts.size else pts.size - 1
            data class WallQuad(val idx: Int, val depth: Float)
            val walls = (0 until segCount).map { i ->
                val j = (i + 1) % pts.size
                val avgZ = (floorRot[i].third + floorRot[j].third + ceilRot[i].third + ceilRot[j].third) * 0.25f
                WallQuad(i, avgZ)
            }.sortedBy { it.depth }

            val wallStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(2f, 2.2f * scaleUnit)
                color = if (lightTheme) Color.parseColor("#0284C7") else Color.parseColor("#38BDF8")
            }

            for ((orderIdx, wq) in walls.withIndex()) {
                val i = wq.idx
                val j = (i + 1) % pts.size
                val quad = Path().apply {
                    moveTo(floor2D[i].first, floor2D[i].second)
                    lineTo(floor2D[j].first, floor2D[j].second)
                    lineTo(ceil2D[j].first, ceil2D[j].second)
                    lineTo(ceil2D[i].first, ceil2D[i].second)
                    close()
                }
                val alpha = if (orderIdx >= walls.size / 2) 55 else 92
                val wallFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = if (lightTheme) {
                        Color.argb(alpha, 56, 189, 248)
                    } else {
                        Color.argb(alpha, 14, 165, 233)
                    }
                }
                canvas.drawPath(quad, wallFill)
                canvas.drawPath(quad, wallStroke)
            }

            // Highlight height pillar on vertex 0
            val heightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(2.5f, 3.2f * scaleUnit)
                color = Color.parseColor("#A78BFA")
            }
            canvas.drawLine(floor2D[0].first, floor2D[0].second, ceil2D[0].first, ceil2D[0].second, heightPaint)

            val hText = "H: " + MeasurementMath.formatLength(ceilingHeightM, lengthUnit, locale)
            val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (lightTheme) Color.parseColor("#6D28D9") else Color.parseColor("#DDD6FE")
                textSize = max(11f, 12.5f * scaleUnit)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(
                hText,
                (floor2D[0].first + ceil2D[0].first) * 0.5f,
                (floor2D[0].second + ceil2D[0].second) * 0.5f - 6f * scaleUnit,
                txtPaint
            )

            // Draw key bottom edge labels
            val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (lightTheme) Color.parseColor("#0F172A") else Color.parseColor("#E2E8F0")
                textSize = max(10f, 11f * scaleUnit)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            for (i in 0 until segCount) {
                val j = (i + 1) % pts.size
                val lenM = wallLengthsM.getOrNull(i) ?: continue
                val mx = (floor2D[i].first + floor2D[j].first) * 0.5f
                val my = (floor2D[i].second + floor2D[j].second) * 0.5f + 13f * scaleUnit
                canvas.drawText(MeasurementMath.formatLength(lenM, lengthUnit, locale), mx, my, edgePaint)
            }
        }
    }
}
