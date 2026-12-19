package tj.durak.game.ui

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.widget.Button
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import tj.durak.game.engine.Card
import tj.durak.game.engine.Rank
import tj.durak.game.engine.Suit

class PlayingCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var card: Card? = null
        set(value) {
            field = value
            invalidate()
        }

    var faceDown: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var isTrumpCard: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var isPlayable: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var isSelectedForConfirm: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var dimWhenUnplayable: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var highContrast: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var fourColorDeck: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val rectF = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rankPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
    }
    private val suitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val patternPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    init {
        minimumWidth = (48 * density).toInt()
        minimumHeight = (68 * density).toInt()
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(
                host: View,
                info: AccessibilityNodeInfoCompat
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (isClickable) {
                    info.className = Button::class.java.name
                }
            }
        })
    }

    private fun suitColor(suit: Suit): Int {
        return if (fourColorDeck || highContrast) {
            when (suit) {
                Suit.SPADES -> Color.parseColor("#111111")
                Suit.HEARTS -> if (highContrast) Color.parseColor("#E5002B") else Color.parseColor("#D32F2F")
                Suit.DIAMONDS -> if (highContrast) Color.parseColor("#0055FF") else Color.parseColor("#0D47A1")
                Suit.CLUBS -> if (highContrast) Color.parseColor("#008A2E") else Color.parseColor("#1B5E20")
            }
        } else {
            if (suit.isRed()) Color.parseColor("#C62828") else Color.parseColor("#151515")
        }
    }

    private fun rankLabel(rank: Rank): String {
        val lang = context.resources.configuration.locales.get(0)?.language?.lowercase() ?: "en"
        val cyrillic = lang == "ru" || lang == "tg"
        return when (rank) {
            Rank.JACK -> if (cyrillic) "В" else "J"
            Rank.QUEEN -> if (cyrillic) "Д" else "Q"
            Rank.KING -> if (cyrillic) "К" else "K"
            Rank.ACE -> if (cyrillic) "Т" else "A"
            else -> rank.shortLabel
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val pad = 3f * density
        val radius = 10f * density
        rectF.set(pad, pad, w - pad, h - pad)

        if (faceDown || card == null) {
            drawCardBack(canvas, radius)
            return
        }

        val c = card!!
        bgPaint.color = when {
            isTrumpCard && dimWhenUnplayable && !isPlayable ->
                if (highContrast) Color.parseColor("#E6D899") else Color.parseColor("#EDE4C2")
            isTrumpCard ->
                if (highContrast) Color.parseColor("#FFF0A6") else Color.parseColor("#FFF7D6")
            dimWhenUnplayable && !isPlayable ->
                if (highContrast) Color.parseColor("#CCCCCC") else Color.parseColor("#E3E6E4")
            else -> Color.WHITE
        }
        canvas.drawRoundRect(rectF, radius, radius, bgPaint)

        when {
            isSelectedForConfirm -> {
                borderPaint.color = Color.parseColor("#FF9100")
                borderPaint.strokeWidth = 4.2f * density
            }
            isPlayable -> {
                borderPaint.color = if (highContrast) Color.parseColor("#FFEA00") else Color.parseColor("#00E676")
                borderPaint.strokeWidth = (if (highContrast) 4.0f else 3.0f) * density
            }
            else -> {
                borderPaint.color = if (highContrast) Color.parseColor("#FFFFFF") else Color.parseColor("#B0BEC5")
                borderPaint.strokeWidth = (if (highContrast) 2.2f else 1.2f) * density
            }
        }
        canvas.drawRoundRect(rectF, radius, radius, borderPaint)

        val color = suitColor(c.suit)
        rankPaint.color = color
        suitPaint.color = color

        val rankText = rankLabel(c.rank)

        val rankSize = (w * (if (highContrast) 0.30f else 0.26f)).coerceIn(13f * density, 28f * density)
        rankPaint.textSize = rankSize

        val leftX = pad + w * 0.10f
        val topY = pad + rankSize * 1.08f
        canvas.drawText(rankText, leftX, topY, rankPaint)

        // Small vector suit pip under top-left rank (never hijacked by OEM emoji font!)
        val smallPipR = rankSize * 0.42f
        drawSuitVector(canvas, c.suit, leftX + smallPipR * 1.05f, topY + smallPipR * 1.45f, smallPipR)

        if (isTrumpCard) {
            // Subtle inner golden accent line + prominent top-right gold star badge
            val innerGold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                this.color = if (highContrast) Color.parseColor("#D48800") else Color.parseColor("#D4AF37")
                strokeWidth = (if (highContrast) 2.4f else 1.8f) * density
            }
            val inset = pad + 3.5f * density
            canvas.drawRoundRect(
                RectF(inset, inset, w - inset, h - inset),
                radius * 0.75f,
                radius * 0.75f,
                innerGold
            )

            val badgeR = (rankSize * 0.56f).coerceIn(8f * density, 16f * density)
            val bx = w - pad - badgeR - w * 0.06f
            val by = pad + badgeR + h * 0.04f
            val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                this.color = if (highContrast) Color.parseColor("#D48800") else Color.parseColor("#D4AF37")
            }
            canvas.drawCircle(bx, by, badgeR, badgeBg)

            val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.parseColor("#111111")
                textSize = badgeR * 1.35f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            val sfm = starPaint.fontMetrics
            canvas.drawText("★", bx, by - (sfm.ascent + sfm.descent) / 2f, starPaint)
        }

        // Large crisp vector center suit pip
        val bigPipR = (w * (if (highContrast) 0.25f else 0.22f)).coerceIn(12f * density, 28f * density)
        drawSuitVector(canvas, c.suit, w / 2f, h * 0.56f, bigPipR)

        rankPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(rankText, w - pad - w * 0.10f, h - pad - rankSize * 0.32f, rankPaint)
        rankPaint.textAlign = Paint.Align.LEFT
    }

    private fun drawSuitVector(canvas: Canvas, suit: Suit, cx: Float, cy: Float, r: Float) {
        val path = Path()
        when (suit) {
            Suit.DIAMONDS -> {
                path.moveTo(cx, cy - r * 1.15f)
                path.lineTo(cx + r * 0.85f, cy)
                path.lineTo(cx, cy + r * 1.15f)
                path.lineTo(cx - r * 0.85f, cy)
                path.close()
                canvas.drawPath(path, suitPaint)
            }
            Suit.HEARTS -> {
                path.moveTo(cx, cy + r * 1.05f)
                path.cubicTo(cx - r * 1.35f, cy + r * 0.15f, cx - r * 1.15f, cy - r * 1.1f, cx, cy - r * 0.35f)
                path.cubicTo(cx + r * 1.15f, cy - r * 1.1f, cx + r * 1.35f, cy + r * 0.15f, cx, cy + r * 1.05f)
                path.close()
                canvas.drawPath(path, suitPaint)
            }
            Suit.SPADES -> {
                path.moveTo(cx, cy - r * 1.1f)
                path.cubicTo(cx + r * 1.25f, cy - r * 0.1f, cx + r * 1.15f, cy + r * 0.85f, cx, cy + r * 0.35f)
                path.cubicTo(cx - r * 1.15f, cy + r * 0.85f, cx - r * 1.25f, cy - r * 0.1f, cx, cy - r * 1.1f)
                path.close()
                canvas.drawPath(path, suitPaint)
                // Stem
                val stem = Path().apply {
                    moveTo(cx, cy + r * 0.15f)
                    lineTo(cx + r * 0.38f, cy + r * 1.05f)
                    lineTo(cx - r * 0.38f, cy + r * 1.05f)
                    close()
                }
                canvas.drawPath(stem, suitPaint)
            }
            Suit.CLUBS -> {
                val lobeR = r * 0.48f
                canvas.drawCircle(cx, cy - r * 0.48f, lobeR, suitPaint)
                canvas.drawCircle(cx - r * 0.50f, cy + r * 0.14f, lobeR, suitPaint)
                canvas.drawCircle(cx + r * 0.50f, cy + r * 0.14f, lobeR, suitPaint)
                canvas.drawCircle(cx, cy + r * 0.02f, lobeR * 0.65f, suitPaint)
                val stem = Path().apply {
                    moveTo(cx, cy + r * 0.10f)
                    lineTo(cx + r * 0.38f, cy + r * 1.05f)
                    lineTo(cx - r * 0.38f, cy + r * 1.05f)
                    close()
                }
                canvas.drawPath(stem, suitPaint)
            }
        }
    }

    private fun drawCardBack(canvas: Canvas, radius: Float) {
        bgPaint.color = if (highContrast) Color.parseColor("#1A237E") else Color.parseColor("#1E3A5F")
        canvas.drawRoundRect(rectF, radius, radius, bgPaint)

        val inner = RectF(
            rectF.left + 5f * density,
            rectF.top + 5f * density,
            rectF.right - 5f * density,
            rectF.bottom - 5f * density
        )
        patternPaint.color = Color.parseColor("#D4AF37")
        canvas.drawRoundRect(inner, radius * 0.6f, radius * 0.6f, patternPaint)

        val cx = rectF.centerX()
        val cy = rectF.centerY()
        val dx = rectF.width() * 0.22f
        val dy = rectF.height() * 0.20f
        val path = Path().apply {
            moveTo(cx, cy - dy)
            lineTo(cx + dx, cy)
            lineTo(cx, cy + dy)
            lineTo(cx - dx, cy)
            close()
        }
        canvas.drawPath(path, patternPaint)

        borderPaint.color = Color.WHITE
        borderPaint.strokeWidth = 1.8f * density
        canvas.drawRoundRect(rectF, radius, radius, borderPaint)
    }
}
