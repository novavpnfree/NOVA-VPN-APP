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
            Triple(NovaTab.SERVERS, NovaIconKind.SERVERS, "Серверы"),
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
                if (selected) {
                    item.animate().cancel()
                    item.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80L)
                        .withEndAction {
                            item.animate().scaleX(1f).scaleY(1f).setDuration(190L)
                                .setInterpolator(android.view.animation.OvershootInterpolator(1.05f))
                                .start()
                        }.start()
                    icon.animate().rotationBy(18f).setDuration(230L).start()
                    return@setOnClickListener
                }

                val target = when (tab) {
                    NovaTab.HOME -> MainActivity::class.java
                    NovaTab.SERVERS -> ServersActivity::class.java
                    NovaTab.SETTINGS -> NetworkSettingsActivity::class.java
                }
                try {
                    val intent = Intent(activity, target).addFlags(
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                    activity.startActivity(intent)
                    activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                    item.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90L)
                        .withEndAction {
                            item.animate().scaleX(1f).scaleY(1f).setDuration(180L).start()
                        }.start()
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
