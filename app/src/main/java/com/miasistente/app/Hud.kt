package com.miasistente.app

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.*
import kotlin.random.Random

class GridDrawable(private val step: Float) : Drawable() {
    private val p = Paint().apply {
        color = Color.parseColor("#0A2A31")
        strokeWidth = 1f
        alpha = 90
    }
    override fun draw(c: Canvas) {
        c.drawColor(Color.parseColor("#02080C"))
        var x = 0f
        while (x < bounds.width()) {
            c.drawLine(x, 0f, x, bounds.height().toFloat(), p)
            x += step
        }
        var y = 0f
        while (y < bounds.height()) {
            c.drawLine(0f, y, bounds.width().toFloat(), y, p)
            y += step
        }
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    override fun getOpacity() = PixelFormat.OPAQUE
}

class OrbView(ctx: Context) : View(ctx) {
    // 0 reposo, 1 escuchando, 2 pensando, 3 hablando
    var state = 0
    private var last = 0L
    private var rot = 0f
    private var pulse = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pts = List(260) {
        floatArrayOf(Random.nextFloat() * 6.2832f, sqrt(Random.nextFloat()), Random.nextFloat() * 0.5f + 0.5f)
    }

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val now = System.nanoTime()
        val dt = if (last == 0L) 0f else min((now - last) / 1e9f, 0.1f)
        last = now
        rot += dt * when (state) { 1 -> 50f; 2 -> 140f; 3 -> 40f; else -> 14f }
        pulse += dt * when (state) { 1 -> 4f; 2 -> 7f; 3 -> 5f; else -> 1.6f }
        val amp = if (state == 0) 0.015f else 0.05f
        val base = min(width, height) * 0.26f
        val r = base * (1f + amp * sin(pulse))
        val cx = width / 2f
        val cy = height / 2f
        val cyan = Color.parseColor("#19E3F0")

        // marcas exteriores
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 2f * d
        paint.color = cyan
        for (i in 0 until 72) {
            val a = ((i * 5 + rot * 0.3f) * PI / 180.0).toFloat()
            val big = i % 6 == 0
            val r1 = base * 1.6f
            val r2 = r1 + (if (big) 12f else 6f) * d
            paint.alpha = if (big) 140 else 60
            c.drawLine(cx + r1 * cos(a), cy + r1 * sin(a), cx + r2 * cos(a), cy + r2 * sin(a), paint)
        }

        // resplandor
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, r * 1.5f,
            intArrayOf(Color.argb(120, 25, 227, 240), Color.argb(0, 25, 227, 240)),
            floatArrayOf(0.5f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r * 1.5f, paint)
        paint.shader = null

        // disco oscuro
        paint.color = Color.parseColor("#031418")
        c.drawCircle(cx, cy, r, paint)

        // anillo luminoso
        val sweep = SweepGradient(
            cx, cy,
            intArrayOf(Color.parseColor("#8CFAFF"), Color.parseColor("#0EA9B5"), Color.parseColor("#8CFAFF")),
            null
        )
        val m = Matrix()
        m.setRotate(rot, cx, cy)
        sweep.setLocalMatrix(m)
        paint.shader = sweep
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.26f
        paint.maskFilter = BlurMaskFilter(r * 0.05f, BlurMaskFilter.Blur.NORMAL)
        c.drawCircle(cx, cy, r * 0.85f, paint)
        paint.maskFilter = null
        paint.shader = null

        // centro con partículas
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#02090C")
        c.drawCircle(cx, cy, r * 0.62f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.2f * d
        paint.color = Color.parseColor("#6FE8F0")
        paint.alpha = if (state == 0) 110 else 210
        for (p in pts) {
            val a = p[0] + rot * 0.007f * p[2]
            val dist = p[1] * r * 0.58f
            c.drawPoint(cx + dist * cos(a), cy + dist * sin(a), paint)
        }
        postInvalidateOnAnimation()
    }
}
