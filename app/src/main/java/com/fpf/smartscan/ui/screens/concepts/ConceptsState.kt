package com.fpf.smartscan.ui.screens.concepts

import com.fpf.smartscan.core.concepts.Concept
import com.fpf.smartscan.core.collections.CollectionType
import com.fpf.smartscan.core.collections.MediaCollection
import com.fpf.smartscan.ui.shared.state.SelectionState

data class ConceptsState(
    val selectedCollectionType: CollectionType? = null,
    val showAllConcepts: Boolean = false,
    val loading: Boolean = false,
    val conceptToView: Concept? = null,
    val loadingConcepts: Boolean = false,
    val totalConcepts: Int = 0,
    val totalCollections: Int = 0,
    val collectionsSelection: SelectionState<MediaCollection> = SelectionState(),
    val selection: SelectionState<Concept> = SelectionState()
)