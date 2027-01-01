package com.nova.vpn

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.Switch

object NovaGlass {
    fun panel(
        context: android.content.Context,
        palette: NovaPalette,
        radiusDp: Float = 18f,
        fill: Int = palette.panel
    ): Drawable {
        val radius = radiusDp * context.resources.displayMetrics.density
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(blend(fill, Color.WHITE, 0.085f), fill, blend(fill, Color.BLACK, 0.045f))
        ).apply {
            cornerRadius = radius
            setStroke(dp(context, 1), withAlpha(palette.accent, 72))
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x2AFFFFFF, 0x0FFFFFFF, 0x00FFFFFF)
        ).apply { cornerRadius = radius }
        val edge = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            cornerRadius = radius
            setStroke(dp(context, 1), 0x34FFFFFF)
        }
        return LayerDrawable(arrayOf(base, sheen, edge))
    }

    fun button(
        context: android.content.Context,
        palette: NovaPalette,
        radiusDp: Float = 16f
    ): Drawable {
        val radius = radiusDp * context.resources.displayMetrics.density
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                blend(palette.buttonStart, Color.WHITE, 0.18f),
                blend(palette.buttonStart, palette.buttonEnd, 0.35f),
                palette.buttonEnd
            )
        ).apply {
            cornerRadius = radius
            setStroke(dp(context, 1), withAlpha(palette.buttonStroke, 220))
        }
        val sheen = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x3AFFFFFF, 0x14FFFFFF, 0x00FFFFFF)
        ).apply { cornerRadius = radius }
        val edge = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            cornerRadius = radius
            setStroke(dp(context, 1), 0x45FFFFFF)
        }
        return LayerDrawable(arrayOf(base, sheen, edge))
    }

    fun rippleMask(context: android.content.Context, palette: NovaPalette, radiusDp: Float): Drawable {
        val mask = GradientDrawable().apply {
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(palette.ripple), null, mask)
    }

    fun decorateSwitch(view: Switch, palette: NovaPalette) {
        val context = view.context
        view.background = panel(context, palette, 16f, palette.panelLight)
        view.setPadding(dp(context, 12), dp(context, 6), dp(context, 10), dp(context, 6))
        view.minimumHeight = dp(context, 50)
        val thumb = blend(if (view.isChecked) palette.success else palette.muted, Color.WHITE, 0.16f)
        val track = if (view.isChecked) withAlpha(palette.accent, 150) else withAlpha(palette.muted, 72)
        view.thumbTintList = ColorStateList.valueOf(thumb)
        view.trackTintList = ColorStateList.valueOf(track)
    }

    private fun blend(first: Int, second: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(first) * (1f - t) + Color.red(second) * t).toInt(),
            (Color.green(first) * (1f - t) + Color.green(second) * t).toInt(),
            (Color.blue(first) * (1f - t) + Color.blue(second) * t).toInt()
        )
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun dp(context: android.content.Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
