package com.example.yandexmusicscreensaver

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * v.39: звёздное небо — 120 звёзд разной яркости и медленное слабое мерцание.
 * Рисуется дёшево: три пачки точек за один вызов каждая + 14 отдельных звёзд.
 */
class StarFieldView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class BrightStar(
        val x: Float,
        val y: Float,
        val radius: Float,
        val baseAlpha: Int,
        val phase: Float,
        val speed: Float,
        val tint: Int
    )

    private var dimPoints = FloatArray(0)
    private var midPoints = FloatArray(0)
    private var highPoints = FloatArray(0)
    private val brightStars = ArrayList<BrightStar>()

    private var dimWidth = 1f
    private var midWidth = 2f
    private var highWidth = 3f

    private val density = resources.displayMetrics.density

    private val pointsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var running = false
    private var starsBuilt = false

    fun start() {
        if (width > 0 && height > 0 && !starsBuilt) buildStars(width, height)
        running = true
        visibility = VISIBLE
        invalidate()
    }

    fun stop() {
        running = false
        visibility = GONE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        buildStars(w, h)
    }

    private fun buildStars(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val rnd = Random(w * 31 + h)

        dimWidth = 1.0f * density
        midWidth = 1.6f * density
        highWidth = 2.4f * density

        fun makePoints(count: Int): FloatArray {
            val arr = FloatArray(count * 2)
            for (i in 0 until count) {
                arr[i * 2] = rnd.nextFloat() * w
                arr[i * 2 + 1] = rnd.nextFloat() * h
            }
            return arr
        }

        // 62 + 32 + 12 = 106 дальних, плюс 14 мерцающих = 120 звёзд
        dimPoints = makePoints(62)
        midPoints = makePoints(32)
        highPoints = makePoints(12)

        brightStars.clear()
        val tints = intArrayOf(
            Color.WHITE,
            Color.parseColor("#D8E6FF"),
            Color.parseColor("#FFF3D0")
        )
        repeat(14) {
            brightStars.add(
                BrightStar(
                    x = rnd.nextFloat() * w,
                    y = rnd.nextFloat() * h,
                    radius = (1.3f + rnd.nextFloat() * 1.1f) * density,
                    baseAlpha = 180 + rnd.nextInt(70),
                    phase = rnd.nextFloat(),
                    speed = 0.035f + rnd.nextFloat() * 0.045f,
                    tint = tints[rnd.nextInt(tints.size)]
                )
            )
        }

        starsBuilt = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!starsBuilt) buildStars(width, height)
        if (!starsBuilt) return

        val t = (System.currentTimeMillis() % 3_600_000L) / 1000f

        pointsPaint.alpha = 80
        pointsPaint.strokeWidth = dimWidth
        canvas.drawPoints(dimPoints, pointsPaint)

        pointsPaint.alpha = 140
        pointsPaint.strokeWidth = midWidth
        canvas.drawPoints(midPoints, pointsPaint)

        pointsPaint.alpha = 210
        pointsPaint.strokeWidth = highWidth
        canvas.drawPoints(highPoints, pointsPaint)

        for (s in brightStars) {
            val wave = sin(2f * PI.toFloat() * (t * s.speed + s.phase))
            val alpha = (s.baseAlpha * (0.72f + 0.28f * wave)).toInt().coerceIn(0, 255)

            glowPaint.color = s.tint
            glowPaint.alpha = (alpha * 0.10f).toInt().coerceIn(0, 60)
            canvas.drawCircle(s.x, s.y, s.radius * 3.2f, glowPaint)

            starPaint.color = s.tint
            starPaint.alpha = alpha
            canvas.drawCircle(s.x, s.y, s.radius, starPaint)
        }

        if (running) postInvalidateDelayed(40L)
    }
}
