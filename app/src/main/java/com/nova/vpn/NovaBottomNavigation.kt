package com.nova.vpn

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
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
            setPadding(dp(activity, 5), dp(activity, 3), dp(activity, 5), dp(activity, 3))
            background = NovaGlass.panel(activity, palette, 22f, palette.panel)
            elevation = dp(activity, 10).toFloat()
            clipChildren = false
        }
        val items = listOf(
            Triple(NovaTab.HOME, NovaIconKind.HOME, "Главная"),
            Triple(NovaTab.SERVERS, NovaIconKind.SERVERS, "Серверы"),
            Triple(NovaTab.SETTINGS, NovaIconKind.SETTINGS, "Настройки")
        )
        items.forEach { (tab, iconKind, title) ->
            val selected = tab == active
            val item = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(activity, 5), dp(activity, 4), dp(activity, 5), dp(activity, 3))
                background = if (selected) NovaGlass.button(activity, palette, 17f) else null
                isClickable = true
                isFocusable = true
            }
            val icon = NovaIconView(
                activity,
                iconKind,
                if (selected) palette.text else palette.muted
            ).apply { setActiveState(selected) }
            item.addView(icon, LinearLayout.LayoutParams(dp(activity, 25), dp(activity, 25)))
            val label = TextView(activity).apply {
                text = title
                textSize = 9.5f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(if (selected) palette.text else palette.muted)
                typeface = android.graphics.Typeface.create(
                    "sans-serif",
                    if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
                )
                setPadding(0, dp(activity, 2), 0, 0)
            }
            item.addView(label)
            item.layoutParams = LinearLayout.LayoutParams(0, dp(activity, 56), 1f).apply {
                marginStart = dp(activity, 2)
                marginEnd = dp(activity, 2)
            }
            item.setOnClickListener {
                animateTabIcon(icon, tab, activity)
                if (selected) {
                    item.animate().cancel()
                    item.animate().translationY(-dp(activity, 2).toFloat()).scaleX(1.02f).scaleY(1.02f)
                        .setDuration(120L)
                        .withEndAction {
                            item.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(150L)
                                .setInterpolator(android.view.animation.OvershootInterpolator(0.75f)).start()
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
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                        activity.startActivity(intent)
                        activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                    } catch (error: ActivityNotFoundException) {
                        Toast.makeText(
                            activity,
                            "Экран не зарегистрирован: " + (error.message ?: target.simpleName),
                            Toast.LENGTH_LONG
                        ).show()
                    } catch (error: RuntimeException) {
                        Toast.makeText(
                            activity,
                            "Не удалось открыть раздел: " + (error.message ?: "ошибка запуска"),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }, 160L)
            }
            NovaAnimations.attachPress(item)
            bar.addView(item)
        }
        return bar
    }

    private fun animateTabIcon(icon: NovaIconView, tab: NovaTab, activity: Activity) {
        icon.animate().cancel()
        icon.alpha = 1f
        icon.scaleX = 1f
        icon.scaleY = 1f
        icon.rotation = 0f
        icon.translationY = 0f
        when (tab) {
            NovaTab.HOME -> icon.animate()
                .translationY(-dp(activity, 4).toFloat())
                .scaleX(1.13f).scaleY(1.13f)
                .setDuration(210L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .withEndAction {
                    icon.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(180L).start()
                }.start()
            NovaTab.SERVERS -> icon.animate()
                .scaleX(1.12f).scaleY(0.88f)
                .setDuration(150L)
                .withEndAction {
                    icon.animate().scaleX(1f).scaleY(1f).setDuration(190L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(0.8f)).start()
                }.start()
            NovaTab.SETTINGS -> icon.animate()
                .rotationBy(48f)
                .setDuration(210L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .withEndAction { icon.animate().rotation(0f).setDuration(170L).start() }
                .start()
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
                duration = 210L
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { animator ->
                    val color = android.animation.ArgbEvaluator().evaluate(
                        animator.animatedValue as Float,
                        currentColor,
                        targetColor
                    ) as Int
                    view.thumbTintList = android.content.res.ColorStateList.valueOf(color)
                    val trackColor = if (enabled) onColor else offColor
                    view.trackTintList = android.content.res.ColorStateList.valueOf(
                        android.graphics.Color.argb(
                            if (enabled) 145 else 65,
                            android.graphics.Color.red(trackColor),
                            android.graphics.Color.green(trackColor),
                            android.graphics.Color.blue(trackColor)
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
            if (event.actionMasked == android.view.MotionEvent.ACTION_UP) {
                target.postDelayed({
                    if (target.isAttachedToWindow) tint(view.isChecked)
                }, 60L)
            }
            false
        }
    }

    fun attachPress(view: View) {
        val density = view.resources.displayMetrics.density
        view.setOnTouchListener { target, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    target.animate().cancel()
                    target.animate()
                        .translationY(1.5f * density)
                        .scaleX(0.985f).scaleY(0.985f)
                        .setDuration(75L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator())
                        .start()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    target.animate().cancel()
                    target.animate()
                        .translationY(-2f * density)
                        .scaleX(1f).scaleY(1f)
                        .setDuration(135L)
                        .setInterpolator(android.view.animation.OvershootInterpolator(0.75f))
                        .withEndAction { target.animate().translationY(0f).setDuration(115L).start() }
                        .start()
                }
            }
            false
        }
    }
}