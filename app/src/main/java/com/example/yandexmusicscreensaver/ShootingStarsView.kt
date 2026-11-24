package com.example.yandexmusicscreensaver

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class ShootingStarsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class Star(
        var startX: Float,
        var startY: Float,
        var angleRad: Float,
        var speedPxPerSec: Float,
        var length: Float,
        var progress: Float = 0f,
        var durationSec: Float = 0.85f
    )

    private val activeStars = mutableListOf<Star>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false
    private var lastFrameMs = 0L

    private val spawnRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            spawnStar()

            // С вероятностью 40% запускаем вторую звезду вдогонку
            if (Random.nextFloat() < 0.40f) {
                handler.postDelayed({ if (isRunning) spawnStar() }, Random.nextLong(150L, 500L))
            }

            // Уменьшили паузу: теперь звезды падают чаще (1.2 - 3.5 сек)
            val nextDelay = Random.nextLong(1200L, 3500L)
            handler.postDelayed(this, nextDelay)
        }
    }

    fun start() {
        if (isRunning) return
        isRunning = true
        visibility = VISIBLE
        lastFrameMs = System.nanoTime() / 1_000_000L
        handler.removeCallbacks(spawnRunnable)
        // Первая звезда вылетает быстрее (через 400мс)
        handler.postDelayed(spawnRunnable, 400L)
    }

    fun stop() {
        isRunning = false
        handler.removeCallbacks(spawnRunnable)
        activeStars.clear()
        visibility = GONE
    }

    private fun spawnStar() {
        if (width <= 0 || height <= 0) return
        val sx = Random.nextFloat() * (width * 0.85f)
        val sy = Random.nextFloat() * (height * 0.55f)

        // Чуть больший разброс угла (20..45 градусов)
        val angleDeg = Random.nextFloat() * 25f + 20f
        val angleRad = Math.toRadians(angleDeg.toDouble()).toFloat()

        // Разброс длины хвоста
        val len = Random.nextFloat() * 180f + 120f
        val dur = Random.nextFloat() * 0.45f + 0.60f
        val speed = (width * 0.35f) / dur

        activeStars.add(Star(sx, sy, angleRad, speed, len, 0f, dur))
        if (activeStars.size == 1) {
            lastFrameMs = System.nanoTime() / 1_000_000L
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isRunning || activeStars.isEmpty()) return

        val nowMs = System.nanoTime() / 1_000_000L
        val dt = ((nowMs - lastFrameMs).coerceIn(1L, 60L)) / 1000f
        lastFrameMs = nowMs

        val iter = activeStars.iterator()
        while (iter.hasNext()) {
            val s = iter.next()
            s.progress += dt / s.durationSec
            if (s.progress >= 1f) {
                iter.remove()
                continue
            }

            val dist = s.speedPxPerSec * (s.progress * s.durationSec)
            val cosA = cos(s.angleRad)
            val sinA = sin(s.angleRad)

            val headX = s.startX + dist * cosA
            val headY = s.startY + dist * sinA
            val tailX = headX - s.length * cosA
            val tailY = headY - s.length * sinA

            // Плавное появление в начале и растворение в конце полёта
            val alphaFactor = sin(s.progress * Math.PI).toFloat().coerceIn(0f, 1f)
            val headAlpha = (230 * alphaFactor).toInt()

            // 1. Рисуем хвост (градиент от головы к прозрачному)
            paint.strokeWidth = 3.0f + (s.length / 200f) // Чуть толще у длинных звезд
            paint.shader = LinearGradient(
                headX, headY, tailX, tailY,
                Color.argb(headAlpha, 255, 255, 255),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawLine(tailX, tailY, headX, headY, paint)

            // 2. Рисуем мягкое свечение вокруг головы (Glow)
            glowPaint.shader = RadialGradient(
                headX, headY, 12f,
                Color.argb((headAlpha * 0.4f).toInt(), 255, 255, 255),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(headX, headY, 12f, glowPaint)
            glowPaint.shader = null // Сбрасываем шейдер

            // 3. Рисуем четкую голову звезды
            headPaint.alpha = headAlpha
            canvas.drawCircle(headX, headY, 2.5f, headPaint)
        }

        if (activeStars.isNotEmpty()) {
            postInvalidateOnAnimation()
        }
    }
}