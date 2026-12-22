package com.fpf.smartscan.core.media

interface MediaFilter {
    val mediaType: MediaType?
    val showHidden: Boolean?
    val startDate: Long?
    val endDate: Long?
}