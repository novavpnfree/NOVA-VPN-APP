package com.nova.vpn

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

enum class NovaTab { HOME, SERVERS, SETTINGS }

object NovaBottomNavigation {
    fun create(activity: Activity, active: NovaTab): View {
        val palette = NovaAppearance.palette(activity)
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(activity, 7), dp(activity, 6), dp(activity, 7), dp(activity, 6))
            background = GradientDrawable().apply {
                setColor(0xF506070A.toInt())
                cornerRadius = dp(activity, 25).toFloat()
                setStroke(dp(activity, 1), palette.border)
            }
            elevation = dp(activity, 8).toFloat()
        }
        val items = listOf(
            Triple(NovaTab.HOME, NovaIconKind.HOME, "Главная"),
            Triple(NovaTab.SETTINGS, NovaIconKind.SETTINGS, "Настройки")
        )
        items.forEach { (tab, iconKind, title) ->
            val selected = tab == active
            val item = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(activity, 8), dp(activity, 6), dp(activity, 8), dp(activity, 6))
                background = if (selected) GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(palette.selectedStart, palette.selectedEnd)
                ).apply {
                    cornerRadius = dp(activity, 20).toFloat()
                    setStroke(dp(activity, 1), palette.accent)
                } else null
                isClickable = true
                isFocusable = true
            }
            val icon = NovaIconView(
                activity,
                iconKind,
                if (selected) palette.text else palette.muted
            ).apply { setActiveState(selected) }
            item.addView(icon, LinearLayout.LayoutParams(dp(activity, 30), dp(activity, 30)))
            val label = TextView(activity).apply {
                text = title
                textSize = 10.5f
                gravity = Gravity.CENTER
                setTextColor(if (selected) palette.text else palette.muted)
                setTypeface(typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setPadding(0, dp(activity, 2), 0, 0)
            }
            item.addView(label)
            item.layoutParams = LinearLayout.LayoutParams(0, dp(activity, 62), 1f).apply {
                marginStart = dp(activity, 3)
                marginEnd = dp(activity, 3)
            }
            item.setOnClickListener {
                animateTabIcon(icon, tab)
                if (selected) {
                    item.animate().cancel()
                    item.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80L)
                        .withEndAction {
                            item.animate().scaleX(1f).scaleY(1f).setDuration(190L)
                                .setInterpolator(android.view.animation.OvershootInterpolator(1.05f))
                                .start()
                        }.start()
                    return@setOnClickListener
                }

                val target = when (tab) {
                    NovaTab.HOME -> MainActivity::class.java
                    NovaTab.SERVERS -> ServersActivity::class.java
                    NovaTab.SETTINGS -> NetworkSettingsActivity::class.java
                }
                item.postDelayed({
                    try {
                        val intent = Intent(activity, target).addFlags(
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                        activity.startActivity(intent)
                        activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                    } catch (error: ActivityNotFoundException) {
                        Toast.makeText(
                            activity,
                            "Экран не зарегистрирован в приложении: " + (error.message ?: target.simpleName),
                            Toast.LENGTH_LONG
                        ).show()
                    } catch (error: RuntimeException) {
                        Toast.makeText(
                            activity,
                            "Не удалось открыть раздел: " + (error.message ?: "ошибка запуска"),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }, 360L)
            }
            NovaAnimations.attachPress(item)
            bar.addView(item)
        }
        return bar
    }

    private fun animateTabIcon(icon: NovaIconView, tab: NovaTab) {
        icon.animate().cancel()
        icon.alpha = 1f
        icon.scaleX = 1f
        icon.scaleY = 1f
        icon.rotation = 0f
        when (tab) {
            NovaTab.HOME -> icon.animate()
                .scaleX(1.12f).scaleY(1.12f)
                .setDuration(430L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .withEndAction {
                    icon.animate().scaleX(1f).scaleY(1f).setDuration(220L).start()
                }
                .start()
            NovaTab.SETTINGS -> icon.animate()
                .rotationBy(55f)
                .setDuration(520L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .withEndAction {
                    icon.animate().rotation(0f).setDuration(240L).start()
                }
                .start()
            NovaTab.SERVERS -> icon.animate().alpha(1f).setDuration(430L).start()
        }
    }

        private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}

object NovaAnimations {
    fun attachSwitch(view: android.widget.Switch, offColor: Int, onColor: Int) {
        var colorAnimator: android.animation.ValueAnimator? = null

        fun tint(enabled: Boolean) {
            colorAnimator?.cancel()
            val targetColor = if (enabled) onColor else offColor
            val currentColor = view.thumbTintList?.defaultColor ?: offColor
            colorAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 180L
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { animator ->
                    val color = android.animation.ArgbEvaluator().evaluate(
                        animator.animatedValue as Float,
                        currentColor,
                        targetColor
                    ) as Int
                    view.thumbTintList = android.content.res.ColorStateList.valueOf(color)
                    view.trackTintList = android.content.res.ColorStateList.valueOf(
                        android.graphics.Color.argb(
                            105,
                            android.graphics.Color.red(color),
                            android.graphics.Color.green(color),
                            android.graphics.Color.blue(color)
                        )
                    )
                }
                start()
            }
        }

        view.thumbTintList = android.content.res.ColorStateList.valueOf(
            if (view.isChecked) onColor else offColor
        )
        view.setOnTouchListener { target, event ->
            // Do not shrink the thumb or consume the tap; native Switch handles the gesture.
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP) {
                target.postDelayed({
                    if (target.isAttachedToWindow) tint(view.isChecked)
                }, 70L)
            }
            false
        }
    }

        fun attachPress(view: View) {
        view.setOnTouchListener { target, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    target.animate().cancel()
                    target.animate().scaleX(0.972f).scaleY(0.972f).setDuration(80L).start()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    target.animate().cancel()
                    target.animate().scaleX(1f).scaleY(1f).setDuration(205L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.08f))
                        .start()
                }
            }
            false
        }
    }
}
