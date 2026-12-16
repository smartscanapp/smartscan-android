
package com.fpf.smartscan.core.search

import android.util.Log

private const val EPS = 1e-6

// Limitations:
// *  both minDropRatio and the calculated minGapRatio can both be a protective guard from premature cutoffs but can also prevent genuine early cutoffs

fun calculateRelevanceCutoff(
    scores: List<Double>,
    minDropRatio: Double = 0.15,
    gapMultiplier: Double = 2.0,
    gapWindowSize: Int = 5,
    topKGaps: Int = 3
): Double {
    val tag = "calculateRelevanceCutoff"
//    Log.d(tag, scores.mapIndexed { idx, score -> "idx=$idx, score=$score" }.joinToString("\n"))

    if (scores.size <= 1) return scores.firstOrNull() ?: 0.0

    val topScore = scores.first()
    val bottomScore = scores.last()
    val scoreRange = topScore - bottomScore

    if (scoreRange <= EPS) return bottomScore

    val minDrop = topScore * minDropRatio
    val medianIndex = scores.size / 2

    val minGapRatio = (scores
        .asSequence()
        .take(medianIndex + 1)
        .zipWithNext { a, b -> a - b }
        .sortedDescending()
        .take(topKGaps)
        .average() / topScore).coerceIn(0.01, 0.05)

//    Log.d(tag, "minGapRatio=$minGapRatio")

    for (i in 1 until scores.size) {
        val windowStart = maxOf(0, i - 1 - gapWindowSize)
        val averageGap = if (i == 1) 0.0 else (windowStart until i - 1)
            .map { scores[it] - scores[it + 1] }
            .average()

        val previousScore = scores[i - 1]
        val currentScore =  scores[i]
        val adjacentGap = previousScore - currentScore

        if (
            topScore - currentScore >= minDrop &&
            adjacentGap >= averageGap * gapMultiplier &&
            adjacentGap / previousScore >= minGapRatio
        ) {
//            Log.d(tag, "Cutoff at index=${i - 1}, score=${scores[i - 1]}, adjacentGap=$adjacentGap, averageGap=$averageGap")
            return scores[i - 1]
        }
    }

    return bottomScore
}

