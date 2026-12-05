package uz.shaxmat.accessible

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.widget.GridLayout

class ShashkaBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : GridLayout(context, attrs, defStyleAttr) {

    var engine: ShashkaEngine? = null
    var flipped: Boolean = false
    var theme: BoardTheme = BoardTheme.CLASSIC
        set(value) {
            field = value
            refreshBoard()
        }

    var selectedSq: SquareCoord? = null
    var legalTargets: List<ShashkaStep> = emptyList()
    var lastMoveFrom: SquareCoord? = null
    var lastMoveTo: SquareCoord? = null
    var onSquareClicked: ((r: Int, c: Int) -> Unit)? = null

    private val cells = Array(8) { arrayOfNulls<ShashkaCellView>(8) }

    init {
        columnCount = 8
        rowCount = 8
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        buildGrid()
    }

    private fun buildGrid() {
        removeAllViews()
        for (vr in 0..7) {
            for (vc in 0..7) {
                val cell = ShashkaCellView(context)
                val params = LayoutParams().apply {
                    width = 0
                    height = 0
                    columnSpec = spec(vc, 1f)
                    rowSpec = spec(vr, 1f)
                }
                cell.layoutParams = params
                cells[vr][vc] = cell
                addView(cell)
            }
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val sqSpec = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        super.onMeasure(sqSpec, sqSpec)
    }

    fun refreshBoard() {
        val eng = engine ?: return
        for (vr in 0..7) {
            for (vc in 0..7) {
                val r = if (flipped) 7 - vr else vr
                val c = if (flipped) 7 - vc else vc
                val cell = cells[vr][vc] ?: continue

                val isDark = ShashkaEngine.isDarkSquare(r, c)
                val piece = eng.board[r][c]
                val sqName = ShashkaEngine.coordsToSquare(r, c)
                val isSelected = selectedSq?.r == r && selectedSq?.c == c
                val targetStep = legalTargets.find { it.to.r == r && it.to.c == c }
                val isTarget = targetStep != null
                val isCapture = targetStep?.captured != null
                val isLast = (lastMoveFrom?.r == r && lastMoveFrom?.c == c) ||
                    (lastMoveTo?.r == r && lastMoveTo?.c == c)

                cell.bind(
                    sqLabel = if (isDark) sqName else "",
                    piece = piece,
                    isDark = isDark,
                    isSelected = isSelected,
                    isTarget = isTarget,
                    isCapture = isCapture,
                    isLast = isLast,
                    theme = theme
                )

                val spokenSq = "${sqName[0]} ${sqName[1]}"
                val desc = buildString {
                    append(spokenSq)
                    append(", ")
                    if (piece == null) {
                        append(if (isDark) "bo'sh qora katak" else "bo'sh oq katak")
                    } else {
                        append(if (piece.side == ShashkaEngine.WHITE) "oq " else "qora ")
                        append(if (piece.king) "damka" else "oddiy dona")
                    }
                    if (isSelected) append(", tanlangan")
                    if (isTarget) append(if (isCapture) ", urish mumkin" else ", yurish mumkin")
                }
                cell.contentDescription = desc
                cell.setOnClickListener { onSquareClicked?.invoke(r, c) }
            }
        }
    }
}

class ShashkaCellView(context: Context) : View(context) {
    private var sqLabel = ""
    private var piece: ShashkaPiece? = null
    private var isDark = false
    private var isSelected = false
    private var isTarget = false
    private var isCapture = false
    private var isLast = false
    private var theme = BoardTheme.CLASSIC

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }

    init {
        isFocusable = true
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun bind(
        sqLabel: String,
        piece: ShashkaPiece?,
        isDark: Boolean,
        isSelected: Boolean,
        isTarget: Boolean,
        isCapture: Boolean,
        isLast: Boolean,
        theme: BoardTheme
    ) {
        this.sqLabel = sqLabel
        this.piece = piece
        this.isDark = isDark
        this.isSelected = isSelected
        this.isTarget = isTarget
        this.isCapture = isCapture
        this.isLast = isLast
        this.theme = theme
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val (lightCol, darkCol, selCol) = when (theme) {
            BoardTheme.CLASSIC -> arrayOf(
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#18181B"),
                Color.parseColor("#10B981")
            )
            BoardTheme.HIGH_CONTRAST_DARK -> arrayOf(
                Color.parseColor("#FEF08A"),
                Color.parseColor("#000000"),
                Color.parseColor("#00FF00")
            )
            BoardTheme.HIGH_CONTRAST_LIGHT -> arrayOf(
                Color.parseColor("#FEF3C7"),
                Color.parseColor("#064E3B"),
                Color.parseColor("#F59E0B")
            )
        }

        bgPaint.color = if (isSelected) selCol else if (isDark) darkCol else lightCol
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        if (isLast && !isSelected) {
            bgPaint.color = Color.argb(90, 250, 204, 21)
            canvas.drawRect(0f, 0f, w, h, bgPaint)
        }

        if (sqLabel.isNotEmpty()) {
            labelPaint.textSize = w * 0.23f
            labelPaint.color = if (isSelected) Color.BLACK else Color.WHITE
            canvas.drawText(sqLabel, w * 0.06f, w * 0.25f, labelPaint)
        }

        piece?.let { p ->
            val cx = w * 0.5f
            val cy = h * 0.54f
            val radius = w * 0.34f
            val isWhite = p.side == ShashkaEngine.WHITE

            fillPaint.color = if (isWhite) Color.WHITE else Color.parseColor("#1F2937")
            canvas.drawCircle(cx, cy, radius, fillPaint)

            strokePaint.color = if (isWhite) Color.BLACK else Color.WHITE
            strokePaint.strokeWidth = (w * 0.055f).coerceAtLeast(2.5f)
            canvas.drawCircle(cx, cy, radius, strokePaint)

            if (p.king) {
                fillPaint.color = Color.parseColor("#FACC15")
                canvas.drawCircle(cx, cy, radius * 0.45f, fillPaint)
                strokePaint.color = Color.BLACK
                strokePaint.strokeWidth = 2f
                canvas.drawCircle(cx, cy, radius * 0.45f, strokePaint)
            }
        }

        if (isTarget) {
            if (isCapture) {
                strokePaint.color = Color.parseColor("#EF4444")
                strokePaint.strokeWidth = w * 0.10f
                canvas.drawCircle(w * 0.5f, h * 0.5f, w * 0.41f, strokePaint)
            } else {
                fillPaint.color = Color.argb(220, 56, 189, 248)
                canvas.drawCircle(w * 0.5f, h * 0.5f, w * 0.18f, fillPaint)
            }
        }
    }
}
