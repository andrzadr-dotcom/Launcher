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
 * Своё всплывающее меню, которое рисуется ВНУТРИ нашего экрана.
 * Отдельное окно не создаётся, поэтому на магнитоле
 * не выезжает системная панель слева.
 */
class InAppMenu(
    private val context: Context,
    private val container: FrameLayout
) {
    data class MenuItem(
        val title: String,
        val destructive: Boolean = false,
        val action: () -> Unit
    )

    private var overlay: FrameLayout? = null
    private var onDismissCallback: (() -> Unit)? = null

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun show(anchor: View, items: List<MenuItem>, onDismiss: (() -> Unit)? = null) {
        dismiss()

        onDismissCallback = onDismiss
        current = this

        val screenW = container.width
        val screenH = container.height
        if (screenW <= 0 || screenH <= 0) {
            current = null
            onDismissCallback = null
            return
        }

        // Затемнение на весь экран: тап мимо меню закрывает его
        val full = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#66000000"))
            isClickable = true
            isFocusable = true
            alpha = 0f
            visibility = View.INVISIBLE
            setOnClickListener { dismiss() }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#F21C1C22"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            isClickable = true
            elevation = dp(10).toFloat()
        }

        items.forEachIndexed { index, item ->
            if (index > 0) {
                card.addView(View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                    ).apply {
                        topMargin = dp(2)
                        bottomMargin = dp(2)
                    }
                    setBackgroundColor(Color.parseColor("#22FFFFFF"))
                })
            }

            val row = TextView(context).apply {
                text = item.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTextColor(if (item.destructive) Color.parseColor("#FF6B6B") else Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setPadding(dp(20), dp(14), dp(20), dp(14))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dismiss()
                    item.action()
                }
            }
            card.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val maxWidth = (screenW * 0.6f).toInt().coerceAtLeast(dp(200))
        card.measure(
            View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(screenH, View.MeasureSpec.AT_MOST)
        )
        val cardW = card.measuredWidth
        val cardH = card.measuredHeight

        // Где на экране находится иконка, по которой нажали
        val anchorPos = IntArray(2)
        anchor.getLocationInWindow(anchorPos)
        val containerPos = IntArray(2)
        container.getLocationInWindow(containerPos)

        val ax = anchorPos[0] - containerPos[0]
        val ay = anchorPos[1] - containerPos[1]

        // Ставим меню справа от иконки, если места нет — слева
        var x = ax + anchor.width + dp(10)
        if (x + cardW > screenW - dp(10)) {
            x = ax - cardW - dp(10)
        }
        if (x < dp(10)) x = dp(10)
        if (x + cardW > screenW - dp(10)) x = screenW - cardW - dp(10)

        // Центрируем по высоте иконки и держим в пределах экрана
        var y = ay - (cardH - anchor.height) / 2
        if (y < dp(10)) y = dp(10)
        if (y + cardH > screenH - dp(10)) y = screenH - cardH - dp(10)

        card.layoutParams = FrameLayout.LayoutParams(cardW, cardH).apply {
            leftMargin = x
            topMargin = y
        }

        full.addView(card)
        container.addView(full)
        overlay = full

        full.visibility = View.VISIBLE
        full.animate().alpha(1f).setDuration(130).start()
        card.scaleX = 0.94f
        card.scaleY = 0.94f
        card.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
    }

    fun dismiss() {
        val o = overlay ?: return
        overlay = null
        if (current === this) current = null

        o.animate().alpha(0f).setDuration(110).withEndAction {
            (o.parent as? ViewGroup)?.removeView(o)
        }.start()

        val cb = onDismissCallback
        onDismissCallback = null
        cb?.invoke()
    }

    companion object {
        private var current: InAppMenu? = null

        val isAnyShowing: Boolean
            get() = current != null

        fun dismissCurrent() {
            current?.dismiss()
        }
    }
}