package com.example.yandexmusicscreensaver

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

/**
 * Падающий снег с ощущением глубины.
 *
 * Три слоя (дальний / средний / ближний): у каждого свой размер, яркость и скорость,
 * поэтому снег выглядит объёмным. Плюс общий ветер с порывами.
 * Снежинки рисуются мягким размытым пятнышком — натуральнее и быстрее жёстких кружков.
 *
 * Три стиля: calm (спокойный), windy (активный), storm (метель).
 * Если isFrontLayer = true — это редкий слой крупных полупрозрачных снежинок
 * поверх интерфейса.
 */
class SnowFallView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : View(ctx, attrs) {

    companion object {
        const val STYLE_CALM = "calm"
        const val STYLE_WINDY = "windy"
        const val STYLE_STORM = "storm"
    }

    private data class Flake(
        var x: Float,
        var y: Float,
        var radius: Float,
        var speedPx: Float,
        var swayAmp: Float,
        var swayPhase: Float,
        var alpha: Int,
        var driftFactor: Float
    )

    private val flakes = mutableListOf<Flake>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val texDst = RectF()
    // Чёткий снег переднего слоя: точки и смаз-полоски
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var softTexture: Bitmap? = null
    private val softTextureRadius = 32f
    private var isRunning = false
    private var lastFrameMs = 0L
    private var timeSec = 0f

    private var windPhase = Random.nextFloat() * 6.2832f
    private var gustPhase = Random.nextFloat() * 6.2832f

    /** Стиль снега: calm / windy / storm */
    var style: String = STYLE_CALM
        set(value) {
            if (field == value) return
            field = value
            flakes.clear()
            if (width > 0 && height > 0) buildFlakes()
            invalidate()
        }

    /** true — редкий слой крупных снежинок поверх интерфейса */
    var isFrontLayer: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            flakes.clear()
            if (width > 0 && height > 0) buildFlakes()
            invalidate()
        }

    fun start() {
        if (isRunning) return
        isRunning = true
        visibility = VISIBLE
        ensureTexture()
        if ((width > 0 && height > 0) && flakes.isEmpty()) buildFlakes()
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

    /**
     * Готовим один раз мягкое размытое пятнышко — потом просто «штампуем» его.
     */
    private fun ensureTexture() {
        if (softTexture != null) return
        val size = (softTextureRadius * 2f).toInt().coerceAtLeast(2)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(
            softTextureRadius, softTextureRadius, softTextureRadius,
            intArrayOf(
                Color.argb(255, 255, 255, 255),
                Color.argb(140, 255, 255, 255),
                Color.argb(0, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(softTextureRadius, softTextureRadius, softTextureRadius, p)
        softTexture = bmp
    }

    private fun buildFlakes() {
        if (width <= 0 || height <= 0) return
        val dp = resources.displayMetrics.density
        flakes.clear()
        ensureTexture()

        // -------- Передний слой: мелкий ЧЁТКИЙ снег, летящий мимо --------
        if (isFrontLayer) {
            val frontSpeedMul = if (style == STYLE_STORM) 1.6f else 1f
            val count = ((width / dp) / 120f).toInt().coerceIn(6, 22)
            repeat(count) {
                flakes.add(
                    Flake(
                        x = Random.nextFloat() * width,
                        y = Random.nextFloat() * height,
                        radius = (Random.nextFloat() * 2.6f + 2.0f) * dp,
                        speedPx = (Random.nextFloat() * 150f + 120f) * dp * frontSpeedMul,
                        swayAmp = (Random.nextFloat() * 10f + 4f) * dp,
                        swayPhase = Random.nextFloat() * 6.2832f,
                        alpha = Random.nextInt(150, 225),
                        driftFactor = 1.8f
                    )
                )
            }
            return
        }

        // -------- Фон: три слоя глубины --------
        val cell = when (style) {
            STYLE_WINDY -> 76f
            STYLE_STORM -> 52f
            else -> 68f
        } * dp
        val total = ((width / cell) * (height / cell)).toInt().coerceIn(55, 420)

        val farCount = (total * 0.55f).toInt()
        val midCount = (total * 0.33f).toInt()
        val nearCount = (total - farCount - midCount).coerceAtLeast(0)

        val speedMul = when (style) {
            STYLE_WINDY -> 1.7f
            STYLE_STORM -> 2.4f
            else -> 1.0f
        }

        fun addLayer(
            count: Int,
            rMin: Float, rMax: Float,
            sMin: Float, sMax: Float,
            aMin: Int, aMax: Int,
            swayMin: Float, swayMax: Float,
            drift: Float
        ) {
            repeat(count) {
                flakes.add(
                    Flake(
                        x = Random.nextFloat() * width,
                        y = Random.nextFloat() * height,
                        radius = (Random.nextFloat() * (rMax - rMin) + rMin) * dp,
                        speedPx = (Random.nextFloat() * (sMax - sMin) + sMin) * dp * speedMul,
                        swayAmp = (Random.nextFloat() * (swayMax - swayMin) + swayMin) * dp,
                        swayPhase = Random.nextFloat() * 6.2832f,
                        alpha = Random.nextInt(aMin, aMax),
                        driftFactor = drift
                    )
                )
            }
        }

        // Дальние: мелкие, тусклые, медленные
        addLayer(farCount, 0.9f, 1.9f, 16f, 30f, 70, 115, 2f, 7f, 0.45f)
        // Средние
        addLayer(midCount, 1.9f, 3.1f, 28f, 52f, 120, 175, 4f, 11f, 1.0f)
        // Ближние: крупные, яркие, быстрые
        addLayer(nearCount, 3.1f, 5.0f, 48f, 82f, 170, 230, 6f, 15f, 1.65f)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isRunning || flakes.isEmpty()) return
        ensureTexture()
        val tex = softTexture ?: return

        val nowMs = System.nanoTime() / 1_000_000L
        val dt = ((nowMs - lastFrameMs).coerceIn(1L, 60L)) / 1000f
        lastFrameMs = nowMs
        timeSec += dt

        val dp = resources.displayMetrics.density
        val bottomEdge = height + 50f * dp

        // Общий ветер: медленное дыхание + порывы
        val windStrength = when (style) {
            STYLE_WINDY -> 46f
            STYLE_STORM -> 100f
            else -> 15f
        } * dp
        val wind = (
                sin(timeSec * 0.24f + windPhase) * 0.62f +
                        sin(timeSec * 0.93f + gustPhase) * 0.38f
                ) * windStrength

        // Передний слой рисуем чётко, в метле — ещё и полосками по движению
        val sharp = isFrontLayer
        val streaks = isFrontLayer && style == STYLE_STORM

        for (f in flakes) {
            f.y += f.speedPx * dt
            f.x += wind * f.driftFactor * dt

            if (f.y > bottomEdge) {
                f.y = -f.radius * 2f
                f.x = Random.nextFloat() * width
                f.swayPhase = Random.nextFloat() * 6.2832f
            }
            if (f.x < -80f * dp) f.x = width + 50f * dp
            if (f.x > width + 80f * dp) f.x = -50f * dp

            val drawX = f.x + sin(timeSec * 1.6f + f.swayPhase) * f.swayAmp
            val drawY = f.y

            if (!sharp) {
                // Фон: мягкое размытое пятнышко
                texDst.set(
                    drawX - f.radius, drawY - f.radius,
                    drawX + f.radius, drawY + f.radius
                )
                paint.alpha = f.alpha
                canvas.drawBitmap(tex, null, texDst, paint)
            } else if (streaks) {
                // Метель: смаз-полоска по направлению движения + яркая голова
                val vx = wind * f.driftFactor
                val vy = f.speedPx
                val tailSec = 0.045f
                linePaint.strokeWidth = f.radius * 1.3f
                linePaint.alpha = (f.alpha * 0.7f).toInt()
                canvas.drawLine(
                    drawX - vx * tailSec, drawY - vy * tailSec,
                    drawX, drawY, linePaint
                )
                headPaint.alpha = f.alpha
                canvas.drawCircle(drawX, drawY, f.radius * 0.85f, headPaint)
            } else {
                // Спокойный / активный: чёткая мелкая снежинка
                headPaint.alpha = f.alpha
                canvas.drawCircle(drawX, drawY, f.radius, headPaint)
            }
        }

        if (isRunning) postInvalidateOnAnimation()
    }
}