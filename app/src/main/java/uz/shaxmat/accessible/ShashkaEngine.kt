package uz.shaxmat.accessible

data class ShashkaPiece(val side: Char, val king: Boolean = false)

data class ShashkaStep(
    val from: SquareCoord,
    val to: SquareCoord,
    val captured: SquareCoord? = null,
    val promotes: Boolean = false
)

data class ShashkaSequence(
    val steps: List<ShashkaStep>,
    val captures: List<SquareCoord>
)

class ShashkaEngine {
    companion object {
        const val WHITE = 'w'
        const val BLACK = 'b'
        private val DIAGONALS = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)

        fun isDarkSquare(r: Int, c: Int): Boolean = (r + c) % 2 == 1

        fun coordsToSquare(r: Int, c: Int): String {
            if (r !in 0..7 || c !in 0..7) return ""
            return "${'A' + c}${8 - r}"
        }

        fun squareToCoords(sq: String): SquareCoord? {
            if (sq.length != 2) return null
            val c = sq[0].lowercaseChar() - 'a'
            val r = 8 - (sq[1] - '0')
            if (c !in 0..7 || r !in 0..7) return null
            return SquareCoord(r, c)
        }
    }

    val board: Array<Array<ShashkaPiece?>> = Array(8) { arrayOfNulls<ShashkaPiece>(8) }
    var turn: Char = WHITE
    var quietHalfmoves = 0
    private val positionCounts = mutableMapOf<String, Int>()

    init {
        reset()
    }

    fun reset() {
        for (r in 0..7) for (c in 0..7) board[r][c] = null
        for (r in 0..2) for (c in 0..7) if (isDarkSquare(r, c)) board[r][c] = ShashkaPiece(BLACK, false)
        for (r in 5..7) for (c in 0..7) if (isDarkSquare(r, c)) board[r][c] = ShashkaPiece(WHITE, false)
        turn = WHITE
        quietHalfmoves = 0
        positionCounts.clear()
        recordPosition()
    }

    fun cloneBoard(): Array<Array<ShashkaPiece?>> =
        Array(8) { r -> Array(8) { c -> board[r][c]?.copy() } }

    fun positionKey(b: Array<Array<ShashkaPiece?>> = board, side: Char = turn): String {
        val sb = StringBuilder()
        sb.append(side).append(':')
        for (r in 0..7) for (c in 0..7) {
            val p = b[r][c]
            sb.append(
                when {
                    p == null -> '.'
                    p.side == WHITE && p.king -> 'W'
                    p.side == WHITE -> 'w'
                    p.king -> 'B'
                    else -> 'b'
                }
            )
        }
        return sb.toString()
    }

    private fun recordPosition() {
        val k = positionKey()
        positionCounts[k] = (positionCounts[k] ?: 0) + 1
    }

    private fun promotionRow(side: Char): Int = if (side == WHITE) 0 else 7

    fun getCaptureSteps(b: Array<Array<ShashkaPiece?>>, row: Int, col: Int, capturedSet: Set<Int>): List<ShashkaStep> {
        val piece = b[row][col] ?: return emptyList()
        val from = SquareCoord(row, col)
        val result = mutableListOf<ShashkaStep>()

        if (!piece.king) {
            for ((dr, dc) in DIAGONALS) {
                val er = row + dr; val ec = col + dc
                val lr = row + 2 * dr; val lc = col + 2 * dc
                if (er !in 0..7 || ec !in 0..7 || lr !in 0..7 || lc !in 0..7) continue
                val enemy = b[er][ec]
                if (enemy != null && enemy.side != piece.side && !capturedSet.contains(er * 8 + ec) && b[lr][lc] == null) {
                    result.add(ShashkaStep(from, SquareCoord(lr, lc), SquareCoord(er, ec), lr == promotionRow(piece.side)))
                }
            }
            return result
        }

        for ((dr, dc) in DIAGONALS) {
            var r = row + dr; var c = col + dc
            var enemy: SquareCoord? = null
            while (r in 0..7 && c in 0..7) {
                val occ = b[r][c]
                if (occ != null) {
                    if (occ.side == piece.side || capturedSet.contains(r * 8 + c) || enemy != null) break
                    enemy = SquareCoord(r, c)
                } else if (enemy != null) {
                    result.add(ShashkaStep(from, SquareCoord(r, c), enemy, false))
                }
                r += dr; c += dc
            }
        }
        return result
    }

    private fun getSimpleSteps(b: Array<Array<ShashkaPiece?>>, row: Int, col: Int): List<ShashkaStep> {
        val piece = b[row][col] ?: return emptyList()
        val from = SquareCoord(row, col)
        val result = mutableListOf<ShashkaStep>()

        if (!piece.king) {
            val dr = if (piece.side == WHITE) -1 else 1
            for (dc in intArrayOf(-1, 1)) {
                val nr = row + dr; val nc = col + dc
                if (nr in 0..7 && nc in 0..7 && b[nr][nc] == null) {
                    result.add(ShashkaStep(from, SquareCoord(nr, nc), null, nr == promotionRow(piece.side)))
                }
            }
            return result
        }

        for ((dr, dc) in DIAGONALS) {
            var r = row + dr; var c = col + dc
            while (r in 0..7 && c in 0..7 && b[r][c] == null) {
                result.add(ShashkaStep(from, SquareCoord(r, c), null, false))
                r += dr; c += dc
            }
        }
        return result
    }

    private fun expandCaptures(
        b: Array<Array<ShashkaPiece?>>,
        row: Int,
        col: Int,
        capturedSet: Set<Int>,
        stepsSoFar: List<ShashkaStep>,
        capturesSoFar: List<SquareCoord>
    ): List<ShashkaSequence> {
        val nextSteps = getCaptureSteps(b, row, col, capturedSet)
        if (nextSteps.isEmpty()) {
            return if (stepsSoFar.isEmpty()) emptyList() else listOf(ShashkaSequence(stepsSoFar, capturesSoFar))
        }
        val out = mutableListOf<ShashkaSequence>()
        for (step in nextSteps) {
            val nb = Array(8) { r -> Array(8) { c -> b[r][c]?.copy() } }
            val moving = nb[step.from.r][step.from.c]!!
            nb[step.from.r][step.from.c] = null
            nb[step.to.r][step.to.c] = moving.copy(king = moving.king || step.promotes)
            val newSet = capturedSet + (step.captured!!.r * 8 + step.captured.c)
            val newCaps = capturesSoFar + step.captured
            out.addAll(expandCaptures(nb, step.to.r, step.to.c, newSet, stepsSoFar + step, newCaps))
        }
        return out
    }

    fun generateTurnSequences(b: Array<Array<ShashkaPiece?>> = board, side: Char = turn): List<ShashkaSequence> {
        val captures = mutableListOf<ShashkaSequence>()
        val simples = mutableListOf<ShashkaSequence>()

        for (r in 0..7) for (c in 0..7) {
            val p = b[r][c] ?: continue
            if (p.side != side) continue
            captures.addAll(expandCaptures(b, r, c, emptySet(), emptyList(), emptyList()))
        }
        if (captures.isNotEmpty()) return captures

        for (r in 0..7) for (c in 0..7) {
            val p = b[r][c] ?: continue
            if (p.side != side) continue
            for (step in getSimpleSteps(b, r, c)) {
                simples.add(ShashkaSequence(listOf(step), emptyList()))
            }
        }
        return simples
    }

    fun applySequenceOnBoard(b: Array<Array<ShashkaPiece?>>, seq: ShashkaSequence): Array<Array<ShashkaPiece?>> {
        val nb = Array(8) { r -> Array(8) { c -> b[r][c]?.copy() } }
        for (step in seq.steps) {
            val p = nb[step.from.r][step.from.c] ?: continue
            nb[step.from.r][step.from.c] = null
            nb[step.to.r][step.to.c] = p.copy(king = p.king || step.promotes)
        }
        for (cap in seq.captures) {
            nb[cap.r][cap.c] = null
        }
        return nb
    }

    fun hasForcedCapture(side: Char = turn): Boolean =
        generateTurnSequences(board, side).any { it.captures.isNotEmpty() }

    fun applyStepOnMainBoard(step: ShashkaStep) {
        val p = board[step.from.r][step.from.c] ?: return
        board[step.from.r][step.from.c] = null
        board[step.to.r][step.to.c] = p.copy(king = p.king || step.promotes)
    }

    fun finishTurn(capturedList: List<SquareCoord>, wasMan: Boolean) {
        for (c in capturedList) board[c.r][c.c] = null
        quietHalfmoves = if (capturedList.isNotEmpty() || wasMan) 0 else quietHalfmoves + 1
        turn = if (turn == WHITE) BLACK else WHITE
        recordPosition()
    }

    fun getGameResult(): String? {
        val legal = generateTurnSequences(board, turn)
        if (legal.isEmpty()) {
            return if (turn == WHITE) "black_win" else "white_win"
        }
        if ((positionCounts[positionKey()] ?: 0) >= 3 || quietHalfmoves >= 80) {
            return "draw"
        }
        return null
    }
}
