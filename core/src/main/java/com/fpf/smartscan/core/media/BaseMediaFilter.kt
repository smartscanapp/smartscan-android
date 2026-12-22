package com.fpf.smartscan.core.media

data class BaseMediaFilter(
    override val mediaType: MediaType? = null,
    override val isDuplicate: Boolean? = null,
    override val showHidden: Boolean? = false,
    override val startDate: Long? = null,
    override val endDate: Long? = null,
) : MediaFilter