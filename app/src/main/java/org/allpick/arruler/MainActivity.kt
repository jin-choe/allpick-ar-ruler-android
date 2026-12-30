package org.allpick.arruler

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.ads.AdView
import org.allpick.arruler.data.RulerPrefs
import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.MeasureMode
import org.allpick.arruler.engine.MeasurementMath
import org.allpick.arruler.engine.SavedPlan
import org.allpick.arruler.engine.Vec3
import org.allpick.arruler.ui.SystemBarsHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private var bannerAdView: AdView? = null
    private var returnedFromAr: Boolean = false
    private var savedPlansCountBeforeAr: Int = 0
    private var launchingArMode: Boolean = false
    private lateinit var bannerAdContainer: FrameLayout
    private lateinit var crossPromoContainer: LinearLayout
    private lateinit var btnRemoveAds: TextView
    private lateinit var btnLanguage: TextView
    private lateinit var tvCalibrationStatus: TextView
    private lateinit var btnHomeUnit: TextView
    private lateinit var tvEmptyPlans: TextView
    private lateinit var savedPlansContainer: LinearLayout
    private val adFreeListener: (Boolean) -> Unit = {
        if (!isFinishing && !isDestroyed) {
            updateAdFreeUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemBarsHelper.configureDarkSystemBars(this)
        setContentView(R.layout.activity_main)
        SystemBarsHelper.applySystemBarPadding(
            findViewById(R.id.mainRoot),
            applyLeft = true,
            applyTop = true,
            applyRight = true,
            applyBottom = true
        )

        btnLanguage = findViewById(R.id.btnLanguage)
        btnRemoveAds = findViewById(R.id.btnRemoveAds)
        bannerAdContainer = findViewById(R.id.bannerAdContainer)
        crossPromoContainer = findViewById(R.id.crossPromoContainer)
        tvCalibrationStatus = findViewById(R.id.tvCalibrationStatus)
        btnHomeUnit = findViewById(R.id.btnHomeUnit)
        tvEmptyPlans = findViewById(R.id.tvEmptyPlans)
        savedPlansContainer = findViewById(R.id.savedPlansContainer)

        AdFreeBillingManager.init(this)
        AdFreeBillingManager.addListener(adFreeListener)

        btnRemoveAds.setOnClickListener {
            AdFreeDialog.show(this)
        }

        btnLanguage.setOnClickListener {
            LocaleHelper.showLanguagePickerDialog(this)
        }

        btnHomeUnit.setOnClickListener {
            val next = RulerPrefs.getLengthUnit(this).next()
            RulerPrefs.setLengthUnit(this, next)
            refreshHeaderState()
            renderSavedPlans()
        }

        findViewById<View>(R.id.btnHomeCalibrate).setOnClickListener {
            showQuickCalibrationInfoDialog()
        }

        findViewById<View>(R.id.cardModeStraight).setOnClickListener {
            launchArMode(MeasureMode.STRAIGHT)
        }
        findViewById<View>(R.id.cardModeArea).setOnClickListener {
            launchArMode(MeasureMode.AREA)
        }
        findViewById<View>(R.id.cardModeFloorplan).setOnClickListener {
            launchArMode(MeasureMode.FLOORPLAN)
        }

        findViewById<Button>(R.id.btnDemoSample).setOnClickListener {
            openDemoFloorPlan()
        }

        findViewById<TextView>(R.id.tvBugReportLink).setOnClickListener {
            AppFeedbackHelper.openBugReportEmail(this)
        }

        // Attach dynamic Allpick Cross-Promo & AdMob Banner (respecting Ad-Free status)
        updateAdFreeUi()
    }

    override fun onResume() {
        super.onResume()
        launchingArMode = false
        AdFreeBillingManager.refreshPurchases(this)
        updateAdFreeUi()
        bannerAdView?.resume()
        refreshHeaderState()
        renderSavedPlans()
        if (returnedFromAr) {
            returnedFromAr = false
            val createdNewPlan = RulerPrefs.getSavedPlans(this).size > savedPlansCountBeforeAr
            AdManager.maybeShowInterstitial(this) {
                if (createdNewPlan) {
                    AppFeedbackHelper.recordSuccessAndMaybePrompt(this)
                }
            }
        }
    }

    override fun onPause() {
        bannerAdView?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        launchingArMode = false
        AdFreeBillingManager.removeListener(adFreeListener)
        bannerAdView?.destroy()
        bannerAdView = null
        super.onDestroy()
    }

    private fun updateAdFreeUi() {
        val adFree = AdFreeBillingManager.isAdFree(this)
        if (adFree) {
            btnRemoveAds.text = getString(R.string.btn_remove_ads_active)
            btnRemoveAds.setTextColor(Color.parseColor("#34D399"))
            bannerAdView?.destroy()
            bannerAdView = null
            bannerAdContainer.removeAllViews()
            bannerAdContainer.visibility = View.GONE
            crossPromoContainer.removeAllViews()
            crossPromoContainer.visibility = View.GONE
        } else {
            btnRemoveAds.text = getString(R.string.btn_remove_ads)
            btnRemoveAds.setTextColor(Color.parseColor("#FBBF24"))
            bannerAdContainer.visibility = View.VISIBLE
            if (bannerAdView == null) {
                bannerAdView = AdManager.attachBanner(this, bannerAdContainer)
            }
            if (crossPromoContainer.childCount == 0) {
                AllpickCrossPromo.attach(this, crossPromoContainer)
            } else {
                crossPromoContainer.visibility = View.VISIBLE
            }
            AdManager.preloadInterstitial(this)
        }
    }

    private fun launchArMode(mode: MeasureMode) {
        if (launchingArMode) return
        launchingArMode = true
        AdManager.showBeforeAction(this) {
            launchingArMode = false
            if (isFinishing || isDestroyed) return@showBeforeAction
            savedPlansCountBeforeAr = RulerPrefs.getSavedPlans(this).size
            returnedFromAr = true
            val intent = Intent(this, ArMeasureActivity::class.java).apply {
                putExtra(ArMeasureActivity.EXTRA_MODE, mode.id)
            }
            startActivity(intent)
        }
    }

    private fun openDemoFloorPlan() {
        // L-shaped sample living room (4.6m x 3.8m with alcove, ceiling 2.45m)
        val demoPlan = SavedPlan(
            id = "demo_sample_room",
            title = getString(R.string.demo_plan_title),
            mode = MeasureMode.FLOORPLAN,
            createdAtMs = System.currentTimeMillis(),
            points = listOf(
                Vec3(0.0f, 0f, 0.0f),
                Vec3(4.60f, 0f, 0.0f),
                Vec3(4.60f, 0f, 2.40f),
                Vec3(3.10f, 0f, 2.40f),
                Vec3(3.10f, 0f, 3.80f),
                Vec3(0.0f, 0f, 3.80f)
            ),
            closed = true,
            ceilingHeightM = 2.45f,
            scaleFactor = RulerPrefs.getCalibrationFactor(this)
        )
        val intent = Intent(this, FloorPlanActivity::class.java).apply {
            putExtra(FloorPlanActivity.EXTRA_PLAN_JSON, demoPlan.toJson().toString())
            putExtra(FloorPlanActivity.EXTRA_START_3D, true)
        }
        startActivity(intent)
    }

    private fun refreshHeaderState() {
        btnLanguage.text = "🌐 ${LocaleHelper.currentShortLabel()}"
        val unit = RulerPrefs.getLengthUnit(this)
        btnHomeUnit.text = unit.code

        val factor = RulerPrefs.getCalibrationFactor(this)
        val note = RulerPrefs.getCalibrationNote(this)
        if (kotlin.math.abs(factor - 1.0f) > 0.002f) {
            tvCalibrationStatus.text = getString(
                R.string.status_calibrated,
                factor,
                note.ifBlank { "Custom" }
            )
            tvCalibrationStatus.setTextColor(Color.parseColor("#34D399"))
        } else {
            tvCalibrationStatus.text = getString(R.string.status_uncalibrated)
            tvCalibrationStatus.setTextColor(Color.parseColor("#94A3B8"))
        }
    }

    private fun showQuickCalibrationInfoDialog() {
        val input = EditText(this).apply {
            hint = "1.000 (0.70 ~ 1.30)"
            setText(String.format(Locale.US, "%.3f", RulerPrefs.getCalibrationFactor(this@MainActivity)))
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setPadding(48, 28, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.calib_title)
            .setMessage(R.string.calib_desc)
            .setView(input)
            .setPositiveButton(R.string.calib_apply) { _, _ ->
                val v = input.text.toString().toFloatOrNull()
                if (v != null && v in MeasurementMath.MIN_CALIBRATION..MeasurementMath.MAX_CALIBRATION) {
                    RulerPrefs.setCalibration(this, v, "Manual")
                    Toast.makeText(this, getString(R.string.calib_applied_toast, v), Toast.LENGTH_SHORT).show()
                    refreshHeaderState()
                }
            }
            .setNeutralButton(R.string.calib_reset) { _, _ ->
                RulerPrefs.resetCalibration(this)
                Toast.makeText(this, R.string.calib_reset_toast, Toast.LENGTH_SHORT).show()
                refreshHeaderState()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun renderSavedPlans() {
        savedPlansContainer.removeAllViews()
        val plans = RulerPrefs.getSavedPlans(this)
        if (plans.isEmpty()) {
            tvEmptyPlans.visibility = View.VISIBLE
            return
        }
        tvEmptyPlans.visibility = View.GONE

        val d = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val unit = RulerPrefs.getLengthUnit(this)
        val locale = Locale.getDefault()
        val pyeongLabel = getString(R.string.unit_pyeong)
        val tatamiLabel = getString(R.string.unit_tatami)
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", locale)

        plans.forEachIndexed { index, plan ->
            val metrics = MeasurementMath.computePlanMetrics(plan)

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index > 0) topMargin = dp(8)
                }
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#111C33"))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.parseColor("#243452"))
                }
                setPadding(dp(14), dp(12), dp(12), dp(12))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val intent = Intent(this@MainActivity, FloorPlanActivity::class.java).apply {
                        putExtra(FloorPlanActivity.EXTRA_PLAN_ID, plan.id)
                        putExtra(
                            FloorPlanActivity.EXTRA_START_3D,
                            plan.mode == MeasureMode.FLOORPLAN && plan.ceilingHeightM > 0.05f
                        )
                    }
                    startActivity(intent)
                }
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val titleTv = TextView(this).apply {
                text = plan.title
                setTextColor(Color.parseColor("#F8FAFC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                setTypeface(typeface, Typeface.BOLD)
            }

            val summaryText = if (metrics.floorAreaSqM > 0.0001f) {
                val baseArea = "${MeasurementMath.formatArea(metrics.floorAreaSqM, AreaUnit.SQ_M, pyeongLabel, tatamiLabel, locale)} " +
                    "(${MeasurementMath.formatArea(metrics.floorAreaSqM, AreaUnit.PYEONG, pyeongLabel, tatamiLabel, locale)})"
                if (plan.ceilingHeightM > 0.05f) {
                    "$baseArea  •  H ${MeasurementMath.formatLength(metrics.ceilingHeightM, unit, locale)}"
                } else {
                    "$baseArea  •  ${MeasurementMath.formatLength(metrics.perimeterM, unit, locale)}"
                }
            } else {
                MeasurementMath.formatLength(metrics.perimeterM, unit, locale)
            }
            val metaTv = TextView(this).apply {
                text = "$summaryText\n${dateFmt.format(Date(plan.createdAtMs))}"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(0, dp(3), 0, 0)
            }

            infoCol.addView(titleTv)
            infoCol.addView(metaTv)

            val delBtn = TextView(this).apply {
                text = "✕"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(dp(10), dp(6), dp(6), dp(6))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    confirmDeletePlan(plan)
                }
            }

            card.addView(infoCol)
            card.addView(delBtn)
            savedPlansContainer.addView(card)
        }
    }

    private fun confirmDeletePlan(plan: SavedPlan) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_confirm_title)
            .setMessage(R.string.delete_confirm_msg)
            .setPositiveButton(R.string.btn_delete_plan) { _, _ ->
                RulerPrefs.deletePlan(this, plan.id)
                renderSavedPlans()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
