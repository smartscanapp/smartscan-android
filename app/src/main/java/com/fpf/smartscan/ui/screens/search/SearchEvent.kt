package com.fpf.smartscan.ui.screens.search


enum class SearchEventType {
    TAG,
    TEXT_QUERY,
    IMAGE_QUERY,
    REMOVED_NON_EXISTENT_RESULT
}

data class SearchEvent (
    val type: SearchEventType,
    val success: Boolean,
    val message: String? = null,
)