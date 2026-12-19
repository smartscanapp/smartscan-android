package com.fpf.smartscan.core.embeds

import android.util.Log

import com.fpf.smartscan.core.utils.genEmbeds
import org.junit.Test

class DedupeTest {

    private val embedDim: Int = 512
    private val quantize: Boolean = true
    private val threshold: Float = 0.985f

    private val tag: String = "DedupeTest"

    @Test
    fun run_benchmark_test()  {
        listOf(100, 500, 1000, 2000, 5000, 10000 ).forEach {
            runDedupeTest(it)
        }
    }

    private fun runDedupeTest(n: Int){
        val embeds = genEmbeds(n, quantize, embedDim)
        val start = System.currentTimeMillis()
        val duplicateIds = dedupe(embeds, threshold, emptyList())
        val time = System.currentTimeMillis() - start
        Log.i(tag, "Dedupe results | time=$time ms, duplicateIds=${duplicateIds.size}, candidates=${embeds.size}")
    }

}