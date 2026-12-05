package org.allpick.arruler.data

import android.content.Context
import org.allpick.arruler.engine.AreaUnit
import org.allpick.arruler.engine.LengthUnit
import org.allpick.arruler.engine.MeasurementMath
import org.allpick.arruler.engine.SavedPlan
import org.json.JSONArray

object RulerPrefs {
    private const val PREFS_NAME = "allpick_ar_ruler_prefs"
    private const val KEY_LENGTH_UNIT = "length_unit"
    private const val KEY_AREA_UNIT = "area_unit"
    private const val KEY_SNAP_90 = "snap_90_enabled"
    private const val KEY_CALIBRATION_FACTOR = "calibration_factor"
    private const val KEY_CALIBRATION_NOTE = "calibration_note"
    private const val KEY_SAVED_PLANS = "saved_plans_json_v1"
    private const val MAX_SAVED_PLANS = 50

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLengthUnit(context: Context): LengthUnit =
        LengthUnit.fromCode(prefs(context).getString(KEY_LENGTH_UNIT, LengthUnit.CM.code))

    fun setLengthUnit(context: Context, unit: LengthUnit) {
        prefs(context).edit().putString(KEY_LENGTH_UNIT, unit.code).apply()
    }

    fun getAreaUnit(context: Context): AreaUnit =
        AreaUnit.fromCode(prefs(context).getString(KEY_AREA_UNIT, AreaUnit.SQ_M.code))

    fun setAreaUnit(context: Context, unit: AreaUnit) {
        prefs(context).edit().putString(KEY_AREA_UNIT, unit.code).apply()
    }

    fun isSnap90Enabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SNAP_90, true)

    fun setSnap90Enabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SNAP_90, enabled).apply()
    }

    fun getCalibrationFactor(context: Context): Float =
        prefs(context).getFloat(KEY_CALIBRATION_FACTOR, 1.0f)
            .coerceIn(MeasurementMath.MIN_CALIBRATION, MeasurementMath.MAX_CALIBRATION)

    fun setCalibration(context: Context, factor: Float, note: String) {
        val safe = factor.coerceIn(MeasurementMath.MIN_CALIBRATION, MeasurementMath.MAX_CALIBRATION)
        prefs(context).edit()
            .putFloat(KEY_CALIBRATION_FACTOR, safe)
            .putString(KEY_CALIBRATION_NOTE, note)
            .apply()
    }

    fun resetCalibration(context: Context) {
        prefs(context).edit()
            .putFloat(KEY_CALIBRATION_FACTOR, 1.0f)
            .remove(KEY_CALIBRATION_NOTE)
            .apply()
    }

    fun getCalibrationNote(context: Context): String =
        prefs(context).getString(KEY_CALIBRATION_NOTE, "") ?: ""

    fun getSavedPlans(context: Context): List<SavedPlan> {
        val raw = prefs(context).getString(KEY_SAVED_PLANS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<SavedPlan>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                SavedPlan.fromJson(obj)?.let { list.add(it) }
            }
            list.sortedByDescending { it.createdAtMs }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun savePlan(context: Context, plan: SavedPlan) {
        val current = getSavedPlans(context).filterNot { it.id == plan.id }.toMutableList()
        current.add(0, plan)
        val trimmed = current.take(MAX_SAVED_PLANS)
        val arr = JSONArray()
        for (item in trimmed) arr.put(item.toJson())
        prefs(context).edit().putString(KEY_SAVED_PLANS, arr.toString()).apply()
    }

    fun deletePlan(context: Context, planId: String) {
        val updated = getSavedPlans(context).filterNot { it.id == planId }
        val arr = JSONArray()
        for (item in updated) arr.put(item.toJson())
        prefs(context).edit().putString(KEY_SAVED_PLANS, arr.toString()).apply()
    }

    fun getPlanById(context: Context, planId: String): SavedPlan? =
        getSavedPlans(context).firstOrNull { it.id == planId }
}
