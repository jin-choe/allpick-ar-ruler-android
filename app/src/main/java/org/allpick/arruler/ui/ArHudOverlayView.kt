package org.allpick.arruler.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import org.allpick.arruler.engine.ConfidenceLevel
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasureMode
import org.allpick.arruler.engine.MeasurementMath
import org.allpick.arruler.engine.Vec3
import java.util.Locale

data class HudFrameState(
    val vpMatrix: FloatArray,
    val mode: MeasureMode,
    val points: List<Vec3>,
    val closed: Boolean,
    val liveAimPoint: Vec3?,
    val confidence: ConfidenceLevel,
    val stabilityScore: Float,
    val canMagneticClose: Boolean,
    val measuringCeiling: Boolean,
    val ceilingAnchorBase: Vec3?,
    val ceilingHeightMeters: Float,
    val lengthUnit: LengthUnit,
    val scaleFactor: Float
)

/**
 * Synchronized 60fps HUD overlay projecting ARCore 3D world points into screen space.
 * Draws razor-sharp antialiased lines, polygon fills, magnetic close ring, confidence reticle,
 * and floating crisp multilingual measurement pills (KO / EN / ZH / JA).
 */
class ArHudOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    @Volatile
    private var state: HudFrameState? = null
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val glowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(8f)
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(72, 56, 189, 248)
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3.2f)
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#38BDF8")
    }

    private val previewLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.8f)
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#FACC15")
        pathEffect = DashPathEffect(floatArrayOf(dp(8f), dp(6f)), 0f)
    }

    private val ceilingLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3.6f)
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#A78BFA")
    }

    private val polyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(56, 16, 185, 129)
    }

    private val vertexOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val vertexInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#0284C7")
    }

    private val snapRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        color = Color.parseColor("#10B981")
    }

    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(220, 15, 23, 42)
    }

    private val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
        color = Color.parseColor("#38BDF8")
    }

    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(13f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val reticleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.4f)
    }

    private val reticleDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private data class ClipPoint(val x: Float, val y: Float, val z: Float, val w: Float)

    private val pillRect = RectF()

    fun updateFrameState(newState: HudFrameState) {
        state = newState
        postInvalidateOnAnimation()
    }

    private fun toClip(vpMatrix: FloatArray, pt: Vec3): ClipPoint {
        val x = pt.x
        val y = pt.y
        val z = pt.z
        return ClipPoint(
            x = vpMatrix[0] * x + vpMatrix[4] * y + vpMatrix[8] * z + vpMatrix[12],
            y = vpMatrix[1] * x + vpMatrix[5] * y + vpMatrix[9] * z + vpMatrix[13],
            z = vpMatrix[2] * x + vpMatrix[6] * y + vpMatrix[10] * z + vpMatrix[14],
            w = vpMatrix[3] * x + vpMatrix[7] * y + vpMatrix[11] * z + vpMatrix[15]
        )
    }

    private fun clipToScreen(c: ClipPoint): Pair<Float, Float> {
        val ndcX = c.x / c.w
        val ndcY = c.y / c.w
        val sx = (ndcX * 0.5f + 0.5f) * width
        val sy = (1f - (ndcY * 0.5f + 0.5f)) * height
        return sx to sy
    }

    private fun project(vpMatrix: FloatArray, pt: Vec3): Pair<Float, Float>? {
        val c = toClip(vpMatrix, pt)
        if (c.w <= NEAR_CLIP_W) return null
        return clipToScreen(c)
    }

    /**
     * Clips a 3D line segment against the camera near plane (w >= NEAR_CLIP_W) and then
     * against the 2D viewport via Liang-Barsky, so lines never vanish when one endpoint moves behind the camera.
     */
    private fun projectClippedSegment(
        vpMatrix: FloatArray,
        ptA: Vec3,
        ptB: Vec3,
        marginRatio: Float = 0.25f
    ): FloatArray? {
        var ca = toClip(vpMatrix, ptA)
        var cb = toClip(vpMatrix, ptB)
        val aIn = ca.w >= NEAR_CLIP_W
        val bIn = cb.w >= NEAR_CLIP_W
        if (!aIn && !bIn) return null
        if (!aIn) {
            val t = (NEAR_CLIP_W - ca.w) / (cb.w - ca.w)
            ca = ClipPoint(
                ca.x + (cb.x - ca.x) * t,
                ca.y + (cb.y - ca.y) * t,
                ca.z + (cb.z - ca.z) * t,
                NEAR_CLIP_W
            )
        } else if (!bIn) {
            val t = (NEAR_CLIP_W - cb.w) / (ca.w - cb.w)
            cb = ClipPoint(
                cb.x + (ca.x - cb.x) * t,
                cb.y + (ca.y - cb.y) * t,
                cb.z + (ca.z - cb.z) * t,
                NEAR_CLIP_W
            )
        }
        val (ax, ay) = clipToScreen(ca)
        val (bx, by) = clipToScreen(cb)
        val mx = width * marginRatio
        val my = height * marginRatio
        return clipSegment2D(ax, ay, bx, by, -mx, -my, width + mx, height + my)
    }

    private fun clipSegment2D(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float
    ): FloatArray? {
        val dx = x1 - x0
        val dy = y1 - y0
        var t0 = 0f
        var t1 = 1f
        val p = floatArrayOf(-dx, dx, -dy, dy)
        val q = floatArrayOf(x0 - minX, maxX - x0, y0 - minY, maxY - y0)
        for (i in 0 until 4) {
            if (kotlin.math.abs(p[i]) < 1e-6f) {
                if (q[i] < 0f) return null
            } else {
                val r = q[i] / p[i]
                if (p[i] < 0f) {
                    if (r > t1) return null
                    if (r > t0) t0 = r
                } else {
                    if (r < t0) return null
                    if (r < t1) t1 = r
                }
            }
        }
        return floatArrayOf(
            x0 + t0 * dx,
            y0 + t0 * dy,
            x0 + t1 * dx,
            y0 + t1 * dy
        )
    }

    /**
     * Clips a 3D polygon against the near plane (w >= NEAR_CLIP_W) using Sutherland-Hodgman
     * so large room floor fills stay intact even when corners are behind the user.
     */
    private fun projectClippedPolygon(vpMatrix: FloatArray, pts: List<Vec3>): List<Pair<Float, Float>> {
        if (pts.size < 3) return emptyList()
        val clipPts = pts.map { toClip(vpMatrix, it) }
        val output = ArrayList<ClipPoint>(clipPts.size + 2)
        val n = clipPts.size
        for (i in 0 until n) {
            val curr = clipPts[i]
            val next = clipPts[(i + 1) % n]
            val currIn = curr.w >= NEAR_CLIP_W
            val nextIn = next.w >= NEAR_CLIP_W
            if (currIn) output.add(curr)
            if (currIn != nextIn) {
                val t = (NEAR_CLIP_W - curr.w) / (next.w - curr.w)
                output.add(
                    ClipPoint(
                        curr.x + (next.x - curr.x) * t,
                        curr.y + (next.y - curr.y) * t,
                        curr.z + (next.z - curr.z) * t,
                        NEAR_CLIP_W
                    )
                )
            }
        }
        if (output.size < 3) return emptyList()
        val minBoundX = -width * 2f
        val maxBoundX = width * 3f
        val minBoundY = -height * 2f
        val maxBoundY = height * 3f
        return output.map { cp ->
            val (sx, sy) = clipToScreen(cp)
            sx.coerceIn(minBoundX, maxBoundX) to sy.coerceIn(minBoundY, maxBoundY)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = state
        if (width <= 0 || height <= 0) return

        val cx = width * 0.5f
        val cy = height * 0.5f

        if (s != null) {
            val projected = s.points.map { project(s.vpMatrix, it) }
            val locale = Locale.getDefault()

            // 1. Polygon translucent fill (Area & Floorplan modes, with near-plane clipping)
            if (s.mode != MeasureMode.STRAIGHT && s.points.size >= 3) {
                val polyPts = projectClippedPolygon(s.vpMatrix, s.points)
                if (polyPts.size >= 3) {
                    val path = Path()
                    path.moveTo(polyPts[0].first, polyPts[0].second)
                    for (i in 1 until polyPts.size) {
                        path.lineTo(polyPts[i].first, polyPts[i].second)
                    }
                    path.close()
                    canvas.drawPath(path, polyFillPaint)
                }
            }

            // 2. Confirmed segments + floating distance pills (near-plane clipped)
            val segCount = if (s.closed && s.points.size >= 3) s.points.size else (s.points.size - 1).coerceAtLeast(0)
            for (i in 0 until segCount) {
                // In Straight mode, pair points (0-1, 2-3, ...)
                if (s.mode == MeasureMode.STRAIGHT && i % 2 == 1) continue

                val idxA = i
                val idxB = (i + 1) % s.points.size
                val seg = projectClippedSegment(s.vpMatrix, s.points[idxA], s.points[idxB]) ?: continue

                canvas.drawLine(seg[0], seg[1], seg[2], seg[3], glowLinePaint)
                canvas.drawLine(seg[0], seg[1], seg[2], seg[3], linePaint)

                val visibleSeg = clipSegment2D(
                    seg[0], seg[1], seg[2], seg[3],
                    0f, 0f, width.toFloat(), height.toFloat()
                ) ?: continue

                val distM = if (s.mode == MeasureMode.FLOORPLAN) {
                    MeasurementMath.distanceXZ(s.points[idxA], s.points[idxB], s.scaleFactor)
                } else {
                    MeasurementMath.distance3D(s.points[idxA], s.points[idxB], s.scaleFactor)
                }
                val label = MeasurementMath.formatLength(distM, s.lengthUnit, locale)
                drawPill(
                    canvas,
                    (visibleSeg[0] + visibleSeg[2]) * 0.5f,
                    (visibleSeg[1] + visibleSeg[3]) * 0.5f,
                    label,
                    Color.parseColor("#38BDF8")
                )
            }

            // 3. Live rubber-band preview line (near-plane clipped so turning away never hides it)
            val aim = s.liveAimPoint
            if (aim != null && !s.closed && !s.measuringCeiling) {
                val needsPreview = when (s.mode) {
                    MeasureMode.STRAIGHT -> s.points.size % 2 == 1
                    else -> s.points.isNotEmpty()
                }
                if (needsPreview) {
                    val lastPt = s.points.last()
                    val seg = projectClippedSegment(s.vpMatrix, lastPt, aim)
                    if (seg != null) {
                        canvas.drawLine(seg[0], seg[1], seg[2], seg[3], previewLinePaint)
                        val visibleSeg = clipSegment2D(
                            seg[0], seg[1], seg[2], seg[3],
                            0f, 0f, width.toFloat(), height.toFloat()
                        )
                        if (visibleSeg != null) {
                            val liveDist = if (s.mode == MeasureMode.FLOORPLAN) {
                                MeasurementMath.distanceXZ(lastPt, aim, s.scaleFactor)
                            } else {
                                MeasurementMath.distance3D(lastPt, aim, s.scaleFactor)
                            }
                            val liveLabel = MeasurementMath.formatLength(liveDist, s.lengthUnit, locale)
                            drawPill(
                                canvas,
                                (visibleSeg[0] + visibleSeg[2]) * 0.5f,
                                (visibleSeg[1] + visibleSeg[3]) * 0.5f - dp(12f),
                                liveLabel,
                                Color.parseColor("#FACC15")
                            )
                        }
                    }
                }
            }

            // 4. Vertical ceiling height guide in Floorplan Step 2 (near-plane clipped so looking up stays visible)
            if (s.measuringCeiling && s.ceilingAnchorBase != null) {
                val basePt = s.ceilingAnchorBase
                val safeH = s.ceilingHeightMeters.coerceAtLeast(0.2f)
                val topPt = Vec3(basePt.x, basePt.y + safeH, basePt.z)
                val seg = projectClippedSegment(s.vpMatrix, basePt, topPt)
                if (seg != null) {
                    canvas.drawLine(seg[0], seg[1], seg[2], seg[3], ceilingLinePaint)
                    val visibleSeg = clipSegment2D(
                        seg[0], seg[1], seg[2], seg[3],
                        0f, 0f, width.toFloat(), height.toFloat()
                    )
                    if (visibleSeg != null) {
                        val hMeters = (safeH * s.scaleFactor).coerceAtLeast(0f)
                        val hLabel = "H " + MeasurementMath.formatLength(hMeters, s.lengthUnit, locale)
                        drawPill(
                            canvas,
                            (visibleSeg[0] + visibleSeg[2]) * 0.5f,
                            (visibleSeg[1] + visibleSeg[3]) * 0.5f,
                            hLabel,
                            Color.parseColor("#A78BFA")
                        )
                    }
                }
                val top2d = project(s.vpMatrix, topPt)
                if (top2d != null) {
                    canvas.drawCircle(top2d.first, top2d.second, dp(7f), vertexOuterPaint)
                    vertexInnerPaint.color = Color.parseColor("#A78BFA")
                    canvas.drawCircle(top2d.first, top2d.second, dp(4.5f), vertexInnerPaint)
                }
            }

            // 5. Vertex dots + Magnetic Close ring on point #0
            for (i in projected.indices) {
                val p2d = projected[i] ?: continue
                if (i == 0 && s.canMagneticClose) {
                    canvas.drawCircle(p2d.first, p2d.second, dp(16f), snapRingPaint)
                }
                canvas.drawCircle(p2d.first, p2d.second, dp(6.5f), vertexOuterPaint)
                vertexInnerPaint.color = if (i == 0 && s.mode != MeasureMode.STRAIGHT) {
                    Color.parseColor("#10B981")
                } else {
                    Color.parseColor("#0284C7")
                }
                canvas.drawCircle(p2d.first, p2d.second, dp(4f), vertexInnerPaint)
            }
        }

        // 6. Center precision reticle colored by tracking/depth confidence
        val conf = s?.confidence ?: ConfidenceLevel.LOW
        val reticleColor = when {
            s?.canMagneticClose == true -> Color.parseColor("#10B981")
            conf == ConfidenceLevel.HIGH -> Color.parseColor("#10B981")
            conf == ConfidenceLevel.MEDIUM -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#EF4444")
        }
        reticleRingPaint.color = reticleColor
        reticleDotPaint.color = reticleColor

        val stability = s?.stabilityScore ?: 0.3f
        val radius = dp(18f - stability * 4f)
        canvas.drawCircle(cx, cy, radius, reticleRingPaint)

        // Subtle crosshair ticks
        val tickInner = radius + dp(3f)
        val tickOuter = radius + dp(9f)
        canvas.drawLine(cx - tickOuter, cy, cx - tickInner, cy, reticleRingPaint)
        canvas.drawLine(cx + tickInner, cy, cx + tickOuter, cy, reticleRingPaint)
        canvas.drawLine(cx, cy - tickOuter, cx, cy - tickInner, reticleRingPaint)
        canvas.drawLine(cx, cy + tickInner, cx, cy + tickOuter, reticleRingPaint)

        // Center pinpoint dot
        canvas.drawCircle(cx, cy, dp(3.5f), vertexOuterPaint)
        canvas.drawCircle(cx, cy, dp(2.2f), reticleDotPaint)
    }

    private fun drawPill(canvas: Canvas, x: Float, y: Float, text: String, borderColor: Int) {
        val textW = pillTextPaint.measureText(text)
        val padH = dp(10f)
        val padV = dp(5f)
        val fm = pillTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val w = textW + padH * 2f
        val h = textH + padV * 2f

        val clampedX = x.coerceIn(w * 0.5f + dp(8f), width - w * 0.5f - dp(8f))
        val clampedY = y.coerceIn(h * 0.5f + dp(8f), height - h * 0.5f - dp(8f))

        pillRect.set(clampedX - w * 0.5f, clampedY - h * 0.5f, clampedX + w * 0.5f, clampedY + h * 0.5f)
        pillStrokePaint.color = borderColor
        canvas.drawRoundRect(pillRect, h * 0.5f, h * 0.5f, pillBgPaint)
        canvas.drawRoundRect(pillRect, h * 0.5f, h * 0.5f, pillStrokePaint)
        val baseline = clampedY - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(text, clampedX, baseline, pillTextPaint)
    }

    companion object {
        private const val NEAR_CLIP_W = 0.05f
    }
}
