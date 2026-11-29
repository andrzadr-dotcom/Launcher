package com.example.yandexmusicscreensaver

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Своё окно (подтверждение / настройки), которое рисуется ВНУТРИ нашего экрана.
 * Отдельное системное окно не создаётся, поэтому на магнитоле
 * не выезжает системная панель слева.
 */
class InAppDialog(
    private val context: Context,
    private val container: FrameLayout
) {
    data class DialogButton(
        val title: String,
        val textColor: Int = Color.WHITE,
        val action: () -> Unit
    )

    private var overlay: FrameLayout? = null
    private var onDismissCallback: (() -> Unit)? = null

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun show(
        title: String,
        content: View,
        buttons: List<DialogButton>,
        contentHeightPx: Int = 0,
        onDismiss: (() -> Unit)? = null
    ) {
        dismiss()

        val screenW = container.width
        val screenH = container.height
        if (screenW <= 0 || screenH <= 0) return
        if (content.parent != null) (content.parent as? ViewGroup)?.removeView(content)

        onDismissCallback = onDismiss
        current = this

        val full = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#99000000"))
            isClickable = true
            isFocusable = true
            alpha = 0f
        }
        full.setOnClickListener { dismiss() }

        val cardWidth = (screenW * 0.70f).toInt().coerceIn(dp(280), screenW - dp(40))

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#F21C1C22"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            isClickable = true
            elevation = dp(14).toFloat()
            setPadding(dp(22), dp(18), dp(22), dp(14))
        }

        card.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(14))
        })

        val maxContentH = screenH - dp(180)
        val contentH = if (contentHeightPx > 0) contentHeightPx.coerceAtMost(maxContentH)
        else ViewGroup.LayoutParams.WRAP_CONTENT

        card.addView(
            content,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, contentH)
        )

        if (buttons.isNotEmpty()) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(10), 0, 0)
            }
            buttons.forEach { b ->
                row.addView(TextView(context).apply {
                    text = b.title
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    setTextColor(b.textColor)
                    gravity = Gravity.CENTER
                    setPadding(dp(18), dp(12), dp(18), dp(12))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        dismiss()
                        b.action()
                    }
                })
            }
            card.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        full.addView(
            card,
            FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER
            }
        )

        container.addView(full)
        overlay = full

        full.animate().alpha(1f).setDuration(140).start()
        card.scaleX = 0.95f
        card.scaleY = 0.95f
        card.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
    }

    fun dismiss() {
        val o = overlay ?: return
        overlay = null
        if (current === this) current = null

        o.animate().alpha(0f).setDuration(120).withEndAction {
            (o.parent as? ViewGroup)?.removeView(o)
        }.start()

        val cb = onDismissCallback
        onDismissCallback = null
        cb?.invoke()
    }

    companion object {
        private var current: InAppDialog? = null

        val isAnyShowing: Boolean
            get() = current != null

        fun dismissCurrent() {
            current?.dismiss()
        }
    }
}