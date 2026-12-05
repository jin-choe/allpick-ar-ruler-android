package org.allpick.arruler.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.Matrix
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

    private val tmpWorld = FloatArray(4)
    private val tmpClip = FloatArray(4)
    private val pillRect = RectF()

    fun updateFrameState(newState: HudFrameState) {
        state = newState
        postInvalidateOnAnimation()
    }

    private fun project(vpMatrix: FloatArray, pt: Vec3): Pair<Float, Float>? {
        tmpWorld[0] = pt.x
        tmpWorld[1] = pt.y
        tmpWorld[2] = pt.z
        tmpWorld[3] = 1f
        Matrix.multiplyMV(tmpClip, 0, vpMatrix, 0, tmpWorld, 0)
        val w = tmpClip[3]
        if (w <= 0.05f) return null
        val ndcX = tmpClip[0] / w
        val ndcY = tmpClip[1] / w
        val sx = (ndcX * 0.5f + 0.5f) * width
        val sy = (1f - (ndcY * 0.5f + 0.5f)) * height
        return sx to sy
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

            // 1. Polygon translucent fill (Area & Floorplan modes)
            if (s.mode != MeasureMode.STRAIGHT && s.points.size >= 3) {
                val path = Path()
                var started = false
                for (pt2d in projected) {
                    if (pt2d == null) continue
                    if (!started) {
                        path.moveTo(pt2d.first, pt2d.second)
                        started = true
                    } else {
                        path.lineTo(pt2d.first, pt2d.second)
                    }
                }
                if (started) {
                    path.close()
                    canvas.drawPath(path, polyFillPaint)
                }
            }

            // 2. Confirmed segments + floating distance pills
            val segCount = if (s.closed && s.points.size >= 3) s.points.size else (s.points.size - 1).coerceAtLeast(0)
            for (i in 0 until segCount) {
                val idxA = i
                val idxB = (i + 1) % s.points.size
                val a2d = projected[idxA] ?: continue
                val b2d = projected[idxB] ?: continue

                // In Straight mode, pair points (0-1, 2-3, ...)
                if (s.mode == MeasureMode.STRAIGHT && i % 2 == 1) continue

                canvas.drawLine(a2d.first, a2d.second, b2d.first, b2d.second, glowLinePaint)
                canvas.drawLine(a2d.first, a2d.second, b2d.first, b2d.second, linePaint)

                val distM = if (s.mode == MeasureMode.STRAIGHT) {
                    MeasurementMath.distance3D(s.points[idxA], s.points[idxB], s.scaleFactor)
                } else {
                    MeasurementMath.distanceXZ(s.points[idxA], s.points[idxB], s.scaleFactor)
                }
                val label = MeasurementMath.formatLength(distM, s.lengthUnit, locale)
                drawPill(
                    canvas,
                    (a2d.first + b2d.first) * 0.5f,
                    (a2d.second + b2d.second) * 0.5f,
                    label,
                    Color.parseColor("#38BDF8")
                )
            }

            // 3. Live rubber-band preview line
            val aim = s.liveAimPoint
            if (aim != null && !s.closed && !s.measuringCeiling) {
                val needsPreview = when (s.mode) {
                    MeasureMode.STRAIGHT -> s.points.size % 2 == 1
                    else -> s.points.isNotEmpty()
                }
                if (needsPreview) {
                    val lastPt = s.points.last()
                    val last2d = projected.lastOrNull()
                    val aim2d = project(s.vpMatrix, aim)
                    if (last2d != null && aim2d != null) {
                        canvas.drawLine(last2d.first, last2d.second, aim2d.first, aim2d.second, previewLinePaint)
                        val liveDist = if (s.mode == MeasureMode.STRAIGHT) {
                            MeasurementMath.distance3D(lastPt, aim, s.scaleFactor)
                        } else {
                            MeasurementMath.distanceXZ(lastPt, aim, s.scaleFactor)
                        }
                        val liveLabel = MeasurementMath.formatLength(liveDist, s.lengthUnit, locale)
                        drawPill(
                            canvas,
                            (last2d.first + aim2d.first) * 0.5f,
                            (last2d.second + aim2d.second) * 0.5f - dp(12f),
                            liveLabel,
                            Color.parseColor("#FACC15")
                        )
                    }
                }
            }

            // 4. Vertical ceiling height guide in Floorplan Step 2
            if (s.measuringCeiling && s.ceilingAnchorBase != null && aim != null) {
                val basePt = s.ceilingAnchorBase
                val topPt = Vec3(basePt.x, aim.y.coerceAtLeast(basePt.y + 0.2f), basePt.z)
                val b2d = project(s.vpMatrix, basePt)
                val t2d = project(s.vpMatrix, topPt)
                if (b2d != null && t2d != null) {
                    canvas.drawLine(b2d.first, b2d.second, t2d.first, t2d.second, ceilingLinePaint)
                    val hMeters = ((topPt.y - basePt.y) * s.scaleFactor).coerceAtLeast(0f)
                    val hLabel = "H " + MeasurementMath.formatLength(hMeters, s.lengthUnit, locale)
                    drawPill(
                        canvas,
                        (b2d.first + t2d.first) * 0.5f,
                        (b2d.second + t2d.second) * 0.5f,
                        hLabel,
                        Color.parseColor("#A78BFA")
                    )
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
}
