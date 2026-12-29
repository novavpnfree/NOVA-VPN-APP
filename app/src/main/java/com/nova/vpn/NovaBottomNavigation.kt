package com.nova.vpn

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

enum class NovaTab { HOME, SERVERS, SETTINGS }

object NovaBottomNavigation {
    fun create(activity: Activity, active: NovaTab): View {
        val palette = NovaAppearance.palette(activity)
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(activity, 7), dp(activity, 6), dp(activity, 7), dp(activity, 6))
            background = GradientDrawable().apply {
                setColor(0xE912121B.toInt())
                cornerRadius = dp(activity, 25).toFloat()
                setStroke(dp(activity, 1), palette.border)
            }
            elevation = dp(activity, 8).toFloat()
        }
        val items = listOf(
            Triple(NovaTab.HOME, "⌂", "Главная"),
            Triple(NovaTab.SERVERS, "◎", "Серверы"),
            Triple(NovaTab.SETTINGS, "⚙", "Настройки")
        )
        items.forEach { (tab, glyph, title) ->
            val selected = tab == active
            val item = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(activity, 8), dp(activity, 6), dp(activity, 8), dp(activity, 6))
                background = if (selected) GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(palette.selectedStart, palette.selectedEnd)
                ).apply {
                    cornerRadius = dp(activity, 22).toFloat()
                    setStroke(dp(activity, 1), palette.accent)
                } else null
                isClickable = true
                isFocusable = true
            }
            val icon = TextView(activity).apply {
                text = glyph
                textSize = if (selected) 24f else 22f
                gravity = Gravity.CENTER
                setTextColor(if (selected) palette.text else palette.muted)
            }
            val label = TextView(activity).apply {
                text = title
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(if (selected) palette.text else palette.muted)
                setTypeface(typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setPadding(0, dp(activity, 2), 0, 0)
            }
            item.addView(icon)
            item.addView(label)
            item.layoutParams = LinearLayout.LayoutParams(0, dp(activity, 62), 1f).apply {
                marginStart = dp(activity, 3)
                marginEnd = dp(activity, 3)
            }
            item.setOnClickListener {
                item.animate().cancel()
                item.animate().scaleX(0.94f).scaleY(0.94f).setDuration(75L)
                    .withEndAction {
                        item.animate().scaleX(1f).scaleY(1f).setDuration(190L).start()
                    }.start()
                if (!selected) {
                    val target = when (tab) {
                        NovaTab.HOME -> MainActivity::class.java
                        NovaTab.SERVERS -> ServersActivity::class.java
                        NovaTab.SETTINGS -> NetworkSettingsActivity::class.java
                    }
                    activity.startActivity(
                        Intent(activity, target).addFlags(
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                    )
                    activity.overridePendingTransition(0, 0)
                    activity.finish()
                }
            }
            NovaAnimations.attachPress(item)
            bar.addView(item)
        }
        return bar
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}

object NovaAnimations {
    fun attachPress(view: View) {
        view.setOnTouchListener { target, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    target.animate().cancel()
                    target.animate().scaleX(0.965f).scaleY(0.965f).setDuration(85L).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    target.animate().cancel()
                    target.animate().scaleX(1f).scaleY(1f).setDuration(210L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.1f))
                        .start()
                }
            }
            false
        }
    }
}
