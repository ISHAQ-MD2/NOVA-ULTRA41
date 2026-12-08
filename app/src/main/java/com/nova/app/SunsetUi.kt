package com.nova.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.*

/**
 * 3D Frosted Glassmorphism & Holographic Crimson-Sapphire Design System:
 * - Atmospheric 3D Crimson-Ruby + Midnight-Navy depth backdrop
 * - 3D Frosted Glass Pills, Cards, Inputs & Circular Specular Icon Buttons
 * - SunsetOrbView: Fiery 3D Plasma Sphere + Holographic Soundwave Ring + 3D Glass CTA Pill
 * - SunsetNavBar: Floating 3D Glass Capsule with Dual-Ring Glowing Center Mic
 */
object SunsetColors {
    val PEACH_TOP = Color.parseColor("#070D1E")
    val PEACH_MID = Color.parseColor("#1A0A1B")
    val PEACH_BOTTOM = Color.parseColor("#2B0713")
    val CORAL = Color.parseColor("#FF4D6D")
    val PINK = Color.parseColor("#00E5FF")
    val ORANGE = Color.parseColor("#8B5CF6")
    val CYAN = Color.parseColor("#00E5FF")
    val VIOLET = Color.parseColor("#8B5CF6")
    val GLASS_BG = Color.parseColor("#9E0D152C")
    val GLASS_SOFT = Color.parseColor("#4D1E2B4D")
    val GLASS_STROKE = Color.parseColor("#52FFFFFF")
    val TEXT_PRIMARY = Color.parseColor("#F8FAFC")
    val TEXT_SECONDARY = Color.parseColor("#CBD5E1")
    val TEXT_MUTED = Color.parseColor("#94A3B8")
    val GREEN_BG = Color.parseColor("#2E10B981")
    val GREEN_FG = Color.parseColor("#34D399")
    val CORAL_BG = Color.parseColor("#38FF3B5C")
    val BLUE_BG = Color.parseColor("#3338BDF8")
    val BLUE_FG = Color.parseColor("#38BDF8")
    val DIVIDER = Color.parseColor("#24FFFFFF")
    val SLATE_DOT = Color.parseColor("#64748B")
    val RADIO_OFF = Color.parseColor("#94A3B8")

    fun orbColors(ctx: Context): Triple<Int, Int, Int> {
        return when (ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getString("orb_color", "sunset")) {
            "ocean" -> Triple(Color.parseColor("#00E5FF"), Color.parseColor("#8B5CF6"), Color.parseColor("#2563EB"))
            "violet" -> Triple(Color.parseColor("#EC4899"), Color.parseColor("#8B5CF6"), Color.parseColor("#3B82F6"))
            "emerald" -> Triple(Color.parseColor("#10B981"), Color.parseColor("#00E5FF"), Color.parseColor("#047857"))
            else -> Triple(Color.parseColor("#FF2A4B"), Color.parseColor("#FF8A3D"), Color.parseColor("#2563EB"))
        }
    }
}

/**
 * Rich multi-layered atmospheric 3D Crimson-Ruby & Midnight-Sapphire backdrop
 * matching deep glassmorphism lighting depth.
 */
class AtmosphericBackdropDrawable : Drawable() {
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastW = 0
    private var lastH = 0
    private var sBase: Shader? = null
    private var sSapphire: Shader? = null
    private var sCrimsonTop: Shader? = null
    private var sCrimsonBot: Shader? = null
    private var sHoloCenter: Shader? = null

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) return
        lastW = w
        lastH = h
        val fw = w.toFloat()
        val fh = h.toFloat()
        sBase = LinearGradient(
            0f, 0f, fw * 0.85f, fh,
            intArrayOf(
                Color.parseColor("#050915"),
                Color.parseColor("#0D152C"),
                Color.parseColor("#1D0A1A"),
                Color.parseColor("#110715")
            ),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        sSapphire = RadialGradient(
            fw * 0.14f, fh * 0.30f, maxOf(fw, fh) * 0.58f,
            intArrayOf(Color.parseColor("#8C0E3C7A"), Color.parseColor("#331D4ED8"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        sCrimsonTop = RadialGradient(
            fw * 0.88f, fh * 0.16f, maxOf(fw, fh) * 0.55f,
            intArrayOf(Color.parseColor("#B09B111E"), Color.parseColor("#447C0A15"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.50f, 1f),
            Shader.TileMode.CLAMP
        )
        sCrimsonBot = RadialGradient(
            fw * 0.82f, fh * 0.84f, maxOf(fw, fh) * 0.62f,
            intArrayOf(Color.parseColor("#C28A0C1B"), Color.parseColor("#4D5E0812"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        sHoloCenter = RadialGradient(
            fw * 0.5f, fh * 0.94f, fw * 0.65f,
            intArrayOf(Color.parseColor("#443B82F6"), Color.parseColor("#1E8B5CF6"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        if (sBase == null) onBoundsChange(b)
        val fw = b.width().toFloat()
        val fh = b.height().toFloat()
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        basePaint.shader = sBase
        canvas.drawRect(0f, 0f, fw, fh, basePaint)
        bloomPaint.shader = sSapphire
        canvas.drawRect(0f, 0f, fw, fh, bloomPaint)
        bloomPaint.shader = sCrimsonTop
        canvas.drawRect(0f, 0f, fw, fh, bloomPaint)
        bloomPaint.shader = sCrimsonBot
        canvas.drawRect(0f, 0f, fw, fh, bloomPaint)
        bloomPaint.shader = sHoloCenter
        canvas.drawRect(0f, 0f, fw, fh, bloomPaint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { basePaint.alpha = alpha; bloomPaint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { basePaint.colorFilter = colorFilter; bloomPaint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/**
 * Bespoke 3D Frosted Glass Capsule / Oval Drawable with convex top specular sheen,
 * luminous rim catchlight, and soft outer 3D glow.
 */
class Glass3dDrawable(
    private val density: Float,
    private val radiusDp: Float,
    private val primary: Boolean,
    private val oval: Boolean = false,
    private val customBg: Int? = null,
    private val customStroke: Int? = null
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val sheenRect = RectF()
    private var lastW = -1f
    private var lastH = -1f

    private fun buildShaders(w: Float, h: Float) {
        lastW = w; lastH = h
        fillPaint.shader = when {
            customBg != null -> LinearGradient(
                0f, 0f, 0f, h,
                Color.argb(
                    Color.alpha(customBg).coerceAtLeast(140),
                    minOf(255, Color.red(customBg) + 22),
                    minOf(255, Color.green(customBg) + 24),
                    minOf(255, Color.blue(customBg) + 32)
                ),
                customBg,
                Shader.TileMode.CLAMP
            )
            primary -> LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    Color.parseColor("#EBFF2D55"),
                    Color.parseColor("#E0A6133E"),
                    Color.parseColor("#DF28449E")
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            else -> LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.parseColor("#4AFFFFFF"),
                    Color.parseColor("#3B1C2A4C"),
                    Color.parseColor("#7A0A1126")
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        sheenPaint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.54f,
            if (primary) Color.parseColor("#54FFFFFF") else Color.parseColor("#42FFFFFF"),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )

        val topRim = customStroke ?: if (primary) Color.parseColor("#C2FFFFFF") else Color.parseColor("#99FFFFFF")
        val midRim = if (primary) Color.parseColor("#55FFFFFF") else Color.parseColor("#40FFFFFF")
        val botRim = if (primary) Color.parseColor("#90FF4D6D") else Color.parseColor("#6638BDF8")
        strokePaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(topRim, midRim, botRim),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 2f || h <= 2f) return
        if (w != lastW || h != lastH) buildShaders(w, h)

        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        val pad = 1.5f * density
        rect.set(pad, pad, w - pad, h - pad)
        val r = if (oval) minOf(rect.width(), rect.height()) * 0.5f else minOf(radiusDp * density, minOf(rect.width(), rect.height()) * 0.5f)

        // Subtle outer 3D neon catchlight halo
        glowPaint.strokeWidth = 2.6f * density
        glowPaint.color = if (primary) Color.parseColor("#3BFF3B5C") else Color.parseColor("#2438BDF8")
        if (oval) canvas.drawOval(rect, glowPaint) else canvas.drawRoundRect(rect, r, r, glowPaint)

        // Glass body
        if (oval) canvas.drawOval(rect, fillPaint) else canvas.drawRoundRect(rect, r, r, fillPaint)

        // Upper convex 3D specular gloss
        val inset = 2f * density
        sheenRect.set(rect.left + inset, rect.top + inset * 0.5f, rect.right - inset, rect.top + rect.height() * 0.54f)
        if (sheenRect.height() > 2f) {
            val sr = if (oval) sheenRect.height() * 0.5f else maxOf(4f, r - inset)
            canvas.drawRoundRect(sheenRect, sr, sr, sheenPaint)
        }

        // Crisp 3D rim border
        strokePaint.strokeWidth = (if (primary) 1.35f else 1.15f) * density
        if (oval) canvas.drawOval(rect, strokePaint) else canvas.drawRoundRect(rect, r, r, strokePaint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha; sheenPaint.alpha = alpha; strokePaint.alpha = alpha; invalidateSelf()
    }
    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter; invalidateSelf()
    }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

object SunsetUiHelper {
    fun dp(ctx: Context, x: Int): Int = (x * ctx.resources.displayMetrics.density).toInt()

    fun pageBg(): Drawable = AtmosphericBackdropDrawable()

    fun glassCard(
        ctx: Context,
        radiusDp: Int = 22,
        bg: Int = SunsetColors.GLASS_BG,
        stroke: Int = SunsetColors.GLASS_STROKE
    ): Drawable {
        val d = ctx.resources.displayMetrics.density
        return if (bg == SunsetColors.GLASS_BG && stroke == SunsetColors.GLASS_STROKE) {
            Glass3dDrawable(d, radiusDp.toFloat(), primary = false)
        } else {
            val customDarkBg = if (bg == Color.WHITE) SunsetColors.GLASS_BG else bg
            val rim = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.argb(38, 255, 255, 255),
                    customDarkBg,
                    customDarkBg
                )
            ).apply {
                cornerRadius = dp(ctx, radiusDp).toFloat()
                setStroke(maxOf(dp(ctx, 1), (1.2f * d).toInt()), stroke)
            }
            rim
        }
    }

    fun glassInput(ctx: Context, radiusDp: Int = 16): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(Color.parseColor("#8F080F24"))
            setStroke(dp(ctx, 1), Color.parseColor("#5CFFFFFF"))
        }

    fun gradientPill(ctx: Context, radiusDp: Int = 28): Drawable {
        val d = ctx.resources.displayMetrics.density
        val content = Glass3dDrawable(d, radiusDp.toFloat(), primary = true)
        val mask = GradientDrawable().apply {
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#55FFFFFF")), content, mask)
    }

    fun outlinePill(ctx: Context, radiusDp: Int = 28, stroke: Int = SunsetColors.GLASS_STROKE): Drawable {
        val d = ctx.resources.displayMetrics.density
        val content = Glass3dDrawable(
            d, radiusDp.toFloat(), primary = false,
            customStroke = if (stroke == SunsetColors.GLASS_STROKE) null else stroke
        )
        val mask = GradientDrawable().apply {
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#4438BDF8")), content, mask)
    }

    fun badge(ctx: Context, text: String, bgColor: Int, fgColor: Int): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 10.5f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.06f
        setTextColor(fgColor)
        setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4))
        background = GradientDrawable().apply {
            cornerRadius = dp(ctx, 99).toFloat()
            setColor(bgColor)
            setStroke(maxOf(1, dp(ctx, 1)), fgColor.withAlpha(110))
        }
    }

    fun circleIconBtn(ctx: Context, iconName: String, contentDesc: String, onClick: () -> Unit): FrameLayout {
        val d = dp(ctx, 48)
        val density = ctx.resources.displayMetrics.density
        val content = Glass3dDrawable(density, 24f, primary = false, oval = true)
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
        return FrameLayout(ctx).apply {
            minimumWidth = d
            minimumHeight = d
            elevation = dp(ctx, 5).toFloat()
            contentDescription = contentDesc
            background = RippleDrawable(ColorStateList.valueOf(Color.parseColor("#55FFFFFF")), content, mask)
            setPadding(dp(ctx, 11), dp(ctx, 11), dp(ctx, 11), dp(ctx, 11))
            addView(IconView(ctx).apply {
                icon = iconName
                tint = SunsetColors.TEXT_PRIMARY
            }, FrameLayout.LayoutParams(dp(ctx, 21), dp(ctx, 21), Gravity.CENTER))
            setOnClickListener { onClick() }
        }
    }

    /** Glossy 3D circular icon badge used on cards/settings rows */
    fun iconGlassCircle(ctx: Context, iconName: String, iconTint: Int = SunsetColors.TEXT_PRIMARY): FrameLayout {
        val density = ctx.resources.displayMetrics.density
        return FrameLayout(ctx).apply {
            background = LayerDrawable(arrayOf(
                Glass3dDrawable(density, 20f, primary = false, oval = true)
            ))
            addView(IconView(ctx).apply {
                icon = iconName
                tint = iconTint
            }, FrameLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18), Gravity.CENTER))
        }
    }
}

/**
 * Custom 3D Fiery & Holographic Energy Orb:
 * - Audio-reactive radial equalizer wave bars around perimeter
 * - Dual rotating 3D plasma ribbons + volumetric core glow
 * - 200 rotating 3D Fibonacci stardust particles
 * - 3D frosted glass CTA pill in the lower-center of orb
 */
class SunsetOrbView(ctx: Context) : View(ctx) {
    var active = false
        set(value) { field = value; invalidate() }
    var speaking = false
        set(value) { field = value; invalidate() }
    var ctaLabel = "TAP TO START"
        set(value) { field = value; invalidate() }

    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillRect = RectF()
    private val arcRect = RectF()
    private val ribbonPath = Path()
    private val points = ArrayList<FloatArray>(210)
    private var visible = true

    init {
        contentDescription = "NOVA Live Voice Sphere"
        isClickable = true
        isFocusable = true
        val n = 200
        val golden = Math.PI * (3.0 - sqrt(5.0))
        for (i in 0 until n) {
            val y = 1.0 - (i.toDouble() / (n - 1)) * 2.0
            val r = sqrt(maxOf(0.0, 1.0 - y * y))
            val theta = golden * i
            points.add(floatArrayOf((cos(theta) * r).toFloat(), y.toFloat(), (sin(theta) * r).toFloat(), (i % 7) / 6f))
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        visible = visibility == VISIBLE
        if (visible) invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f - 8f * d
        val baseR = minOf(w, h) * 0.35f
        val level = maxOf(Vol.level, Vol.micLevel).coerceIn(0f, 1f)
        val t = (System.currentTimeMillis() % 600_000L) / 1000f
        val breath = 1f + 0.032f * sin(t * 2.4f) + (if (active || speaking) level * 0.14f else 0f)
        val radius = baseR * breath

        val (c1, c2, c3) = SunsetColors.orbColors(context)

        // 1. Deep outer atmospheric 3D halo (Crimson + Sapphire/Cyan aura)
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            cx, cy, radius * 1.62f,
            intArrayOf(
                c1.withAlpha(if (active) 135 else 92),
                c3.withAlpha(if (active) 85 else 50),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, radius * 1.62f, p)
        p.shader = null

        // 2. Holographic radial soundwave bars around orb (inspired by cyber AI holo ring)
        val barCount = 44
        val innerWaveR = radius * 1.08f
        for (i in 0 until barCount) {
            val ang = (i.toFloat() / barCount) * Math.PI * 2.0 + t * 0.35
            val waveSeed = (sin(t * 4.2f + i * 0.85f) * 0.5f + 0.5f)
            val amp = (if (active || speaking) (0.28f + level * 0.9f) else 0.18f) * waveSeed
            val barLen = (4f + amp * 18f) * d
            val x0 = cx + cos(ang).toFloat() * innerWaveR
            val y0 = cy + sin(ang).toFloat() * innerWaveR
            val x1 = cx + cos(ang).toFloat() * (innerWaveR + barLen)
            val y1 = cy + sin(ang).toFloat() * (innerWaveR + barLen)
            ringPaint.strokeWidth = 2.0f * d
            ringPaint.color = if (i % 2 == 0) SunsetColors.CYAN.withAlpha(115) else c1.withAlpha(135)
            c.drawLine(x0, y0, x1, y1, ringPaint)
        }

        // 3. Concentric holographic orbital glass rings
        val orbitR = radius * 1.03f
        arcRect.set(cx - orbitR, cy - orbitR, cx + orbitR, cy + orbitR)
        ringPaint.strokeWidth = 1.6f * d
        ringPaint.color = Color.WHITE.withAlpha(90)
        c.drawCircle(cx, cy, orbitR, ringPaint)
        ringPaint.strokeWidth = 2.8f * d
        ringPaint.color = SunsetColors.CYAN.withAlpha(if (active) 230 else 155)
        c.drawArc(arcRect, (t * 48f) % 360f, 115f, false, ringPaint)
        ringPaint.color = c1.withAlpha(if (active) 240 else 175)
        c.drawArc(arcRect, (-t * 36f + 160f) % 360f, 125f, false, ringPaint)

        // 4. Deep glossy 3D obsidian-crimson sphere body
        p.shader = RadialGradient(
            cx - radius * 0.24f, cy - radius * 0.28f, radius * 1.15f,
            intArrayOf(
                Color.parseColor("#FFE4B8").withAlpha(225),
                c2.withAlpha(235),
                c1.withAlpha(235),
                Color.parseColor("#18040B").withAlpha(245)
            ),
            floatArrayOf(0f, 0.28f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, radius * 0.90f, p)
        p.shader = null

        // 5. Swirling glowing 3D energy plasma ribbons clipped inside sphere
        c.save()
        val clipPath = Path().apply { addCircle(cx, cy, radius * 0.89f, Path.Direction.CW) }
        c.clipPath(clipPath)
        for (rib in 0..2) {
            ribbonPath.reset()
            val yShift = (rib - 1) * radius * 0.26f
            ribbonPath.moveTo(cx - radius, cy + yShift)
            for (step in 0..16) {
                val f = step / 16f
                val px = cx - radius + f * radius * 2f
                val py = cy + yShift + sin(f * 5.2f + t * (2.0f + rib * 0.5f) + rib * 1.9f) * radius * 0.28f
                ribbonPath.lineTo(px, py)
            }
            ringPaint.strokeWidth = (4.5f - rib) * d
            ringPaint.color = if (rib == 0) Color.WHITE.withAlpha(155) else c2.withAlpha(170)
            c.drawPath(ribbonPath, ringPaint)
        }
        // Top-left 3D glass sphere specular reflection crescent
        p.shader = RadialGradient(
            cx - radius * 0.34f, cy - radius * 0.40f, radius * 0.65f,
            intArrayOf(Color.WHITE.withAlpha(140), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx - radius * 0.24f, cy - radius * 0.28f, radius * 0.6f, p)
        p.shader = null
        c.restore()

        // 6. Rotating 3D stardust particle cloud
        val rotY = t * (if (speaking) 1.4f else if (active) 0.95f else 0.45f)
        val rotX = sin(t * 0.5f) * 0.35f
        val cosY = cos(rotY); val sinY = sin(rotY)
        val cosX = cos(rotX); val sinX = sin(rotX)

        for (pt in points) {
            val x0 = pt[0]; val y0 = pt[1]; val z0 = pt[2]
            val x1 = x0 * cosY - z0 * sinY
            val z1 = x0 * sinY + z0 * cosY
            val y2 = y0 * cosX - z1 * sinX
            val z2 = y0 * sinX + z1 * cosX

            val depth = (z2 + 1f) * 0.5f
            val projScale = 1f + depth * 0.16f
            val px = cx + x1 * radius * projScale
            val py = cy + y2 * radius * projScale
            val dotR = (1.3f + depth * 2.1f + (if (speaking) level * 1.2f else 0f)) * d
            p.color = when {
                z2 > 0.35f -> Color.WHITE.withAlpha((155 + 100 * depth).toInt())
                pt[3] > 0.5f -> c2.withAlpha((100 + 135 * depth).toInt())
                else -> SunsetColors.CYAN.withAlpha((90 + 130 * depth).toInt())
            }
            c.drawCircle(px, py, dotR, p)
        }

        // 7. 3D Frosted Glass CTA Pill in the lower-center of orb
        val label = if (speaking) "SPEAKING..." else if (active) "LISTENING..." else ctaLabel
        tp.textSize = 11.5f * d
        tp.typeface = Typeface.DEFAULT_BOLD
        tp.letterSpacing = 0.08f
        val tw = tp.measureText(label)
        val pw = tw + 30 * d
        val ph = 30 * d
        pillRect.set(cx - pw / 2f, cy + radius * 0.62f, cx + pw / 2f, cy + radius * 0.62f + ph)

        pillPaint.shader = LinearGradient(
            pillRect.left, pillRect.top, pillRect.right, pillRect.bottom,
            if (active) intArrayOf(Color.parseColor("#E6FF2E58"), Color.parseColor("#DF28449E"))
            else intArrayOf(Color.parseColor("#66FFFFFF"), Color.parseColor("#CC0F1834")),
            null, Shader.TileMode.CLAMP
        )
        pillPaint.setShadowLayer(10 * d, 0f, 3 * d, Color.argb(95, 0, 0, 0))
        c.drawRoundRect(pillRect, ph / 2f, ph / 2f, pillPaint)
        pillPaint.clearShadowLayer()
        pillPaint.shader = null

        pillPaint.style = Paint.Style.STROKE
        pillPaint.strokeWidth = 1.2f * d
        pillPaint.color = if (active) Color.parseColor("#CCFFFFFF") else Color.parseColor("#99FFFFFF")
        c.drawRoundRect(pillRect, ph / 2f, ph / 2f, pillPaint)
        pillPaint.style = Paint.Style.FILL

        tp.textAlign = Paint.Align.CENTER
        tp.color = Color.WHITE
        val fm = tp.fontMetrics
        c.drawText(label, cx, pillRect.centerY() - (fm.ascent + fm.descent) / 2f, tp)

        if (visible) postInvalidateDelayed(36)
    }
}

/**
 * Floating 3D Frosted Glass Bottom Navigation Capsule with neon cyan-crimson wave crest
 * cradling the raised Dual-Ring 3D Mic button.
 * Tabs: 0 = Home, 1 = Chat, 2 = Settings, 3 = Updates (plus center Mic action).
 */
class SunsetNavBar(ctx: Context) : FrameLayout(ctx) {
    var selectedTab = 0
        set(value) { field = value; refreshSelection() }
    var micActive = false
        set(value) { field = value; refreshMic() }
    var hasUpdatesDot = true
        set(value) { field = value; updatesDot.visibility = if (value) View.VISIBLE else View.GONE }

    var onTabSelected: ((Int) -> Unit)? = null
    var onMicClick: (() -> Unit)? = null

    private val d = ctx.resources.displayMetrics.density
    private val barBg = BarBackgroundView(ctx)
    private val micCircle: FrameLayout
    private val micIconView: IconView
    private val tabViews = ArrayList<LinearLayout>()
    private val tabIcons = ArrayList<IconView>()
    private val tabLabels = ArrayList<TextView>()
    private val updatesDot: View

    init {
        setPadding(dp(12), dp(6), dp(12), dp(8))
        clipChildren = false
        clipToPadding = false

        addView(barBg, LayoutParams(-1, dp(72), Gravity.BOTTOM))

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }

        val tabs = listOf("home" to "Home", "chat" to "Chat")
        val tabsRight = listOf("settings" to "Settings", "bell" to "Updates")

        var dotRef: View? = null
        fun buildTab(idx: Int, iconName: String, title: String, withDot: Boolean = false): LinearLayout {
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumWidth = dp(48)
                minimumHeight = dp(56)
                contentDescription = title
                setPadding(dp(6), dp(6), dp(6), dp(6))
                setOnClickListener { selectedTab = idx; onTabSelected?.invoke(idx) }
            }
            val iconHolder = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(22))
            }
            val iv = IconView(ctx).apply { icon = iconName; tint = SunsetColors.TEXT_SECONDARY }
            iconHolder.addView(iv, LayoutParams(dp(20), dp(20), Gravity.CENTER))
            if (withDot) {
                val dot = View(ctx).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#FF3B5C"))
                        setStroke(dp(1), Color.WHITE)
                    }
                }
                iconHolder.addView(dot, LayoutParams(dp(8), dp(8), Gravity.TOP or Gravity.END))
                dotRef = dot
            }
            val tv = TextView(ctx).apply {
                text = title
                textSize = 11f
                setTextColor(SunsetColors.TEXT_SECONDARY)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            col.addView(iconHolder)
            col.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            tabViews.add(col)
            tabIcons.add(iv)
            tabLabels.add(tv)
            return col
        }

        row.addView(buildTab(0, tabs[0].first, tabs[0].second), LinearLayout.LayoutParams(0, dp(60), 1f))
        row.addView(buildTab(1, tabs[1].first, tabs[1].second), LinearLayout.LayoutParams(0, dp(60), 1f))
        row.addView(View(ctx), LinearLayout.LayoutParams(dp(70), dp(56)))
        row.addView(buildTab(2, tabsRight[0].first, tabsRight[0].second), LinearLayout.LayoutParams(0, dp(60), 1f))
        row.addView(buildTab(3, tabsRight[1].first, tabsRight[1].second, withDot = true), LinearLayout.LayoutParams(0, dp(60), 1f))
        updatesDot = dotRef ?: View(ctx)

        addView(row, LayoutParams(-1, dp(72), Gravity.BOTTOM))

        // Raised Dual-Ring 3D Circular Mic Button
        micIconView = IconView(ctx).apply { icon = "mic"; tint = Color.WHITE }
        micCircle = FrameLayout(ctx).apply {
            contentDescription = "Start or stop NOVA live mic"
            elevation = dp(10).toFloat()
            addView(micIconView, LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener { onMicClick?.invoke() }
        }
        addView(micCircle, LayoutParams(dp(60), dp(60), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(15)
        })

        refreshSelection()
        refreshMic()
    }

    private fun dp(x: Int) = (x * d).toInt()

    private fun refreshSelection() {
        for (i in tabViews.indices) {
            val active = (i == selectedTab)
            tabViews[i].background = if (active) {
                GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.parseColor("#663B82F6"), Color.parseColor("#441D4ED8"))
                ).apply {
                    cornerRadius = dp(22).toFloat()
                    setStroke(dp(1), Color.parseColor("#8838BDF8"))
                }
            } else null
            tabIcons[i].tint = if (active) Color.WHITE else SunsetColors.TEXT_MUTED
            tabLabels[i].setTextColor(if (active) Color.WHITE else SunsetColors.TEXT_MUTED)
            tabLabels[i].typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun refreshMic() {
        val outerRing = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (micActive) intArrayOf(Color.parseColor("#FF2E58"), Color.parseColor("#8B5CF6"), Color.parseColor("#00E5FF"))
            else intArrayOf(Color.parseColor("#5500E5FF"), Color.parseColor("#448B5CF6"), Color.parseColor("#55FF3B5C"))
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(2), if (micActive) Color.parseColor("#CCFFFFFF") else Color.parseColor("#8838BDF8"))
        }
        val innerSphere = Glass3dDrawable(
            d, 30f, primary = micActive, oval = true,
            customBg = if (micActive) null else Color.parseColor("#E6101B38"),
            customStroke = if (micActive) Color.WHITE else Color.parseColor("#AA38BDF8")
        )
        val layered = LayerDrawable(arrayOf(outerRing, innerSphere))
        layered.setLayerInset(1, dp(4), dp(4), dp(4), dp(4))
        micCircle.background = layered
        micIconView.tint = Color.WHITE
    }

    private class BarBackgroundView(ctx: Context) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val path = Path()
        private val curvePath = Path()
        private val rect = RectF()

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val topY = 8 * d
            val r = 30 * d
            rect.set(2 * d, topY, w - 2 * d, h - 2 * d)
            path.reset()
            path.addRoundRect(rect, r, r, Path.Direction.CW)

            // Frosted deep obsidian-sapphire glass body
            fillPaint.style = Paint.Style.FILL
            fillPaint.shader = LinearGradient(
                0f, topY, 0f, h,
                intArrayOf(Color.parseColor("#D8131E3E"), Color.parseColor("#EB080E20")),
                null, Shader.TileMode.CLAMP
            )
            fillPaint.setShadowLayer(12 * d, 0f, 4 * d, Color.argb(120, 0, 0, 0))
            c.drawPath(path, fillPaint)
            fillPaint.clearShadowLayer()
            fillPaint.shader = null

            // Specular glass border
            strokePaint.shader = LinearGradient(
                0f, topY, w, topY,
                intArrayOf(
                    Color.parseColor("#5538BDF8"),
                    Color.parseColor("#88FFFFFF"),
                    Color.parseColor("#66FF4D6D")
                ),
                null, Shader.TileMode.CLAMP
            )
            strokePaint.strokeWidth = 1.2f * d
            c.drawPath(path, strokePaint)
            strokePaint.shader = null

            // Glowing Holographic Arch crest over center Mic
            val cx = w / 2f
            val archSpan = 48 * d
            curvePath.reset()
            curvePath.moveTo(cx - archSpan, topY)
            curvePath.cubicTo(
                cx - archSpan * 0.45f, topY,
                cx - archSpan * 0.38f, 1.5f * d,
                cx, 1.5f * d
            )
            curvePath.cubicTo(
                cx + archSpan * 0.38f, 1.5f * d,
                cx + archSpan * 0.45f, topY,
                cx + archSpan, topY
            )
            strokePaint.shader = LinearGradient(
                cx - archSpan, 0f, cx + archSpan, 0f,
                intArrayOf(Color.parseColor("#00E5FF"), Color.WHITE, Color.parseColor("#FF3B5C")),
                null, Shader.TileMode.CLAMP
            )
            strokePaint.strokeWidth = 2.2f * d
            c.drawPath(curvePath, strokePaint)
            strokePaint.shader = null
        }
    }
}
