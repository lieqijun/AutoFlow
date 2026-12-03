package com.lieqijun.autoflow

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal const val MP = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WC = ViewGroup.LayoutParams.WRAP_CONTENT

internal fun Context.dp(value: Int): Int =
    (value * resources.displayMetrics.density + 0.5f).toInt()

internal fun Context.clr(resId: Int): Int = getColor(resId)

internal fun Context.text(
    value: CharSequence,
    sizeSp: Float = 13f,
    color: Int = 0,
    bold: Boolean = false,
    lineSpacingDp: Int = 0
): TextView = TextView(this).apply {
    text = value
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(if (color == 0) clr(R.color.text_main) else color)
    if (bold) typeface = Typeface.DEFAULT_BOLD
    if (lineSpacingDp > 0) setLineSpacing(dp(lineSpacingDp).toFloat(), 1f)
}

internal fun Context.roundBg(
    color: Int,
    radiusDp: Int,
    strokeDp: Int = 0,
    strokeColor: Int = Color.TRANSPARENT
): GradientDrawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radiusDp).toFloat()
    if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
}

internal fun Context.ripple(content: Drawable): Drawable =
    RippleDrawable(ColorStateList.valueOf(clr(R.color.ripple)), content, null)

/** 白色（深色为主题色）圆角卡片 */
internal fun Context.cardBox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    background = roundBg(clr(R.color.surface), 12, 1, clr(R.color.stroke))
    setPadding(dp(14), dp(12), dp(14), dp(12))
}

internal fun Context.actionButton(
    label: String,
    primary: Boolean = true,
    sizeSp: Float = 12f,
    onClick: () -> Unit
): TextView = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    gravity = Gravity.CENTER
    setPadding(dp(16), dp(9), dp(16), dp(9))
    val bg = if (primary) {
        roundBg(clr(R.color.accent), 10)
    } else {
        roundBg(Color.TRANSPARENT, 10, 1, clr(R.color.stroke))
    }
    background = ripple(bg)
    setTextColor(if (primary) clr(R.color.on_accent) else clr(R.color.text_main))
    isClickable = true
    setOnClickListener { onClick() }
}

internal fun Context.chipButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    setTextColor(clr(R.color.text_main))
    setPadding(dp(12), dp(7), dp(12), dp(7))
    background = ripple(roundBg(Color.TRANSPARENT, 8, 1, clr(R.color.stroke)))
    isClickable = true
    setOnClickListener { onClick() }
}

internal fun Context.linkText(
    label: String,
    color: Int,
    sizeSp: Float = 12f,
    onClick: () -> Unit
): TextView = TextView(this).apply {
    text = label
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setTextColor(color)
    setPadding(dp(8), dp(4), dp(8), dp(4))
    background = ripple(roundBg(Color.TRANSPARENT, 8))
    isClickable = true
    setOnClickListener { onClick() }
}

internal fun Context.vspace(heightDp: Int): Space = Space(this).apply {
    layoutParams = LinearLayout.LayoutParams(1, dp(heightDp))
}

internal fun Context.hairline(): View = View(this).apply {
    setBackgroundColor(clr(R.color.stroke))
    layoutParams = LinearLayout.LayoutParams(MP, 1)
}

internal fun Context.input(
    hintText: String,
    value: String = "",
    multiline: Boolean = false
): EditText = EditText(this).apply {
    hint = hintText
    setText(value)
    if (!multiline) setSingleLine()
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    setTextColor(clr(R.color.text_main))
    setHintTextColor(clr(R.color.text_hint))
    backgroundTintList = ColorStateList.valueOf(clr(R.color.accent))
    setPadding(0, dp(6), 0, dp(8))
}

internal fun Context.label(value: String): TextView = text(value, 12f, clr(R.color.text_muted)).apply {
    setPadding(0, dp(8), 0, dp(2))
}

internal fun formatDateTime(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))

internal fun parseDateTime(text: String): Long = try {
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).parse(text)?.time ?: 0L
} catch (e: Exception) {
    0L
}

internal fun formatTime(time: Long): String =
    SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(time))
