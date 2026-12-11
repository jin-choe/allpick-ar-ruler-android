package org.allpick.arruler.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import org.allpick.arruler.R
import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasurementMath
import org.allpick.arruler.engine.SavedPlan
import org.allpick.arruler.ui.FloorPlanPreviewView
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExportResult(
    val shareUri: Uri,
    val displayPath: String,
    val mimeType: String
)

/**
 * 100% on-device offline PNG & A4 PDF Architectural Blueprint Exporter.
 * Renders localized 2D Blueprint + 3D Isometric Preview + full metrics table.
 */
object PlanExporter {

    fun exportPng(
        context: Context,
        plan: SavedPlan,
        lengthUnit: LengthUnit,
        areaUnit: AreaUnit
    ): ExportResult {
        val width = 1800
        val height = 1320
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBlueprintSheet(context, canvas, width.toFloat(), height.toFloat(), plan, lengthUnit, areaUnit)

        val safeName = buildFileName(plan.title, "png")
        val cacheFile = File(context.cacheDir, safeName)
        FileOutputStream(cacheFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)
        }
        bitmap.recycle()

        val savedPath = saveToGalleryOrDownloads(
            context = context,
            sourceFile = cacheFile,
            fileName = safeName,
            mimeType = "image/png",
            isImage = true
        )
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            cacheFile
        )
        return ExportResult(shareUri, savedPath, "image/png")
    }

    fun exportPdf(
        context: Context,
        plan: SavedPlan,
        lengthUnit: LengthUnit,
        areaUnit: AreaUnit
    ): ExportResult {
        val pageW = 1240
        val pageH = 1754
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
        val page = doc.startPage(pageInfo)
        drawPdfBlueprintPage(context, page.canvas, pageW.toFloat(), pageH.toFloat(), plan, lengthUnit, areaUnit)
        doc.finishPage(page)

        val safeName = buildFileName(plan.title, "pdf")
        val cacheFile = File(context.cacheDir, safeName)
        FileOutputStream(cacheFile).use { out ->
            doc.writeTo(out)
        }
        doc.close()

        val savedPath = saveToGalleryOrDownloads(
            context = context,
            sourceFile = cacheFile,
            fileName = safeName,
            mimeType = "application/pdf",
            isImage = false
        )
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            cacheFile
        )
        return ExportResult(shareUri, savedPath, "application/pdf")
    }

    internal fun drawBlueprintSheet(
        context: Context,
        canvas: Canvas,
        w: Float,
        h: Float,
        plan: SavedPlan,
        lengthUnit: LengthUnit,
        areaUnit: AreaUnit
    ) {
        canvas.drawColor(Color.WHITE)
        val locale = Locale.getDefault()
        val pyeongLabel = context.getString(R.string.unit_pyeong)
        val tatamiLabel = context.getString(R.string.unit_tatami)

        // Header bar
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
        canvas.drawRect(0f, 0f, w, 132f, headerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 42f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 24f
        }
        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm", locale).format(Date(plan.createdAtMs))
        canvas.drawText(plan.title, 48f, 64f, titlePaint)
        canvas.drawText(
            "${context.getString(R.string.app_name)}  •  $dateText  •  Scale ${String.format(locale, "%.3fx", plan.scaleFactor)}",
            48f,
            104f,
            subPaint
        )

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.parseColor("#CBD5E1")
        }
        val has3D = plan.ceilingHeightM > 0.05f
        if (has3D) {
            // Left: 2D Blueprint, Right: 3D Isometric
            val leftRect = RectF(48f, 168f, w * 0.54f, h - 250f)
            val rightRect = RectF(w * 0.56f, 168f, w - 48f, h - 250f)
            FloorPlanPreviewView.renderPlanToCanvas(
                canvas, leftRect, plan, false, 38f, 28f,
                lengthUnit, areaUnit, pyeongLabel, tatamiLabel, lightBlueprintTheme = true
            )
            FloorPlanPreviewView.renderPlanToCanvas(
                canvas, rightRect, plan, true, 38f, 28f,
                lengthUnit, areaUnit, pyeongLabel, tatamiLabel, lightBlueprintTheme = true
            )
            canvas.drawRect(leftRect, borderPaint)
            canvas.drawRect(rightRect, borderPaint)
        } else {
            val fullRect = RectF(48f, 168f, w - 48f, h - 250f)
            FloorPlanPreviewView.renderPlanToCanvas(
                canvas, fullRect, plan, false, 38f, 28f,
                lengthUnit, areaUnit, pyeongLabel, tatamiLabel, lightBlueprintTheme = true
            )
            canvas.drawRect(fullRect, borderPaint)
        }

        drawSummaryFooter(context, canvas, RectF(48f, h - 224f, w - 48f, h - 36f), plan, lengthUnit, areaUnit)
    }

    internal fun drawPdfBlueprintPage(
        context: Context,
        canvas: Canvas,
        w: Float,
        h: Float,
        plan: SavedPlan,
        lengthUnit: LengthUnit,
        areaUnit: AreaUnit
    ) {
        canvas.drawColor(Color.WHITE)
        val locale = Locale.getDefault()
        val pyeongLabel = context.getString(R.string.unit_pyeong)
        val tatamiLabel = context.getString(R.string.unit_tatami)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
        canvas.drawRect(0f, 0f, w, 136f, headerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 22f
        }
        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm", locale).format(Date(plan.createdAtMs))
        canvas.drawText(plan.title, 48f, 64f, titlePaint)
        canvas.drawText(
            "${context.getString(R.string.app_name)}  •  $dateText  •  Scale ${String.format(locale, "%.3fx", plan.scaleFactor)}",
            48f,
            106f,
            subPaint
        )

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.parseColor("#CBD5E1")
        }
        val has3D = plan.ceilingHeightM > 0.05f
        if (has3D) {
            val rect2d = RectF(48f, 170f, w - 48f, 820f)
            val rect3d = RectF(48f, 850f, w - 48f, 1380f)
            FloorPlanPreviewView.renderPlanToCanvas(
                canvas, rect2d, plan, false, 38f, 28f,
                lengthUnit, areaUnit, pyeongLabel, tatamiLabel, lightBlueprintTheme = true
            )
            FloorPlanPreviewView.renderPlanToCanvas(
                canvas, rect3d, plan, true, 38f, 28f,
                lengthUnit, areaUnit, pyeongLabel, tatamiLabel, lightBlueprintTheme = true
            )
            canvas.drawRect(rect2d, borderPaint)
            canvas.drawRect(rect3d, borderPaint)
        } else {
            val fullRect = RectF(48f, 170f, w - 48f, 1380f)
            FloorPlanPreviewView.renderPlanToCanvas(
                canvas, fullRect, plan, false, 38f, 28f,
                lengthUnit, areaUnit, pyeongLabel, tatamiLabel, lightBlueprintTheme = true
            )
            canvas.drawRect(fullRect, borderPaint)
        }

        drawSummaryFooter(context, canvas, RectF(48f, 1410f, w - 48f, h - 42f), plan, lengthUnit, areaUnit)
    }

    private fun drawSummaryFooter(
        context: Context,
        canvas: Canvas,
        box: RectF,
        plan: SavedPlan,
        lengthUnit: LengthUnit,
        areaUnit: AreaUnit
    ) {
        val locale = Locale.getDefault()
        val pyeongLabel = context.getString(R.string.unit_pyeong)
        val tatamiLabel = context.getString(R.string.unit_tatami)
        val metrics = MeasurementMath.computePlanMetrics(plan)

        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1F5F9") }
        canvas.drawRoundRect(box, 16f, 16f, bg)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 21f
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val cols = ArrayList<Pair<String, String>>()
        if (metrics.floorAreaSqM > 0.0001f) {
            cols.add(
                context.getString(R.string.metric_floor_area) to
                    "${MeasurementMath.formatArea(metrics.floorAreaSqM, AreaUnit.SQ_M, pyeongLabel, tatamiLabel, locale)} (${MeasurementMath.formatArea(metrics.floorAreaSqM, AreaUnit.PYEONG, pyeongLabel, tatamiLabel, locale)})"
            )
        }
        cols.add(
            context.getString(R.string.metric_perimeter) to
                MeasurementMath.formatLength(metrics.perimeterM, lengthUnit, locale)
        )
        if (plan.ceilingHeightM > 0.05f) {
            cols.add(
                context.getString(R.string.metric_ceiling_height) to
                    MeasurementMath.formatLength(metrics.ceilingHeightM, lengthUnit, locale)
            )
            cols.add(
                context.getString(R.string.metric_wall_area) to
                    MeasurementMath.formatArea(metrics.wallAreaSqM, areaUnit, pyeongLabel, tatamiLabel, locale)
            )
            cols.add(
                context.getString(R.string.metric_volume) to
                    MeasurementMath.formatVolume(metrics.volumeCubicM, locale)
            )
        }

        val colW = (box.width() - 48f) / cols.size
        cols.forEachIndexed { idx, (label, value) ->
            val x = box.left + 24f + idx * colW
            canvas.drawText(label, x, box.top + 48f, labelPaint)
            canvas.drawText(value, x, box.top + 92f, valPaint)
        }

        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 18f
        }
        canvas.drawText(
            context.getString(R.string.accuracy_disclaimer_short),
            box.left + 24f,
            box.bottom - 24f,
            notePaint
        )
    }

    private fun buildFileName(title: String, ext: String): String {
        val clean = title.replace(Regex("[^a-zA-Z0-9가-힣ぁ-んァ-ヶ一-龥_-]+"), "_").take(28).ifBlank { "AllpickPlan" }
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "${clean}_$ts.$ext"
    }

    private fun saveToGalleryOrDownloads(
        context: Context,
        sourceFile: File,
        fileName: String,
        mimeType: String,
        isImage: Boolean
    ): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val collection = if (isImage) {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                }
                val relDir = if (isImage) {
                    "${Environment.DIRECTORY_PICTURES}/AllpickARRuler"
                } else {
                    "${Environment.DIRECTORY_DOWNLOADS}/AllpickARRuler"
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                }
                val uri = resolver.insert(collection, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    }
                    return "$relDir/$fileName"
                }
            }
            val dir = context.getExternalFilesDir(
                if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOCUMENTS
            ) ?: context.filesDir
            val outFile = File(dir, fileName)
            sourceFile.copyTo(outFile, overwrite = true)
            outFile.absolutePath
        } catch (_: Throwable) {
            sourceFile.absolutePath
        }
    }
}
