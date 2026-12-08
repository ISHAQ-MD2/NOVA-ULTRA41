package com.nova.app

import android.graphics.*
import kotlin.math.*

/**
 * Endless 3D Parallax & Theme-Matched Live Animation Engine for ALL 32 built-in themes
 * (Matrix, Cyber Circuit, Red Alert, Hex Grid, Aurora, Starlight, Nebula, Vortex, Synthwave)
 * plus Custom gallery backgrounds. Never pauses or freezes on a video loop.
 */
class ThemeLiveFx {

    private val redAlertFx = RedAlertFx()
    private val cam = Camera()
    private val mat3d = Matrix()
    private val imgRect = RectF()
    private val bmPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val path = Path()
    private val arcRect = RectF()
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var smoothAx = 0f
    private var smoothAy = 0f
    private var elapsed = 0f

    fun draw(
        c: Canvas,
        th: Theme,
        bmp: Bitmap?,
        W: Float,
        H: Float,
        dt: Float,
        panX: Float = 0f,
        ax: Float = 0f,
        ay: Float = 0f,
        dimOverlayAlpha: Int = 52
    ) {
        if (W <= 0f || H <= 0f) return

        // Red Alert ("h3") uses dedicated anatomical eye blood-tears 3D renderer
        if (th.id == "h3" && bmp != null) {
            redAlertFx.draw(c, bmp, W, H, dt, panX, ax, ay, dimOverlayAlpha.coerceAtMost(36))
            return
        }

        elapsed += dt.coerceIn(0.005f, 0.08f)
        val t = elapsed
        val u = W / 360f
        val minDim = min(W, H)

        // Smooth 3D sensor parallax + subtle floating camera tilt
        val targetAx = ax.coerceIn(-6f, 6f)
        val targetAy = (ay - 4.5f).coerceIn(-6f, 6f)
        smoothAx += (targetAx - smoothAx) * 0.10f
        smoothAy += (targetAy - smoothAy) * 0.10f

        val swayY = sin(t * 0.68f) * 3.0f - smoothAx * 1.1f
        val swayX = cos(t * 0.52f) * 2.2f + smoothAy * 0.9f
        val zoom = 1.072f + 0.013f * sin(t * 0.8f)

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

        // Base wallpaper bitmap (if loaded) or rich deep background
        if (bmp != null && bmp.width > 0 && bmp.height > 0) {
            val bw = bmp.width.toFloat()
            val bh = bmp.height.toFloat()
            val sc = max(W / bw, H / bh)
            val dw = bw * sc
            val dh = bh * sc
            val dx = (W - dw) * 0.5f
            val dy = (H - dh) * 0.42f
            imgRect.set(dx, dy, dx + dw, dy + dh)
            c.drawBitmap(bmp, null, imgRect, bmPaint)
        } else {
            c.drawColor(th.bg)
        }

        val widgetStyle = if (th.custom) -1 else (WallpaperWidgets.byId(th.id)?.style ?: -1)
        val acc = th.accent
        when (widgetStyle) {
            0 -> drawMatrixCyber(c, acc, W, H, u, t)
            1 -> drawCircuitPulses(c, acc, W, H, u, t)
            2 -> drawRadarSweep(c, acc, W, H, minDim, u, t)
            3 -> drawHexEnergyGrid(c, acc, W, H, u, t)
            4 -> drawAuroraWaves(c, acc, W, H, minDim, u, t)
            5 -> drawStarlightCosmos(c, acc, W, H, minDim, u, t)
            6 -> drawNebulaVortex(c, acc, W, H, minDim, u, t)
            7 -> drawRadialWarp(c, acc, W, H, minDim, u, t)
            8 -> drawSynthwaveGrid(c, acc, W, H, minDim, u, t)
            9 -> draw3dPlasmaOrbit(c, acc, W, H, minDim, u, t)
            10 -> draw3dHoloRings(c, acc, W, H, minDim, u, t)
            else -> drawCustomParallaxGlow(c, acc, W, H, minDim, u, t)
        }

        c.restore()

        if (dimOverlayAlpha > 0) {
            fill.color = Color.argb(dimOverlayAlpha.coerceIn(0, 120), 0, 0, 0)
            c.drawRect(0f, 0f, W, H, fill)
        }
        drawAccentVignette(c, acc, W, H, t)
    }

    private fun aCol(alpha: Int, c: Int) =
        Color.argb(alpha.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

    /** Style 0: Matrix Terminal / Neon Lime Code / Mint Terminal */
    private fun drawMatrixCyber(c: Canvas, acc: Int, W: Float, H: Float, u: Float, t: Float) {
        val cols = 16
        val cw = W / cols
        val chars = "01アイウエオカキクケコNOVA<>/{}[]#$*"
        tp.textAlign = Paint.Align.CENTER
        for (i in 0 until cols) {
            val depth = 0.65f + (i % 3) * 0.28f
            val speed = (58f + ((i * 37) % 75)) * u * depth
            val trailLen = 8 + (i % 6)
            val stepY = (12f + (i % 3) * 1.5f) * u
            val headY = ((t * speed + i * 113f * u) % (H + trailLen * stepY)) - 10f * u
            val x = (i + 0.5f) * cw
            tp.textSize = (10f + (i % 3) * 1.8f) * u
            for (k in 0 until trailLen) {
                val py = headY - k * stepY
                if (py < -20f * u || py > H + 20f * u) continue
                val fade = 1f - k.toFloat() / trailLen
                tp.color = if (k == 0) aCol((240 * fade).toInt(), Color.WHITE) else aCol((190 * fade * depth).toInt(), acc)
                val ch = chars[((t * 8f).toInt() + i * 7 + k * 13).mod(chars.length)]
                c.drawText(ch.toString(), x, py, tp)
            }
        }
        // Holographic laser scanline
        val scanY = ((t * 0.22f) % 1f) * H
        glowPaint.shader = LinearGradient(0f, scanY - 38f * u, 0f, scanY + 4f * u, Color.TRANSPARENT, aCol(95, acc), Shader.TileMode.CLAMP)
        c.drawRect(0f, scanY - 38f * u, W, scanY + 4f * u, glowPaint)
        glowPaint.shader = null
    }

    /** Style 1: Cyber Circuit / Golden Circuit / Royal Indigo / Copper Wire */
    private fun drawCircuitPulses(c: Canvas, acc: Int, W: Float, H: Float, u: Float, t: Float) {
        val lanes = 8
        for (i in 0 until lanes) {
            val baseY = H * (0.10f + i * 0.11f)
            val bend1 = W * (0.28f + (i % 3) * 0.08f)
            val bend2 = bend1 + W * 0.16f
            val dy = (if (i % 2 == 0) -1 else 1) * 34f * u
            path.reset()
            path.moveTo(0f, baseY)
            path.lineTo(bend1, baseY)
            path.lineTo(bend2, baseY + dy)
            path.lineTo(W, baseY + dy)

            stroke.strokeWidth = 1.6f * u
            stroke.color = aCol(75, acc)
            c.drawPath(path, stroke)

            // Junction via-nodes
            val nodePulse = 0.55f + 0.45f * sin(t * 3.2f + i * 0.9f)
            fill.color = aCol((165 * nodePulse).toInt(), acc)
            c.drawCircle(bend1, baseY, 3.6f * u, fill)
            c.drawCircle(bend2, baseY + dy, 3.6f * u, fill)

            // Endless data packet racing left<->right along trace
            val p = ((t * (0.22f + (i % 3) * 0.06f) + i * 0.19f) % 1f)
            val px = if (i % 2 == 0) p * W else (1f - p) * W
            val py = when {
                px <= bend1 -> baseY
                px >= bend2 -> baseY + dy
                else -> baseY + dy * ((px - bend1) / (bend2 - bend1))
            }
            fill.color = aCol(110, acc)
            c.drawCircle(px, py, 8.5f * u, fill)
            fill.color = Color.WHITE
            c.drawCircle(px, py, 3.2f * u, fill)
        }
    }

    /** Style 2: Crimson Radar / Emerald Pulse / Electric Cyan */
    private fun drawRadarSweep(c: Canvas, acc: Int, W: Float, H: Float, minDim: Float, u: Float, t: Float) {
        val cx = W * 0.5f
        val cy = H * 0.44f
        val maxR = minDim * 0.62f

        // Expanding sonar rings
        for (k in 0 until 4) {
            val prog = ((t * 0.28f + k * 0.25f) % 1f)
            val r = prog * maxR
            val a = ((1f - prog) * 145f).toInt()
            stroke.strokeWidth = 2.0f * u
            stroke.color = aCol(a, acc)
            c.drawCircle(cx, cy, r, stroke)
        }

        // Rotating sweep wedge
        val angDeg = (t * 68f) % 360f
        c.save()
        c.rotate(angDeg, cx, cy)
        glowPaint.shader = SweepGradient(
            cx, cy,
            intArrayOf(Color.TRANSPARENT, aCol(0, acc), aCol(110, acc)),
            floatArrayOf(0f, 0.72f, 1f)
        )
        c.drawCircle(cx, cy, maxR, glowPaint)
        glowPaint.shader = null
        c.restore()

        // Crosshairs + glowing radar target blips
        stroke.strokeWidth = 1.2f * u
        stroke.color = aCol(65, acc)
        c.drawLine(cx - maxR, cy, cx + maxR, cy, stroke)
        c.drawLine(cx, cy - maxR, cx, cy + maxR, stroke)

        for (b in 0 until 6) {
            val ba = b * 1.047f + 0.4f
            val br = maxR * (0.28f + (b % 3) * 0.22f)
            val bx = cx + cos(ba) * br
            val by = cy + sin(ba) * br
            val angDiff = abs((((Math.toDegrees(ba.toDouble()).toFloat() - angDeg) % 360f) + 540f) % 360f - 180f)
            val glow = (1f - (angDiff / 90f).coerceIn(0f, 1f))
            fill.color = aCol((55 + 200 * glow).toInt(), acc)
            c.drawCircle(bx, by, (3f + 4f * glow) * u, fill)
        }
    }

    /** Style 3: Hex Grid Purple / Cobalt Mesh / Stealth Carbon */
    private fun drawHexEnergyGrid(c: Canvas, acc: Int, W: Float, H: Float, u: Float, t: Float) {
        val r = 34f * u
        val dx = r * 1.5f
        val dy = r * sqrt(3f)
        val cols = (W / dx).toInt() + 2
        val rows = (H / dy).toInt() + 2
        val waveX = W * (0.5f + 0.45f * sin(t * 0.65f))
        val waveY = H * (0.5f + 0.40f * cos(t * 0.48f))

        for (col in -1..cols) {
            for (row in -1..rows) {
                val cx = col * dx
                val cy = row * dy + (if (col and 1 == 1) dy * 0.5f else 0f)
                val dist = hypot((cx - waveX).toDouble(), (cy - waveY).toDouble()).toFloat()
                val energy = (sin(dist * 0.018f / u - t * 3.2f) * 0.5f + 0.5f).pow(2f)
                val a = (28 + energy * 145).toInt()
                path.reset()
                for (k in 0 until 6) {
                    val aRad = (k * 60.0) * Math.PI / 180.0
                    val px = cx + cos(aRad).toFloat() * (r * 0.92f)
                    val py = cy + sin(aRad).toFloat() * (r * 0.92f)
                    if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                stroke.strokeWidth = (1.0f + energy * 1.4f) * u
                stroke.color = aCol(a, acc)
                c.drawPath(path, stroke)
            }
        }
    }

    /** Style 4: Aurora Horizon / Deep Ocean / Plasma Wave / Coral Dusk */
    private fun drawAuroraWaves(c: Canvas, acc: Int, W: Float, H: Float, minDim: Float, u: Float, t: Float) {
        for (band in 0..4) {
            val baseY = H * (0.24f + band * 0.13f)
            path.reset()
            path.moveTo(0f, baseY)
            for (ix in 0..28) {
                val frac = ix / 28f
                val wave1 = sin(frac * 5.5f + t * (0.9f + band * 0.15f) + band * 1.2f)
                val wave2 = cos(frac * 9.0f - t * 0.7f + band)
                val py = baseY + (wave1 * 0.65f + wave2 * 0.35f) * minDim * 0.09f
                path.lineTo(frac * W, py)
            }
            stroke.strokeWidth = (22f - band * 3f) * u
            stroke.color = aCol(44 - band * 5, acc)
            c.drawPath(path, stroke)

            stroke.strokeWidth = 2.2f * u
            stroke.color = aCol(145 - band * 16, Color.WHITE)
            c.drawPath(path, stroke)
        }
        drawFloatingMotes(c, acc, W, H, u, t, 22, upward = true)
    }

    /** Style 5: Midnight Blossom / Arctic Frost / Starlight Void / Rose Quartz / Midnight Crescent */
    private fun drawStarlightCosmos(c: Canvas, acc: Int, W: Float, H: Float, minDim: Float, u: Float, t: Float) {
        for (i in 0 until 44) {
            val sx = ((i * 97 + 19) % 100) / 100f * W
            val sy = ((i * 53 + 31) % 100) / 100f * H
            val twinkle = 0.25f + 0.75f * (sin(t * (1.8f + (i % 5) * 0.5f) + i * 1.7f) * 0.5f + 0.5f)
            val rad = (1.2f + (i % 3) * 0.9f) * u
            fill.color = aCol((210 * twinkle).toInt(), if (i % 3 == 0) Color.WHITE else acc)
            c.drawCircle(sx, sy, rad, fill)
        }
        // Periodic diagonal shooting star
        val shootCycle = (t * 0.28f) % 1f
        if (shootCycle < 0.35f) {
            val sp = shootCycle / 0.35f
            val sx = W * (0.88f - sp * 0.78f)
            val sy = H * (0.12f + sp * 0.36f)
            stroke.strokeWidth = 2.2f * u
            stroke.color = aCol(((1f - sp) * 230).toInt(), Color.WHITE)
            c.drawLine(sx, sy, sx + 48f * u, sy - 22f * u, stroke)
        }
        // Drifting luminous bokeh/blossom motes
        drawFloatingMotes(c, acc, W, H, u, t, 18, upward = false)
        // Subtle pulsing orbital ring
        stroke.strokeWidth = 1.6f * u
        stroke.color = aCol((70 + 50 * sin(t * 1.4f)).toInt(), acc)
        c.drawCircle(W * 0.5f, H * 0.36f, minDim * (0.24f + 0.015f * sin(t * 1.2f)), stroke)
    }

    /** Style 6: Solar Flare / Velvet Nebula / Laser Prism / Lava Core */
    private fun drawNebulaVortex(c: Canvas, acc: Int, W: Float, H: Float, minDim: Float, u: Float, t: Float) {
        val cx = W * 0.5f
        val cy = H * 0.42f
        val pulse = 0.78f + 0.22f * sin(t * 1.9f)
        glowPaint.shader = RadialGradient(
            cx, cy, minDim * 0.46f * pulse,
            intArrayOf(aCol(115, acc), aCol(45, acc), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, minDim * 0.46f * pulse, glowPaint)
        glowPaint.shader = null

        for (k in 0..6) {
            val rr = minDim * (0.14f + k * 0.055f)
            arcRect.set(cx - rr, cy - rr, cx + rr, cy + rr)
            stroke.strokeWidth = (2.8f - k * 0.25f) * u
            stroke.color = aCol(150 - k * 14, acc)
            val dir = if (k % 2 == 0) 1f else -1f
            val startAng = t * (28f + k * 9f) * dir + k * 42f
            c.drawArc(arcRect, startAng, 165f, false, stroke)
        }
        drawFloatingMotes(c, acc, W, H, u, t, 24, upward = true)
    }

    /** Style 7: Violet Vortex / Amber Forge / Glacier Peak */
    private fun drawRadialWarp(c: Canvas, acc: Int, W: Float, H: Float, minDim: Float, u: Float, t: Float) {
        val cx = W * 0.5f
        val cy = H * 0.44f
        for (i in 0 until 24) {
            val ang = (i * 15f + t * 14f) * Math.PI / 180.0
            val lenPulse = 0.72f + 0.28f * sin(t * 2.1f + i * 0.8f)
            val r0 = minDim * 0.07f
            val r1 = minDim * 0.72f * lenPulse
            stroke.strokeWidth = (if (i % 2 == 0) 1.9f else 1.0f) * u
            stroke.color = aCol(if (i % 2 == 0) 115 else 55, acc)
            c.drawLine(
                cx + cos(ang).toFloat() * r0, cy + sin(ang).toFloat() * r0,
                cx + cos(ang).toFloat() * r1, cy + sin(ang).toFloat() * r1,
                stroke
            )
        }
        // Warp particles streaming outward from center
        for (pIdx in 0 until 28) {
            val prog = ((t * 0.35f + pIdx * 0.036f) % 1f)
            val ang = pIdx * 2.399f + t * 0.25f
            val rr = prog * prog * minDim * 0.78f
            val px = cx + cos(ang) * rr
            val py = cy + sin(ang) * rr
            fill.color = aCol((prog * 220).toInt(), if (pIdx % 3 == 0) Color.WHITE else acc)
            c.drawCircle(px, py, (1.2f + prog * 2.4f) * u, fill)
        }
    }

    /** Style 8: Synthwave Grid / Cyber Tokyo */
    private fun drawSynthwaveGrid(c: Canvas, acc: Int, W: Float, H: Float, minDim: Float, u: Float, t: Float) {
        val horizon = H * 0.52f
        val sunR = minDim * 0.22f
        val sunY = horizon - sunR * 0.35f

        // Pulsing retro sun above horizon
        glowPaint.shader = LinearGradient(
            0f, sunY - sunR, 0f, sunY + sunR,
            aCol(165, Color.parseColor("#FFBE0B")), aCol(145, acc),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(W * 0.5f, sunY, sunR, glowPaint)
        glowPaint.shader = null

        // Horizon glow line
        stroke.strokeWidth = 2.6f * u
        stroke.color = aCol(220, acc)
        c.drawLine(0f, horizon, W, horizon, stroke)

        // Perspective receding radial grid lines
        stroke.strokeWidth = 1.3f * u
        for (i in -6..6) {
            stroke.color = aCol(115, acc)
            c.drawLine(W * 0.5f + i * (W * 0.03f), horizon, W * 0.5f + i * (W * 0.16f), H, stroke)
        }

        // Continuously scrolling perspective horizontal floor lines (never stops!)
        val rows = 10
        for (i in 0 until rows) {
            val f = ((t * 0.38f + i.toFloat() / rows) % 1f)
            val y = horizon + f * f * (H - horizon)
            stroke.strokeWidth = (0.9f + f * 1.5f) * u
            stroke.color = aCol((55 + f * 175).toInt(), acc)
            c.drawLine(0f, y, W, y, stroke)
        }
    }

    /** Style 9: 3D Crimson-Sapphire Plasma Orbit over generated 3D wallpaper */
    private fun draw3dPlasmaOrbit(c: Canvas, acc: Int, W: Float, H: Float, minDim: Float, u: Float, t: Float) {
        val cx = W * 0.5f
        val cy = H * 0.42f
        val pulse = 0.72f + 0.28f * sin(t * 2.0f)
        glowPaint.shader = RadialGradient(
            cx, cy, minDim * 0.42f * pulse,
            intArrayOf(aCol(60, acc), aCol(26, Color.parseColor("#2563EB")), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, minDim * 0.42f * pulse, glowPaint)
        glowPaint.shader = null

        val r1 = minDim * 0.29f
        arcRect.set(cx - r1, cy - r1, cx + r1, cy + r1)
        stroke.strokeWidth = 2.0f * u
        stroke.color = aCol(145, Color.WHITE)
        c.drawArc(arcRect, (t * 28f) % 360f, 95f, false, stroke)
        stroke.color = aCol(180, acc)
        c.drawArc(arcRect, (t * 28f + 180f) % 360f, 110f, false, stroke)
        drawFloatingMotes(c, acc, W, H, u, t, 28, upward = true)
    }

    /** Style 10: 3D Cyber Holographic Cyan-Violet Core Rings over generated 3D wallpaper */
    private fun draw3dHoloRings(c: Canvas, acc: Int, W: Float, H: Float, minDim: Float, u: Float, t: Float) {
        val cx = W * 0.5f
        val cy = H * 0.42f
        for (k in 0..2) {
            val rr = minDim * (0.24f + k * 0.065f)
            arcRect.set(cx - rr, cy - rr, cx + rr, cy + rr)
            stroke.strokeWidth = (2.2f - k * 0.4f) * u
            stroke.color = aCol(165 - k * 30, if (k % 2 == 0) acc else Color.parseColor("#8B5CF6"))
            val dir = if (k % 2 == 0) 1f else -1f
            c.drawArc(arcRect, (t * (32f + k * 12f) * dir + k * 55f) % 360f, 145f, false, stroke)
        }
        drawFloatingMotes(c, acc, W, H, u, t, 28, upward = true)
    }

    /** Fallback for Custom gallery photos: subtle 3D shimmer + floating glowing motes */
    private fun drawCustomParallaxGlow(c: Canvas, acc: Int, W: Float, H: Float, minDim: Float, u: Float, t: Float) {
        val pulse = 0.65f + 0.35f * sin(t * 1.6f)
        glowPaint.shader = RadialGradient(
            W * 0.5f, H * 0.42f, minDim * 0.6f,
            intArrayOf(aCol((42 * pulse).toInt(), acc), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(W * 0.5f, H * 0.42f, minDim * 0.6f, glowPaint)
        glowPaint.shader = null
        drawFloatingMotes(c, acc, W, H, u, t, 20, upward = true)
    }

    private fun drawFloatingMotes(c: Canvas, acc: Int, W: Float, H: Float, u: Float, t: Float, count: Int, upward: Boolean) {
        for (i in 0 until count) {
            val speed = 0.09f + (i % 5) * 0.03f
            val prog = ((t * speed + i * 0.137f) % 1f)
            val y = if (upward) H * (1.05f - prog * 1.1f) else H * (-0.05f + prog * 1.1f)
            val baseX = ((i * 73 + 29) % 100) / 100f * W
            val x = baseX + sin(t * 1.3f + i) * 18f * u
            val alpha = (sin(prog * Math.PI).toFloat() * 195f).toInt().coerceIn(0, 220)
            val rad = (1.6f + (i % 3) * 1.1f) * u
            fill.color = aCol(alpha, if (i % 4 == 0) Color.WHITE else acc)
            c.drawCircle(x, y, rad, fill)
        }
    }

    private fun drawAccentVignette(c: Canvas, acc: Int, W: Float, H: Float, t: Float) {
        val pulse = (0.72f + 0.28f * sin(t * 1.8f)).coerceIn(0f, 1f)
        glowPaint.shader = RadialGradient(
            W * 0.5f, H * 0.46f, max(W, H) * 0.75f,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, aCol((105 * pulse).toInt(), acc)),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, W, H, glowPaint)
        glowPaint.shader = null
    }
}
