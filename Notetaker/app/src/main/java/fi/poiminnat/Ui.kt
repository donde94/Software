package fi.poiminnat

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

object C {
    val BG = Color.parseColor("#E8E3DA")
    val PAPER = Color.WHITE
    val INK = Color.parseColor("#1F2328")
    val MUTED = Color.parseColor("#6B6F76")
    val LINE = Color.parseColor("#E3E1D8")
    val MARKER = Color.parseColor("#FFE23A")
    val MARKER_INK = Color.parseColor("#4A3F00")
    val ACCENT = Color.parseColor("#2F5D8A")
    val WHITE_ON = Color.WHITE
    val RED = Color.parseColor("#C62828")
    val GREEN = Color.parseColor("#2E7D32")
}

fun Context.dp(v: Int): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

fun Context.rounded(fill: Int, stroke: Int, radiusDp: Int): GradientDrawable =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

fun Context.chip(label: String, on: Boolean, click: () -> Unit): TextView =
    TextView(this).apply {
        text = label
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (on) C.MARKER_INK else C.INK)
        background = rounded(if (on) C.MARKER else Color.TRANSPARENT, if (on) C.MARKER else C.LINE, 99)
        setPadding(dp(12), dp(7), dp(12), dp(7))
        gravity = Gravity.CENTER
        setOnClickListener { click() }
    }

fun Context.button(label: String, dark: Boolean = false, fill: Int = 0, click: () -> Unit): TextView =
    TextView(this).apply {
        val solid = dark || fill != 0
        text = label
        textSize = if (dark) 16f else 14f
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        setTextColor(if (solid) Color.WHITE else C.INK)
        background = rounded(if (fill != 0) fill else if (dark) C.INK else C.PAPER, if (solid) 0 else C.LINE, 10)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        minHeight = dp(if (dark) 48 else 40)
        setOnClickListener { click() }
    }
