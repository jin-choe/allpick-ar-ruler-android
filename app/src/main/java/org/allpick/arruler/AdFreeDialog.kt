package org.allpick.arruler

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object AdFreeDialog {

    fun show(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return

        AdFreeBillingManager.init(activity)
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val isAdFree = AdFreeBillingManager.isAdFree(activity)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1325"))
            setPadding(dp(20), dp(18), dp(20), dp(12))
        }

        val titleTv = TextView(activity).apply {
            text = activity.getString(R.string.ad_free_dialog_title)
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, Typeface.BOLD)
        }
        root.addView(titleTv)

        val subtitleTv = TextView(activity).apply {
            text = activity.getString(R.string.ad_free_dialog_subtitle)
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(6), 0, dp(14))
        }
        root.addView(subtitleTv)

        if (isAdFree) {
            val activeCard = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#0D2E26"))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.parseColor("#10B981"))
                }
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(12)
                }
            }
            activeCard.addView(
                TextView(activity).apply {
                    text = activity.getString(R.string.ad_free_active_badge)
                    setTextColor(Color.parseColor("#34D399"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTypeface(typeface, Typeface.BOLD)
                }
            )
            activeCard.addView(
                TextView(activity).apply {
                    text = activity.getString(R.string.ad_free_active_desc)
                    setTextColor(Color.parseColor("#CBD5E1"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding(0, dp(4), 0, 0)
                }
            )
            root.addView(activeCard)
        }

        // Monthly Plan Card
        val monthlyCard = buildPlanCard(
            activity = activity,
            dp = ::dp,
            title = activity.getString(R.string.ad_free_monthly_title),
            price = AdFreeBillingManager.getMonthlyPriceText(activity),
            description = activity.getString(R.string.ad_free_monthly_desc),
            badgeText = null,
            highlighted = false
        ) {
            AdFreeBillingManager.launchSubscription(
                activity,
                AdFreeBillingManager.BASE_PLAN_MONTHLY
            ) { msg ->
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(monthlyCard)

        // Yearly Plan Card (50% OFF)
        val yearlyCard = buildPlanCard(
            activity = activity,
            dp = ::dp,
            title = activity.getString(R.string.ad_free_yearly_title),
            price = AdFreeBillingManager.getYearlyPriceText(activity),
            description = activity.getString(R.string.ad_free_yearly_desc),
            badgeText = activity.getString(R.string.ad_free_yearly_badge),
            highlighted = true
        ) {
            AdFreeBillingManager.launchSubscription(
                activity,
                AdFreeBillingManager.BASE_PLAN_YEARLY
            ) { msg ->
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
            }
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(10)
        }
        root.addView(yearlyCard)

        val noteTv = TextView(activity).apply {
            text = activity.getString(R.string.ad_free_manage_note)
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, dp(12), 0, dp(4))
        }
        root.addView(noteTv)

        val scroll = ScrollView(activity).apply {
            addView(root)
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(scroll)
            .setNeutralButton(R.string.ad_free_restore, null)
            .setNegativeButton(R.string.ad_free_close, null)
            .create()

        val statusListener: (Boolean) -> Unit = { active ->
            if (active && dialog.isShowing) {
                dialog.dismiss()
            }
        }
        AdFreeBillingManager.addListener(statusListener)
        dialog.setOnDismissListener {
            AdFreeBillingManager.removeListener(statusListener)
        }

        dialog.show()

        // Override Restore button so it does not auto-dismiss before check finishes
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)?.setOnClickListener {
            AdFreeBillingManager.refreshPurchases(activity) { restored ->
                val msgRes = if (restored) {
                    R.string.billing_restore_found
                } else {
                    R.string.billing_restore_empty
                }
                Toast.makeText(activity, msgRes, Toast.LENGTH_SHORT).show()
                if (restored && dialog.isShowing) {
                    dialog.dismiss()
                }
            }
        }
    }

    private fun buildPlanCard(
        activity: Activity,
        dp: (Int) -> Int,
        title: String,
        price: String,
        description: String,
        badgeText: String?,
        highlighted: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            background = GradientDrawable().apply {
                setColor(Color.parseColor(if (highlighted) "#162544" else "#111C33"))
                cornerRadius = dp(14).toFloat()
                setStroke(
                    dp(if (highlighted) 2 else 1),
                    Color.parseColor(if (highlighted) "#F59E0B" else "#243452")
                )
            }
            setPadding(dp(14), dp(14), dp(14), dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val titleView = TextView(activity).apply {
            text = title
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topRow.addView(titleView)

        if (!badgeText.isNullOrBlank()) {
            val badgeView = TextView(activity).apply {
                text = badgeText
                setTextColor(Color.parseColor("#080F1E"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(typeface, Typeface.BOLD)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FBBF24"))
                    cornerRadius = dp(99).toFloat()
                }
                setPadding(dp(8), dp(3), dp(8), dp(3))
            }
            topRow.addView(badgeView)
        }

        card.addView(topRow)

        val priceView = TextView(activity).apply {
            text = price
            setTextColor(Color.parseColor(if (highlighted) "#FBBF24" else "#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(2))
        }
        card.addView(priceView)

        val descView = TextView(activity).apply {
            text = description
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        card.addView(descView)

        return card
    }
}
