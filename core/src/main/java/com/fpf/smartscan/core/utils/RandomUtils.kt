package com.fpf.smartscan.core.utils

import kotlin.random.Random

fun <T> reservoirSample(list: List<T>, n: Int, seed: Int = 72): List<T> {
    if (n <= 0) return emptyList()
    if (n >= list.size) return list.toList()

    val random = Random(seed)
    val result = list.take(n).toMutableList()

    for (i in n until list.size) {
        val j = random.nextInt(i + 1)
        if (j < n) result[j] = list[i]
    }

    return result
}

