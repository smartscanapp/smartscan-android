package com.fpf.smartscan.core.search

import com.fpf.smartscan.core.tag.Tag

data class ParsedQuery(
    val tag: Tag?,
    val isDescriptionSearch: Boolean,
    val query: String
)