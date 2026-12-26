package com.fpf.smartscan.core.benchmark

interface Benchmark<Data, Result> {
    suspend fun getData(): Data
    suspend fun run(data: Data): Result
}