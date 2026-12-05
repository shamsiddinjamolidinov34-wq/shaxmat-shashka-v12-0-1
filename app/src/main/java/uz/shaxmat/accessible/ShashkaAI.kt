package uz.shaxmat.accessible

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object ShashkaAI {
    private const val INF = 1_000_000
    private const val TT_EXACT = 0
    private const val TT_LOWER = 1
    private const val TT_UPPER = 2

    private data class TTEntry(val depth: Int, val score: Int, val flag: Int, val bestKey: String?)

    private fun other(side: Char): Char =
        if (side == ShashkaEngine.WHITE) ShashkaEngine.BLACK else ShashkaEngine.WHITE

    private fun seqKey(seq: ShashkaSequence): String {
        val f = seq.steps.first().from
        val t = seq.steps.last().to
        return "${f.r},${f.c}->${t.r},${t.c}:${seq.captures.size}"
    }

    private fun evaluate(engine: ShashkaEngine, b: Array<Array<ShashkaPiece?>>, perspective: Char): Int {
        var ownCount = 0
        var enemyCount = 0
        for (r in 0..7) for (c in 0..7) {
            val p = b[r][c] ?: continue
            if (p.side == perspective) ownCount++ else enemyCount++
        }
        if (ownCount == 0) return -100_000
        if (enemyCount == 0) return 100_000

        val isEndgame = (ownCount + enemyCount) <= 8
        var score = 0

        for (r in 0..7) for (c in 0..7) {
            val p = b[r][c] ?: continue
            val sign = if (p.side == perspective) 1 else -1
            var value = if (p.king) 375 else 100

            if (!p.king) {
                val adv = if (p.side == ShashkaEngine.WHITE) 7 - r else r
                value += adv * 6
                if (adv == 6) value += 34
                if (r in 2..5 && c in 2..5) value += 14
                if (c == 0 || c == 7) value -= 7
                if (!isEndgame) {
                    if (p.side == ShashkaEngine.WHITE && r == 7) value += 16
                    if (p.side == ShashkaEngine.BLACK && r == 0) value += 16
                }
                val backR = if (p.side == ShashkaEngine.WHITE) r + 1 else r - 1
                if (backR in 0..7) {
                    if (c > 0 && b[backR][c - 1]?.side == p.side) value += 8
                    if (c < 7 && b[backR][c + 1]?.side == p.side) value += 8
                }
            } else {
                if (r + c == 7) value += 22
                val dist = abs(3.5 - r) + abs(3.5 - c)
                value += ((7.0 - dist) * 4.0).toInt()
            }
            score += sign * value
        }

        val ownMob = engine.generateTurnSequences(b, perspective).size
        val enemyMob = engine.generateTurnSequences(b, other(perspective)).size
        if (ownMob == 0) return -99_000
        if (enemyMob == 0) return 99_000
        score += (ownMob - enemyMob) * (if (isEndgame) 5 else 3)

        return score
    }

    private fun orderMoves(seqs: List<ShashkaSequence>, ttBest: String?): List<ShashkaSequence> {
        return seqs.sortedByDescending { s ->
            if (seqKey(s) == ttBest) 10_000_000
            else {
                var v = s.captures.size * 1000
                for (st in s.steps) {
                    if (st.promotes) v += 400
                    if (st.to.r in 2..5 && st.to.c in 2..5) v += 20
                }
                v
            }
        }
    }

    private fun alphaBeta(
        engine: ShashkaEngine,
        b: Array<Array<ShashkaPiece?>>,
        side: Char,
        depth: Int,
        alphaIn: Int,
        betaIn: Int,
        perspective: Char,
        ply: Int,
        deadline: Long,
        tt: MutableMap<String, TTEntry>
    ): Pair<Int, Boolean> {
        if (System.currentTimeMillis() > deadline) return evaluate(engine, b, perspective) to true

        val key = engine.positionKey(b, side)
        val entry = tt[key]
        var alpha = alphaIn
        var beta = betaIn
        if (entry != null && entry.depth >= depth) {
            when (entry.flag) {
                TT_EXACT -> return entry.score to false
                TT_LOWER -> alpha = max(alpha, entry.score)
                TT_UPPER -> beta = min(beta, entry.score)
            }
            if (alpha >= beta) return entry.score to false
        }

        val legal = engine.generateTurnSequences(b, side)
        if (legal.isEmpty()) {
            return (if (side == perspective) -100_000 + ply else 100_000 - ply) to false
        }

        val hasCap = legal.first().captures.isNotEmpty()
        if (depth <= 0 && (!hasCap || ply >= 14)) {
            return evaluate(engine, b, perspective) to false
        }

        val nextDepth = if (depth <= 0) 0 else depth - 1
        val maximizing = (side == perspective)
        var bestScore = if (maximizing) -INF else INF
        var bestKey: String? = null
        var flag = if (maximizing) TT_UPPER else TT_LOWER

        for (seq in orderMoves(legal, entry?.bestKey)) {
            val nextBoard = engine.applySequenceOnBoard(b, seq)
            val (score, to) = alphaBeta(engine, nextBoard, other(side), nextDepth, alpha, beta, perspective, ply + 1, deadline, tt)
            if (to) return bestScore to true

            if (maximizing) {
                if (score > bestScore) {
                    bestScore = score
                    bestKey = seqKey(seq)
                }
                if (bestScore > alpha) {
                    alpha = bestScore
                    flag = TT_EXACT
                }
            } else {
                if (score < bestScore) {
                    bestScore = score
                    bestKey = seqKey(seq)
                }
                if (bestScore < beta) {
                    beta = bestScore
                    flag = TT_EXACT
                }
            }
            if (beta <= alpha) {
                flag = if (maximizing) TT_LOWER else TT_UPPER
                break
            }
        }

        if (tt.size > 40_000) tt.clear()
        tt[key] = TTEntry(depth, bestScore, flag, bestKey)
        return bestScore to false
    }

    fun chooseBestMove(engine: ShashkaEngine, side: Char): ShashkaSequence? {
        val boardCopy = engine.cloneBoard()
        val legal = engine.generateTurnSequences(boardCopy, side)
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()

        val deadline = System.currentTimeMillis() + 1800
        val tt = mutableMapOf<String, TTEntry>()
        var bestMove = legal.first()
        var bestKey: String? = null

        for (depth in 1..9) {
            var currentBest: ShashkaSequence? = null
            var currentBestScore = -INF
            var timedOut = false

            for (seq in orderMoves(legal, bestKey)) {
                val nextBoard = engine.applySequenceOnBoard(boardCopy, seq)
                val (score, to) = alphaBeta(engine, nextBoard, other(side), depth - 1, -INF, INF, side, 1, deadline, tt)
                if (to) {
                    timedOut = true
                    break
                }
                if (score > currentBestScore) {
                    currentBestScore = score
                    currentBest = seq
                }
            }
            if (!timedOut && currentBest != null) {
                bestMove = currentBest
                bestKey = seqKey(bestMove)
                if (currentBestScore >= 99_000) break
            } else {
                break
            }
        }
        return bestMove
    }
}
