package com.nova.vpn

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

object AppPickerDialog {
    fun show(
        activity: Activity,
        selectedPackages: Set<String>,
        onSave: (Set<String>) -> Unit
    ) {
        val palette = NovaAppearance.palette(activity)
        val apps = InstalledAppsLoader.load(activity)
        val selected = selectedPackages.toMutableSet()
        var showSystemApps = false

        fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
        fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
            TextView(activity).apply {
                text = value
                textSize = size
                setTextColor(color)
                includeFontPadding = false
                if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            }
        fun rounded(color: Int, radius: Int, stroke: Int = palette.border) =
            GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(radius).toFloat()
                setStroke(dp(1), stroke)
            }

        val dialog = Dialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(14))
            background = rounded(palette.panel, 25, palette.strongBorder)
        }
        root.addView(label("ПРАВИЛА ДЛЯ ПРИЛОЖЕНИЙ", 16f, palette.text, true))
        root.addView(label(
            "Найди приложение, отметь его и сохрани. Системные приложения можно показать отдельно.",
            11f, palette.muted
        ).apply { setPadding(0, dp(7), 0, dp(12)) })

        val search = EditText(activity).apply {
            hint = "Поиск по названию или package name"
            setSingleLine(true)
            textSize = 14f
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            background = rounded(palette.panelLight, 13)
            setPadding(dp(13), dp(11), dp(13), dp(11))
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(48)))

        val systemSwitch = Switch(activity).apply {
            text = "Показывать системные приложения"
            textSize = 12f
            setTextColor(palette.text)
            isChecked = false
            thumbTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            trackTintList = android.content.res.ColorStateList.valueOf(palette.border)
            NovaAnimations.attachSwitch(this, palette.muted, palette.accent)
        }
        root.addView(systemSwitch, LinearLayout.LayoutParams(-1, dp(42)))

        val selectedText = label("", 11f, palette.accent, true).apply {
            setPadding(0, dp(2), 0, dp(7))
        }
        root.addView(selectedText)
        var saveButton: TextView? = null

        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(activity).apply {
            isFillViewport = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(4))
            addView(list)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        fun render() {
            list.removeAllViews()
            val query = search.text.toString().trim().lowercase()
            val filtered = apps.filter { app ->
                (showSystemApps || !app.isSystem) &&
                    (query.isBlank() ||
                        app.label.lowercase().contains(query) ||
                        app.packageName.lowercase().contains(query))
            }
            selectedText.text = "ВЫБРАНО: ${selected.size} · НАЙДЕНО: ${filtered.size}"

            if (filtered.isEmpty()) {
                list.addView(label(
                    "Ничего не найдено. Попробуй другое название или включи системные приложения.",
                    12f, palette.muted
                ).apply { setPadding(dp(6), dp(18), dp(6), dp(18)) })
                return
            }

            filtered.forEach { app ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(8), dp(7), dp(8))
                    background = rounded(
                        if (app.packageName in selected) 0x443A3157 else palette.panelLight,
                        15
                    )
                    isClickable = true
                    isFocusable = true
                }
                val icon = ImageView(activity).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    val drawable = runCatching {
                        activity.packageManager.getApplicationIcon(app.packageName)
                    }.getOrNull()
                    if (drawable != null) setImageDrawable(drawable)
                    else setImageResource(android.R.drawable.sym_def_app_icon)
                }
                row.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                    marginEnd = dp(11)
                })
                val names = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                names.addView(label(app.label, 13f, palette.text, true))
                names.addView(label(app.packageName, 9f, palette.muted).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(3), 0, 0)
                })
                if (app.isSystem) {
                    names.addView(label("СИСТЕМНОЕ ПРИЛОЖЕНИЕ", 8f, palette.accent, true)
                        .apply { setPadding(0, dp(3), 0, 0) })
                }
                row.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
                val check = CheckBox(activity).apply {
                    buttonTintList = android.content.res.ColorStateList.valueOf(
                        if (app.packageName in selected) palette.accent else palette.muted
                    )
                    isChecked = app.packageName in selected
                    isClickable = false
                    isFocusable = false
                }
                row.addView(check)
                fun toggle() {
                    if (!selected.add(app.packageName)) selected.remove(app.packageName)
                    check.isChecked = app.packageName in selected
                    check.buttonTintList = android.content.res.ColorStateList.valueOf(
                        if (check.isChecked) palette.accent else palette.muted
                    )
                    row.background = rounded(
                        if (check.isChecked) 0x443A3157 else palette.panelLight,
                        15
                    )
                    selectedText.text = "ВЫБРАНО: ${selected.size} · НАЙДЕНО: ${filtered.size}"
                    saveButton?.text = "СОХРАНИТЬ · ${selected.size}"
                    row.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    row.animate().cancel()
                    row.animate().scaleX(0.985f).scaleY(0.985f).setDuration(70L)
                        .withEndAction {
                            row.animate().scaleX(1f).scaleY(1f).setDuration(130L).start()
                        }.start()
                }
                row.setOnClickListener { toggle() }
                check.setOnClickListener { toggle() }
                list.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(6)
                })
            }
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = render()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        systemSwitch.setOnCheckedChangeListener { _, checked ->
            showSystemApps = checked
            render()
        }

        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val cancel = TextView(activity).apply {
            text = "ОТМЕНА"
            gravity = Gravity.CENTER
            textSize = 11f
            setTextColor(palette.muted)
            isClickable = true
            setPadding(dp(8), dp(13), dp(8), dp(13))
        }
        val save = TextView(activity).apply {
            text = "СОХРАНИТЬ · ${selected.size}"
            gravity = Gravity.CENTER
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.text)
            background = rounded(palette.selectedStart, 14, palette.accent)
            isClickable = true
            setPadding(dp(18), dp(13), dp(18), dp(13))
        }
        saveButton = save
        actions.addView(cancel, LinearLayout.LayoutParams(0, dp(46), 1f))
        actions.addView(save, LinearLayout.LayoutParams(0, dp(46), 1.4f))
        root.addView(actions)
        cancel.setOnClickListener { dialog.dismiss() }
        save.setOnClickListener {
            onSave(selected.toSet())
            dialog.dismiss()
        }

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.58f)
            attributes = attributes.apply { gravity = Gravity.BOTTOM }
            val screenHeight = activity.resources.displayMetrics.heightPixels
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                (screenHeight * 0.84f).toInt().coerceAtLeast(dp(420))
            )
        }
        render()
        dialog.show()
        dialog.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            (activity.resources.displayMetrics.heightPixels * 0.84f).toInt().coerceAtLeast(dp(420))
        )
        dialog.window?.setGravity(Gravity.BOTTOM)
    }
}
