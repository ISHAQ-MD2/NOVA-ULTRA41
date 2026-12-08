package com.nova.app

import android.graphics.*
import kotlin.math.*

/**
 * Endless 3D Parallax & Crimson Eye Blood-Tears Renderer for the Red Alert ("h3") theme.
 * Renders continuous seamless blood streaming from both eyes with 3D perspective tilt,
 * breathing depth zoom, pulsing crimson eye glow, and free-falling blood droplets.
 */
class RedAlertFx {

    private data class TearStream(
        val x0: Float, val y0: Float,
        val x1: Float, val y1: Float,
        val x2: Float, val y2: Float,
        val x3: Float, val y3: Float,
        val baseWidth: Float,
        val speed: Float,
        val drops: Int,
        val phase: Float
    )

    private val streams = listOf(
        // Left eye: inner duct, mid lower lid, outer corner
        TearStream(0.244f, 0.388f, 0.258f, 0.458f, 0.275f, 0.550f, 0.292f, 0.670f, 3.6f, 0.145f, 4, 0.05f),
        TearStream(0.205f, 0.394f, 0.204f, 0.478f, 0.194f, 0.600f, 0.185f, 0.750f, 4.4f, 0.125f, 4, 0.38f),
        TearStream(0.168f, 0.387f, 0.158f, 0.472f, 0.148f, 0.585f, 0.142f, 0.705f, 2.7f, 0.115f, 3, 0.71f),

        // Right eye: inner duct (nose track), mid lower lid (cheek track), outer corner
        TearStream(0.564f, 0.313f, 0.578f, 0.415f, 0.596f, 0.525f, 0.608f, 0.640f, 4.2f, 0.135f, 4, 0.19f),
        TearStream(0.615f, 0.319f, 0.620f, 0.430f, 0.627f, 0.560f, 0.634f, 0.720f, 4.6f, 0.150f, 4, 0.54f),
        TearStream(0.664f, 0.308f, 0.676f, 0.415f, 0.684f, 0.545f, 0.688f, 0.680f, 2.8f, 0.118f, 3, 0.82f)
    )

    private data class FallDrip(val nx: Float, val nyStart: Float, val speed: Float, val phase: Float, val radius: Float)
    private val fallDrips = listOf(
        FallDrip(0.185f, 0.745f, 0.34f, 0.10f, 3.2f),
        FallDrip(0.292f, 0.665f, 0.38f, 0.47f, 2.8f),
        FallDrip(0.608f, 0.635f, 0.36f, 0.73f, 3.1f),
        FallDrip(0.634f, 0.715f, 0.40f, 0.28f, 3.5f),
        FallDrip(0.142f, 0.700f, 0.31f, 0.86f, 2.4f),
        FallDrip(0.688f, 0.675f, 0.33f, 0.61f, 2.5f)
    )

    private val cam = Camera()
    private val mat3d = Matrix()
    private val imgRect = RectF()
    private val bmPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trailDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val trailBright = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var smoothAx = 0f
    private var smoothAy = 0f
    private var elapsed = 0f

    private var lastW = -1
    private var lastH = -1
    private var vigShader: RadialGradient? = null

    fun draw(
        c: Canvas,
        bmp: Bitmap,
        W: Float,
        H: Float,
        dt: Float,
        panX: Float = 0f,
        ax: Float = 0f,
        ay: Float = 0f,
        dimOverlayAlpha: Int = 0
    ) {
        if (W <= 0f || H <= 0f || bmp.width <= 0 || bmp.height <= 0) return
        elapsed += dt.coerceIn(0.005f, 0.08f)

        // Smooth accelerometer tilt so 3D parallax glides smoothly
        val targetAx = ax.coerceIn(-6f, 6f)
        val targetAy = (ay - 4.5f).coerceIn(-6f, 6f)
        smoothAx += (targetAx - smoothAx) * 0.10f
        smoothAy += (targetAy - smoothAy) * 0.10f

        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val sc = max(W / bw, H / bh)
        val dw = bw * sc
        val dh = bh * sc
        val dx = (W - dw) * 0.5f
        val dy = (H - dh) * 0.36f
        imgRect.set(dx, dy, dx + dw, dy + dh)

        val u = W / 360f
        val t = elapsed

        // Subtle continuous 3D camera motion (sensor tilt + organic living sway + breathing depth)
        val swayY = sin(t * 0.72f) * 3.2f - smoothAx * 1.15f
        val swayX = cos(t * 0.55f) * 2.4f + smoothAy * 0.95f
        val zoom = 1.075f + 0.014f * sin(t * 0.85f)

        cam.save()
        cam.setLocation(0f, 0f, -22f)
        cam.rotateX(swayX)
        cam.rotateY(swayY)
        cam.getMatrix(mat3d)
        cam.restore()
        mat3d.preScale(zoom, zoom)
        mat3d.preTranslate(-W * 0.5f, -H * 0.5f)
        mat3d.postTranslate(W * 0.5f + panX * 0.45f, H * 0.5f)

        c.save()
        c.concat(mat3d)

        // 1) Base character artwork
        c.drawBitmap(bmp, null, imgRect, bmPaint)

        // 2) Pulsing crimson aura around left & right eyes (edges glow menacingly, centers stay crisp)
        val eyePulse = 0.65f + 0.35f * sin(t * 2.6f)
        drawEyeCrimsonGlow(c, mapX(0.205f), mapY(0.374f), dw * 0.105f, eyePulse)
        drawEyeCrimsonGlow(c, mapX(0.615f), mapY(0.296f), dw * 0.118f, 0.65f + 0.35f * sin(t * 2.6f + 0.4f))

        // 3) Endless blood tear streams overflowing from both eyes
        for (s in streams) {
            drawTearStream(c, s, u, t)
        }

        // 4) Free-falling blood droplets from cheek / hand / jaw trails
        for (d in fallDrips) {
            drawFallingDrip(c, d, u, t)
        }

        c.restore()

        // 5) Optional dim/blur overlay & pulsing crimson Red Alert edge vignette
        if (dimOverlayAlpha > 0) {
            fill.color = Color.argb(dimOverlayAlpha.coerceIn(0, 140), 10, 0, 2)
            c.drawRect(0f, 0f, W, H, fill)
        }
        drawVignette(c, W.toInt(), H.toInt(), t)
    }

    private fun mapX(nx: Float) = imgRect.left + nx * imgRect.width()
    private fun mapY(ny: Float) = imgRect.top + ny * imgRect.height()

    private fun bezX(s: TearStream, p: Float): Float {
        val m = 1f - p
        val x = m * m * m * s.x0 + 3f * m * m * p * s.x1 + 3f * m * p * p * s.x2 + p * p * p * s.x3
        return mapX(x)
    }

    private fun bezY(s: TearStream, p: Float): Float {
        val m = 1f - p
        val y = m * m * m * s.y0 + 3f * m * m * p * s.y1 + 3f * m * p * p * s.y2 + p * p * p * s.y3
        return mapY(y)
    }

    private fun drawEyeCrimsonGlow(c: Canvas, cx: Float, cy: Float, rad: Float, pulse: Float) {
        glowPaint.shader = RadialGradient(
            cx, cy, rad,
            intArrayOf(
                Color.argb((42 * pulse).toInt(), 255, 25, 45),
                Color.argb((95 * pulse).toInt(), 210, 0, 24),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.20f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, rad, glowPaint)
        glowPaint.shader = null
    }

    private fun drawTearStream(c: Canvas, s: TearStream, u: Float, t: Float) {
        val sx0 = mapX(s.x0); val sy0 = mapY(s.y0)
        val sx1 = mapX(s.x1); val sy1 = mapY(s.y1)
        val sx2 = mapX(s.x2); val sy2 = mapY(s.y2)
        val sx3 = mapX(s.x3); val sy3 = mapY(s.y3)

        // Persistent wet crimson tear path along cheek
        path.reset()
        path.moveTo(sx0, sy0)
        path.cubicTo(sx1, sy1, sx2, sy2, sx3, sy3)

        val shimmer = 0.85f + 0.15f * sin(t * 3.1f + s.phase * 6.28f)
        trailDark.strokeWidth = s.baseWidth * u * 1.15f
        trailDark.color = Color.argb((175 * shimmer).toInt(), 68, 0, 8)
        c.drawPath(path, trailDark)

        trailBright.strokeWidth = s.baseWidth * u * 0.58f
        trailBright.color = Color.argb((185 * shimmer).toInt(), 188, 6, 28)
        c.drawPath(path, trailBright)

        // Swelling blood pool right at lower eyelid edge before tear drops
        val wellWave = 0.5f + 0.5f * sin((t * s.speed * s.drops + s.phase) * 6.283f)
        val poolR = s.baseWidth * u * (0.58f + 0.36f * wellWave)
        fill.color = Color.argb(225, 165, 2, 20)
        c.drawCircle(sx0, sy0, poolR, fill)
        fill.color = Color.argb(175, 255, 65, 80)
        c.drawCircle(sx0 - poolR * 0.22f, sy0 + poolR * 0.12f, poolR * 0.35f, fill)

        // Staggered rolling blood teardrops sliding endlessly down the stream
        val count = s.drops.coerceAtLeast(1)
        for (k in 0 until count) {
            val raw = ((t * s.speed + s.phase + k.toFloat() / count) % 1f + 1f) % 1f
            // Tear pauses/swells briefly at eyelid (0..0.14), then accelerates down cheek
            val prog = if (raw < 0.14f) {
                (raw / 0.14f) * 0.04f
            } else {
                val g = (raw - 0.14f) / 0.86f
                0.04f + 0.96f * (g * g * (0.45f + 0.55f * g))
            }

            val cx = bezX(s, prog)
            val cy = bezY(s, prog)
            val tailP = (prog - 0.075f).coerceAtLeast(0f)
            val tx = bezX(s, tailP)
            val ty = bezY(s, tailP)

            val fadeEdge = when {
                raw < 0.06f -> raw / 0.06f
                raw > 0.88f -> (1f - raw) / 0.12f
                else -> 1f
            }.coerceIn(0f, 1f)

            val dropR = s.baseWidth * u * (0.65f + 0.42f * sin(raw * Math.PI).toFloat())
            val alpha = (242 * fadeEdge).toInt()
            if (alpha <= 8) continue

            // Glossy crimson tail connecting droplet back up stream
            trailBright.strokeWidth = dropR * 0.95f
            trailBright.color = Color.argb((alpha * 0.85f).toInt(), 155, 0, 18)
            c.drawLine(tx, ty, cx, cy, trailBright)

            // Outer dark blood rim
            fill.color = Color.argb(alpha, 85, 0, 10)
            c.drawCircle(cx, cy, dropR * 1.12f, fill)

            // Rich liquid red center
            fill.color = Color.argb(alpha, 218, 10, 34)
            c.drawCircle(cx, cy, dropR * 0.88f, fill)

            // Wet liquid highlight bead
            fill.color = Color.argb((alpha * 0.72f).toInt(), 255, 190, 195)
            c.drawCircle(cx - dropR * 0.25f, cy - dropR * 0.22f, dropR * 0.28f, fill)
        }
    }

    private fun drawFallingDrip(c: Canvas, d: FallDrip, u: Float, t: Float) {
        val raw = ((t * d.speed + d.phase) % 1f + 1f) % 1f
        val sx = mapX(d.nx)
        val startY = mapY(d.nyStart)
        val endY = imgRect.bottom + 24f * u
        val span = (endY - startY).coerceAtLeast(60f * u)

        // Gravity acceleration downward
        val grav = raw * raw
        val cy = startY + grav * span
        val tailLen = (8f + 28f * grav) * u
        val alpha = (230 * (1f - (raw - 0.82f).coerceAtLeast(0f) / 0.18f)).toInt().coerceIn(0, 230)
        if (alpha <= 6) return

        val r = d.radius * u * (0.85f + 0.25f * sin(raw * 3.14f))
        trailDark.strokeWidth = r * 1.15f
        trailDark.color = Color.argb((alpha * 0.75f).toInt(), 120, 0, 14)
        c.drawLine(sx, cy - tailLen, sx, cy, trailDark)

        fill.color = Color.argb(alpha, 208, 8, 30)
        c.drawOval(sx - r * 0.88f, cy - r * 1.2f, sx + r * 0.88f, cy + r * 1.25f, fill)

        fill.color = Color.argb((alpha * 0.65f).toInt(), 255, 185, 190)
        c.drawCircle(sx - r * 0.22f, cy - r * 0.25f, r * 0.28f, fill)
    }

    private fun drawVignette(c: Canvas, w: Int, h: Int, t: Float) {
        if (w <= 0 || h <= 0) return
        if (w != lastW || h != lastH || vigShader == null) {
            lastW = w; lastH = h
            val rad = max(w, h) * 0.72f
            vigShader = RadialGradient(
                w * 0.5f, h * 0.45f, rad,
                intArrayOf(Color.TRANSPARENT, Color.argb(30, 80, 0, 8), Color.argb(145, 95, 0, 12)),
                floatArrayOf(0.50f, 0.80f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        val pulse = (0.72f + 0.28f * sin(t * 2.2f)).coerceIn(0f, 1f)
        vigPaint.shader = vigShader
        vigPaint.alpha = (255 * pulse).toInt()
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vigPaint)
    }
}
