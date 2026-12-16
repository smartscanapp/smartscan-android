
package com.fpf.smartscan.core.search

import android.util.Log

private const val EPS = 1e-6

fun calculateRelevanceCutoff(
    scores: List<Double>,
    minDropRatio: Double = 0.2,
    gapMultiplier: Double = 2.0,
    gapWindowSize: Int = 3
): Double {
    val tag = "calculateRelevanceCutoff"
//    Log.d(tag, scores.mapIndexed { idx, score -> "idx=$idx, score=$score" }.joinToString("\n"))

    if (scores.size <= 1) return scores.firstOrNull() ?: 0.0

    val topReference = scores.take(10).average()
    val scoreRange = scores.first() - scores.last()
    if (scoreRange <= EPS) return scores.last()

    val minDrop = topReference * minDropRatio

    for (i in 1 until scores.size) {
        val windowStart = maxOf(0, i - gapWindowSize)
        val gapCount = i - windowStart
        if (gapCount == 0) continue

        val averageGap = (windowStart until i)
            .map { scores[it] - scores[it + 1] }
            .average()

        val adjacentGap = scores[i - 1] - scores[i]

        if (
            topReference - scores[i] >= minDrop &&
            gapCount >= gapWindowSize &&
            adjacentGap >= averageGap * gapMultiplier
        ) {
//            Log.d(tag, "Cutoff at index=${i - 1}, score=${scores[i - 1]}, adjacentGap=$adjacentGap, averageGap=$averageGap")
            return scores[i - 1]
        }
    }

    return scores.last()
}

