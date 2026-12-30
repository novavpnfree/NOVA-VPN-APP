package com.nova.vpn
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class NovaModeSwitchView(context: Context, initialMode: SubscriptionMode, private val onModeSelected: (SubscriptionMode) -> Unit) : FrameLayout(context) {
    private val palette = NovaAppearance.palette(context)
    private val indicator = View(context)
    private val blackTitle = TextView(context)
    private val blackSubtitle = TextView(context)
    private val whiteTitle = TextView(context)
    private val whiteSubtitle = TextView(context)
    private var selectedMode = initialMode
    private var labelAnimator: ValueAnimator? = null

    init {
        setPadding(dp(4), dp(4), dp(4), dp(4))
        clipChildren = false
        clipToPadding = false
        background = GradientDrawable().apply {
            setColor(palette.panel)
            cornerRadius = dp(19).toFloat()
            setStroke(dp(1), palette.border)
        }
        indicator.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(palette.selectedStart, palette.selectedEnd)
        ).apply {
            cornerRadius = dp(15).toFloat()
            setStroke(dp(1), palette.accent)
        }
        indicator.elevation = dp(2).toFloat()
        addView(indicator, LayoutParams(0, LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.START))
        val segments = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        addView(segments, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val black = createSegment(blackTitle, blackSubtitle, "ЧС", "Чёрный список")
        val white = createSegment(whiteTitle, whiteSubtitle, "БС", "Белый список")
        segments.addView(black, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        segments.addView(white, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        black.setOnClickListener { choose(SubscriptionMode.BLACKLIST) }
        white.setOnClickListener { choose(SubscriptionMode.WHITELIST) }
        setSelectedMode(initialMode, animated = false)
    }

    private fun createSegment(title: TextView, subtitle: TextView, top: String, bottom: String): LinearLayout {
        title.apply {
            text = top
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        subtitle.apply {
            text = bottom
            textSize = 10.5f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, dp(2), 0, 0)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(palette.ripple), null, null
            )
            addView(title)
            addView(subtitle)
        }
    }

    private fun choose(mode: SubscriptionMode) {
        val changed = selectedMode != mode
        setSelectedMode(mode, animated = true)
        if (changed) onModeSelected(mode)
    }

    fun setSelectedMode(mode: SubscriptionMode, animated: Boolean = true) {
        selectedMode = mode
        val half = ((width - paddingLeft - paddingRight).coerceAtLeast(0)) / 2f
        val target = if (mode == SubscriptionMode.BLACKLIST) 0f else half
        indicator.animate().cancel()
        if (animated && half > 0f) {
            indicator.animate().translationX(target).scaleX(1.025f).setDuration(110L)
                .withEndAction {
                    indicator.animate().scaleX(1f).setDuration(230L)
                        .setInterpolator(OvershootInterpolator(0.7f)).start()
                }
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                .start()
        } else {
            indicator.translationX = target
            indicator.scaleX = 1f
        }
        labelAnimator?.cancel()
        val blackColor = if (mode == SubscriptionMode.BLACKLIST) palette.text else palette.muted
        val whiteColor = if (mode == SubscriptionMode.WHITELIST) palette.text else palette.muted
        if (animated) {
            val oldBlack = blackTitle.currentTextColor
            val oldWhite = whiteTitle.currentTextColor
            labelAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 220L
                addUpdateListener { a ->
                    val f = a.animatedValue as Float
                    val evaluator = ArgbEvaluator()
                    blackTitle.setTextColor(evaluator.evaluate(f, oldBlack, blackColor) as Int)
                    blackSubtitle.setTextColor(evaluator.evaluate(f, oldBlack, blackColor) as Int)
                    whiteTitle.setTextColor(evaluator.evaluate(f, oldWhite, whiteColor) as Int)
                    whiteSubtitle.setTextColor(evaluator.evaluate(f, oldWhite, whiteColor) as Int)
                }
                start()
            }
        } else {
            blackTitle.setTextColor(blackColor)
            blackSubtitle.setTextColor(blackColor)
            whiteTitle.setTextColor(whiteColor)
            whiteSubtitle.setTextColor(whiteColor)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val contentWidth = (w - paddingLeft - paddingRight).coerceAtLeast(0)
        val contentHeight = (h - paddingTop - paddingBottom).coerceAtLeast(0)
        val params = indicator.layoutParams as LayoutParams
        params.width = contentWidth / 2
        params.height = contentHeight
        params.leftMargin = paddingLeft
        params.topMargin = paddingTop
        indicator.layoutParams = params
        indicator.translationX = if (selectedMode == SubscriptionMode.BLACKLIST) 0f else contentWidth / 2f
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
