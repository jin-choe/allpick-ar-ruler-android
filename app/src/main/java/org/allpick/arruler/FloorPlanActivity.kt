package org.allpick.arruler

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.allpick.arruler.data.RulerPrefs
import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasurementMath
import org.allpick.arruler.engine.SavedPlan
import org.allpick.arruler.export.PlanExporter
import org.allpick.arruler.ui.FloorPlanPreviewView
import org.allpick.arruler.ui.SystemBarsHelper
import org.json.JSONObject
import java.util.Locale

class FloorPlanActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PLAN_ID = "extra_plan_id"
        const val EXTRA_PLAN_JSON = "extra_plan_json"
        const val EXTRA_START_3D = "extra_start_3d"
    }

    private lateinit var plan: SavedPlan
    private var isPersistedPlan = false

    private lateinit var tvPlanTitle: TextView
    private lateinit var btnPlanUnit: TextView
    private lateinit var btnTab2D: Button
    private lateinit var btnTab3D: Button
    private lateinit var floorPlanView: FloorPlanPreviewView
    private lateinit var metricsContainer: LinearLayout
    private lateinit var wallsListContainer: LinearLayout

    private var lengthUnit = LengthUnit.M
    private var areaUnit = AreaUnit.PYEONG

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemBarsHelper.configureDarkSystemBars(this)
        setContentView(R.layout.activity_floor_plan)
        SystemBarsHelper.applySystemBarPadding(
            findViewById(R.id.floorPlanRoot),
            applyLeft = true,
            applyTop = true,
            applyRight = true,
            applyBottom = false
        )
        SystemBarsHelper.applySystemBarPadding(
            findViewById(R.id.planExportBar),
            applyLeft = false,
            applyTop = false,
            applyRight = false,
            applyBottom = true
        )

        val planId = intent.getStringExtra(EXTRA_PLAN_ID)
        val planJson = intent.getStringExtra(EXTRA_PLAN_JSON)
        val loaded = when {
            !planId.isNullOrBlank() -> {
                isPersistedPlan = true
                RulerPrefs.getPlanById(this, planId)
            }
            !planJson.isNullOrBlank() -> {
                try {
                    SavedPlan.fromJson(JSONObject(planJson))
                } catch (_: Throwable) {
                    null
                }
            }
            else -> null
        }

        if (loaded == null) {
            finish()
            return
        }
        plan = loaded

        lengthUnit = RulerPrefs.getLengthUnit(this)
        areaUnit = RulerPrefs.getAreaUnit(this)

        tvPlanTitle = findViewById(R.id.tvPlanTitle)
        btnPlanUnit = findViewById(R.id.btnPlanUnit)
        btnTab2D = findViewById(R.id.btnTab2D)
        btnTab3D = findViewById(R.id.btnTab3D)
        floorPlanView = findViewById(R.id.floorPlanView)
        metricsContainer = findViewById(R.id.metricsContainer)
        wallsListContainer = findViewById(R.id.wallsListContainer)

        floorPlanView.pyeongLabel = getString(R.string.unit_pyeong)
        floorPlanView.tatamiLabel = getString(R.string.unit_tatami)

        findViewById<View>(R.id.btnPlanBack).setOnClickListener { finish() }

        btnPlanUnit.setOnClickListener {
            lengthUnit = lengthUnit.next()
            areaUnit = areaUnit.next()
            RulerPrefs.setLengthUnit(this, lengthUnit)
            RulerPrefs.setAreaUnit(this, areaUnit)
            renderPlanDetails()
        }

        findViewById<View>(R.id.btnPlanRename).setOnClickListener {
            showRenameDialog()
        }

        btnTab2D.setOnClickListener { setPreviewMode(is3D = false) }
        btnTab3D.setOnClickListener { setPreviewMode(is3D = true) }

        findViewById<Button>(R.id.btnExportPng).setOnClickListener { exportFile(asPdf = false, share = false) }
        findViewById<Button>(R.id.btnExportPdf).setOnClickListener { exportFile(asPdf = true, share = false) }
        findViewById<Button>(R.id.btnSharePlan).setOnClickListener { exportFile(asPdf = true, share = true) }

        val has3DHeight = plan.ceilingHeightM > 0.05f
        btnTab3D.visibility = if (has3DHeight) View.VISIBLE else View.GONE

        val start3D = intent.getBooleanExtra(EXTRA_START_3D, false) && has3DHeight
        setPreviewMode(start3D)
        renderPlanDetails()
    }

    private fun setPreviewMode(is3D: Boolean) {
        val effective3D = is3D && plan.ceilingHeightM > 0.05f
        floorPlanView.is3DMode = effective3D
        if (effective3D) {
            btnTab3D.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#0EA5E9"))
            btnTab3D.setTextColor(Color.WHITE)
            btnTab2D.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1E293B"))
            btnTab2D.setTextColor(Color.parseColor("#CBD5E1"))
        } else {
            btnTab2D.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#0EA5E9"))
            btnTab2D.setTextColor(Color.WHITE)
            btnTab3D.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1E293B"))
            btnTab3D.setTextColor(Color.parseColor("#CBD5E1"))
        }
    }

    private fun renderPlanDetails() {
        tvPlanTitle.text = plan.title
        val pyeongLabel = getString(R.string.unit_pyeong)
        val tatamiLabel = getString(R.string.unit_tatami)
        val areaShort = when (areaUnit) {
            AreaUnit.SQ_M -> "m²"
            AreaUnit.PYEONG -> pyeongLabel
            AreaUnit.SQ_FT -> "ft²"
            AreaUnit.TATAMI -> tatamiLabel
        }
        btnPlanUnit.text = "${lengthUnit.code} / $areaShort"

        floorPlanView.lengthUnit = lengthUnit
        floorPlanView.areaUnit = areaUnit
        floorPlanView.setPlan(plan)

        val locale = Locale.getDefault()
        val metrics = MeasurementMath.computePlanMetrics(plan)

        metricsContainer.removeAllViews()
        val secondaryAreaUnit = if (areaUnit == AreaUnit.SQ_M) AreaUnit.PYEONG else areaUnit
        val rows = ArrayList<Pair<String, String>>()
        if (metrics.floorAreaSqM > 0.0001f) {
            rows.add(
                getString(R.string.metric_floor_area) to
                    "${MeasurementMath.formatArea(metrics.floorAreaSqM, AreaUnit.SQ_M, pyeongLabel, tatamiLabel, locale)}  (${MeasurementMath.formatArea(metrics.floorAreaSqM, secondaryAreaUnit, pyeongLabel, tatamiLabel, locale)})"
            )
        }
        rows.add(
            getString(R.string.metric_perimeter) to
                MeasurementMath.formatLength(metrics.perimeterM, lengthUnit, locale)
        )
        if (plan.ceilingHeightM > 0.05f) {
            rows.add(
                getString(R.string.metric_ceiling_height) to
                    MeasurementMath.formatLength(metrics.ceilingHeightM, lengthUnit, locale)
            )
            rows.add(
                getString(R.string.metric_wall_area) to
                    MeasurementMath.formatArea(metrics.wallAreaSqM, AreaUnit.SQ_M, pyeongLabel, tatamiLabel, locale)
            )
            rows.add(
                getString(R.string.metric_volume) to
                    MeasurementMath.formatVolume(metrics.volumeCubicM, locale)
            )
        }
        rows.forEachIndexed { idx, (label, value) ->
            metricsContainer.addView(buildKeyValueRow(label, value, idx > 0))
        }

        wallsListContainer.removeAllViews()
        metrics.wallLengthsM.forEachIndexed { idx, wallLen ->
            val wallLabel = getString(R.string.wall_item_label, idx + 1)
            val wallText = MeasurementMath.formatLength(wallLen, lengthUnit, locale)
            wallsListContainer.addView(buildKeyValueRow(wallLabel, wallText, idx > 0))
        }
    }

    private fun buildKeyValueRow(label: String, value: String, withTopMargin: Boolean): View {
        val d = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                if (withTopMargin) topMargin = (8 * d).toInt()
            }
        }
        val lTv = TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val vTv = TextView(this).apply {
            text = value
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
        }
        row.addView(lTv)
        row.addView(vTv)
        return row
    }

    private fun showRenameDialog() {
        val edit = EditText(this).apply {
            setText(plan.title)
            setPadding(48, 28, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.rename_dialog_title)
            .setView(edit)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val updated = edit.text.toString().trim()
                if (updated.isNotEmpty()) {
                    plan = plan.copy(title = updated)
                    if (isPersistedPlan) {
                        RulerPrefs.savePlan(this, plan)
                    }
                    renderPlanDetails()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun exportFile(asPdf: Boolean, share: Boolean) {
        try {
            val result = if (asPdf) {
                PlanExporter.exportPdf(this, plan, lengthUnit, areaUnit)
            } else {
                PlanExporter.exportPng(this, plan, lengthUnit, areaUnit)
            }
            Toast.makeText(
                this,
                getString(R.string.export_saved_toast, result.displayPath),
                Toast.LENGTH_LONG
            ).show()

            val afterAd: () -> Unit = {
                if (share) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = result.mimeType
                        putExtra(Intent.EXTRA_STREAM, result.shareUri)
                        putExtra(Intent.EXTRA_SUBJECT, plan.title)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, getString(R.string.btn_share_plan)))
                } else {
                    AppFeedbackHelper.recordSuccessAndMaybePrompt(this)
                }
            }
            AdManager.maybeShowInterstitial(this, afterAd)
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.export_failed_toast, Toast.LENGTH_SHORT).show()
        }
    }
}
