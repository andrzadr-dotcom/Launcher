package com.example.yandexmusicscreensaver

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

/**
 * Падающий снег — альтернатива звёздам.
 * Рисуется так же, как ShootingStarsView: без таймеров-аллокаций,
 * простые кружки с плавным покачиванием.
 */
class SnowFallView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : View(ctx, attrs) {

    private data class Flake(
        var x: Float,
        var y: Float,
        var radius: Float,
        var speedPx: Float,
        var swayAmp: Float,
        var swayPhase: Float,
        var alpha: Int
    )

    private val flakes = mutableListOf<Flake>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    private var isRunning = false
    private var lastFrameMs = 0L
    private var timeSec = 0f

    fun start() {
        if (isRunning) return
        isRunning = true
        visibility = VISIBLE
        if (width > 0 && height > 0 && flakes.isEmpty()) buildFlakes()
        lastFrameMs = System.nanoTime() / 1_000_000L
        invalidate()
    }

    fun stop() {
        isRunning = false
        visibility = GONE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        flakes.clear()
        if (w > 0 && h > 0) buildFlakes()
    }

    private fun buildFlakes() {
        if (width <= 0 || height <= 0) return
        val density = resources.displayMetrics.density
        // Плотность снега зависит от размера экрана (и магнитола, и телефон)
        val count = ((width / (62f * density)) * (height / (62f * density)))
            .toInt().coerceIn(45, 230)
        repeat(count) {
            flakes.add(Flake(
                x = Random.nextFloat() * width,
                y = Random.nextFloat() * height,
                radius = (Random.nextFloat() * 2.1f + 1.3f) * density,
                speedPx = (Random.nextFloat() * 42f + 20f) * density,
                swayAmp = (Random.nextFloat() * 13f + 5f) * density,
                swayPhase = Random.nextFloat() * 6.2832f,
                alpha = (Random.nextFloat() * 85f + 120f).toInt()
            ))
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isRunning) return

        val nowMs = System.nanoTime() / 1_000_000L
        val dt = ((nowMs - lastFrameMs).coerceIn(1L, 60L)) / 1000f
        lastFrameMs = nowMs
        timeSec += dt

        val density = resources.displayMetrics.density
        val bottomEdge = height + 10f * density

        for (f in flakes) {
            f.y += f.speedPx * dt
            if (f.y > bottomEdge) {
                f.y = -f.radius * 2f
                f.x = Random.nextFloat() * width
            }
            val drawX = f.x + sin((timeSec + f.swayPhase)).toFloat() * f.swayAmp
            paint.alpha = f.alpha
            canvas.drawCircle(drawX, f.y, f.radius, paint)
        }

        if (isRunning) postInvalidateOnAnimation()
    }
}