package org.allpick.arruler

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object AdFreeDialog {

    internal const val TAG_MANAGE_SUBSCRIPTION = "btn_manage_subscription"
    internal const val TAG_MONTHLY_CARD = "card_monthly_plan"
    internal const val TAG_YEARLY_CARD = "card_yearly_plan"

    private data class PlanCardViews(
        val card: LinearLayout,
        val priceView: TextView
    )

    fun show(activity: Activity) {
        showDialog(activity)
    }

    internal fun showDialog(activity: Activity): AlertDialog? {
        if (activity.isFinishing || activity.isDestroyed) return null

        AdFreeBillingManager.init(activity)
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val initialAdFree = AdFreeBillingManager.isAdFree(activity)
        var purchaseInFlight = false
        var restoreInFlight = false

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

        if (initialAdFree) {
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
                    setPadding(0, dp(4), 0, dp(10))
                }
            )
            val manageBtn = TextView(activity).apply {
                tag = TAG_MANAGE_SUBSCRIPTION
                text = activity.getString(R.string.btn_manage_subscription)
                setTextColor(Color.parseColor("#0B1325"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#34D399"))
                    cornerRadius = dp(10).toFloat()
                }
                setPadding(dp(12), dp(9), dp(12), dp(9))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener { openManageSubscription(activity) }
            }
            activeCard.addView(manageBtn)
            root.addView(activeCard)
        }

        lateinit var monthlyViews: PlanCardViews
        lateinit var yearlyViews: PlanCardViews

        fun syncCardStates() {
            val disabled = AdFreeBillingManager.isAdFree(activity) || purchaseInFlight || restoreInFlight
            val alphaVal = if (disabled) 0.55f else 1f
            monthlyViews.card.isEnabled = !disabled
            monthlyViews.card.isClickable = !disabled
            monthlyViews.card.isFocusable = !disabled
            monthlyViews.card.alpha = alphaVal
            yearlyViews.card.isEnabled = !disabled
            yearlyViews.card.isClickable = !disabled
            yearlyViews.card.isFocusable = !disabled
            yearlyViews.card.alpha = alphaVal
        }

        fun launchPlan(basePlanId: String) {
            if (purchaseInFlight || restoreInFlight || AdFreeBillingManager.isAdFree(activity)) return
            purchaseInFlight = true
            syncCardStates()
            AdFreeBillingManager.launchSubscription(
                activity = activity,
                basePlanId = basePlanId,
                onMessage = { msg ->
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
                    }
                },
                onFlowEnded = {
                    purchaseInFlight = false
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        syncCardStates()
                    }
                }
            )
        }

        // Monthly Plan Card
        monthlyViews = buildPlanCard(
            activity = activity,
            dp = ::dp,
            cardTag = TAG_MONTHLY_CARD,
            title = activity.getString(R.string.ad_free_monthly_title),
            price = AdFreeBillingManager.getMonthlyPriceText(activity),
            description = activity.getString(R.string.ad_free_monthly_desc),
            badgeText = null,
            highlighted = false,
            disabled = initialAdFree
        ) {
            launchPlan(AdFreeBillingManager.BASE_PLAN_MONTHLY)
        }
        root.addView(monthlyViews.card)

        // Yearly Plan Card (50% OFF)
        yearlyViews = buildPlanCard(
            activity = activity,
            dp = ::dp,
            cardTag = TAG_YEARLY_CARD,
            title = activity.getString(R.string.ad_free_yearly_title),
            price = AdFreeBillingManager.getYearlyPriceText(activity),
            description = activity.getString(R.string.ad_free_yearly_desc),
            badgeText = activity.getString(R.string.ad_free_yearly_badge),
            highlighted = true,
            disabled = initialAdFree
        ) {
            launchPlan(AdFreeBillingManager.BASE_PLAN_YEARLY)
        }
        (yearlyViews.card.layoutParams as LinearLayout.LayoutParams).topMargin = dp(10)
        root.addView(yearlyViews.card)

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
            if (active && !initialAdFree && dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                dialog.dismiss()
            } else if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                syncCardStates()
            }
        }
        val priceListener: () -> Unit = {
            if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                monthlyViews.priceView.text = AdFreeBillingManager.getMonthlyPriceText(activity)
                yearlyViews.priceView.text = AdFreeBillingManager.getYearlyPriceText(activity)
            }
        }

        AdFreeBillingManager.addListener(statusListener)
        AdFreeBillingManager.addPriceListener(priceListener)
        dialog.setOnDismissListener {
            AdFreeBillingManager.removeListener(statusListener)
            AdFreeBillingManager.removePriceListener(priceListener)
        }

        dialog.show()

        // Override Restore button AFTER show() so dialog stays open until query completes
        val restoreBtn = dialog.getButton(DialogInterface.BUTTON_NEUTRAL)
        restoreBtn?.setOnClickListener {
            if (restoreInFlight || purchaseInFlight) return@setOnClickListener
            restoreInFlight = true
            restoreBtn.isEnabled = false
            syncCardStates()
            AdFreeBillingManager.refreshPurchases(activity) { restored ->
                restoreInFlight = false
                if (activity.isFinishing || activity.isDestroyed) return@refreshPurchases
                restoreBtn.isEnabled = true
                syncCardStates()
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

        return dialog
    }

    private fun openManageSubscription(activity: Activity) {
        val uri = Uri.parse(
            "https://play.google.com/store/account/subscriptions?sku=${AdFreeBillingManager.PRODUCT_ID_AD_FREE}&package=${activity.packageName}"
        )
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Throwable) {
            // No browser / Play Store available
        }
    }

    private fun buildPlanCard(
        activity: Activity,
        dp: (Int) -> Int,
        cardTag: String,
        title: String,
        price: String,
        description: String,
        badgeText: String?,
        highlighted: Boolean,
        disabled: Boolean,
        onClick: () -> Unit
    ): PlanCardViews {
        val card = LinearLayout(activity).apply {
            tag = cardTag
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
            alpha = if (disabled) 0.55f else 1f
            isEnabled = !disabled
            isClickable = !disabled
            isFocusable = !disabled
            setOnClickListener {
                if (isEnabled) onClick()
            }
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

        return PlanCardViews(card = card, priceView = priceView)
    }
}
