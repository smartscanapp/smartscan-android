package com.fpf.smartscan.ui.screens.search

import com.fpf.smartscan.core.data.paging.SearchPagingSource
import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.platform.Clipboard
import kotlinx.coroutines.launch
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.Dispatchers
import com.fpf.smartscan.R
import com.fpf.smartscan.constants.PrefsKeys
import com.fpf.smartscan.core.data.mappers.toItem
import com.fpf.smartscan.core.data.media.MediaMetadataRepository
import com.fpf.smartscan.core.media.BaseMediaFilter
import com.fpf.smartscan.events.SearchEvent
import com.fpf.smartscan.events.SearchEventType
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.utils.canOpenUri
import com.fpf.smartscan.core.search.SemanticSearchQuery
import com.fpf.smartscan.core.tag.TagManager
import com.fpf.smartscan.core.media.shareMediaMulti
import com.fpf.smartscan.core.models.ModelRepository
import com.fpf.smartscan.core.search.SearchEngine
import com.fpf.smartscan.core.search.MediaRequest
import com.fpf.smartscan.core.search.ParsedQuery
import com.fpf.smartscan.core.search.getRecentSearches
import com.fpf.smartscan.core.search.saveRecentSearches
import com.fpf.smartscan.core.search.updateFilter
import com.fpf.smartscan.core.tag.Tag
import com.fpf.smartscan.ui.shared.state.SelectionState
import com.fpf.smartscan.ui.utils.SelectionUtils
import com.fpf.smartscansdk.core.embeddings.FileEmbeddingStore
import com.fpf.smartscansdk.ml.models.ModelAssetSource
import com.fpf.smartscansdk.ml.embeddings.clip.ClipImageEmbedder
import com.fpf.smartscansdk.ml.embeddings.clip.ClipTextEmbedder
import com.fpf.smartscansdk.ml.models.ModelName
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlin.collections.emptyList

class SearchViewModel(
    application: Application,
    private val imageEmbedStore: FileEmbeddingStore,
    private val videoEmbedStore: FileEmbeddingStore,
    private val imageConceptEmbedStore: FileEmbeddingStore,
    private val videoConceptEmbedStore: FileEmbeddingStore,
    private val tagManager: TagManager,
    private val mediaMetadataRepository: MediaMetadataRepository,
    private val modelRepository: ModelRepository,
    private val sharedPrefs: SharedPreferences
) : AndroidViewModel(application) {
    companion object {
        private const val TAG = "SearchViewModel"
        private const val MODEL_SHUTDOWN_DURATION_THRESHOLD = 60_000L

        private const val RECENT_SEARCHES_LIMIT = 10
    }


    private val textEmbedder = ClipTextEmbedder(
        ModelAssetSource.Resource(
            application.resources,
            R.raw.clip_text_encoder_quant
        ),
        vocabSource = ModelAssetSource.Resource(application.resources, R.raw.vocab),
        mergesSource = ModelAssetSource.Resource(application.resources, R.raw.merges)
    )
    private val imageEmbedder = ClipImageEmbedder(
        ModelAssetSource.Resource(
            application.resources,
            R.raw.clip_image_encoder_quant
        )
    )

    private val searchEngine = SearchEngine(
        dualEncoderVlm = Pair(textEmbedder, imageEmbedder),
        imageEmbedStore = imageEmbedStore,
        videoEmbedStore = videoEmbedStore,
        imageConceptEmbedStore = imageConceptEmbedStore,
        videoConceptEmbedStore = videoConceptEmbedStore,
        modelRepository = modelRepository
    )
    val allTags: StateFlow<List<Tag>> =
        tagManager.allTagsFlow.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val defaultMediaType = when {
        imageEmbedStore.exists && !videoEmbedStore.exists -> MediaType.IMAGE
        videoEmbedStore.exists && !imageEmbedStore.exists -> MediaType.VIDEO
        else -> MediaType.IMAGE
    }
    private val _state =
        MutableStateFlow(SearchState(filter = BaseMediaFilter(mediaType = defaultMediaType)))
    val state: StateFlow<SearchState> = _state
    val searchFieldState: TextFieldState = TextFieldState()
    private var hasHandledExternalSearch = false

    private val _event = MutableSharedFlow<SearchEvent>()
    val event = _event.asSharedFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val searchResults = _state
        .map { it.mediaRequest to it.sortBy }
        .distinctUntilChanged()
        .flatMapLatest { (request, sortBy) ->
            if (request == null) {
                flowOf(PagingData.empty())
            } else {
                Pager(
                    config = PagingConfig(
                        pageSize = 50,
                        initialLoadSize = 50,
                        prefetchDistance = 25,
                        enablePlaceholders = false
                    ),
                    pagingSourceFactory = {
                        SearchPagingSource(
                            request = request,
                            sortBy = sortBy,
                            mediaMetadataRepository = mediaMetadataRepository,
                        )
                    }
                ).flow
            }
        }
        .cachedIn(viewModelScope)

    init {
        loadRecentSearches()
        viewModelScope.launch(Dispatchers.IO) {
            _state
                .map { it.mediaRequest }
                .distinctUntilChanged()
                .collectLatest {  onMediaRequestChange(it) }
        }
    }

    fun onAction(action: SearchAction) {
        when (action) {
            is SearchAction.ResetFilters -> resetFilters()
            is SearchAction.CopyResult -> copyItem(action.clipboard, action.context)
            is SearchAction.SetQueryImageAndSearch -> {
                setQueryImage(action.image)
                search()
            }

            is SearchAction.SetEndDateFilter -> setEndDateFilter(action.date)
            is SearchAction.SetMediaTypeFilter -> setMediaTypeFilter(action.mediaType)
            is SearchAction.SetStartDateFilter -> setStartDateFilter(action.date)
            is SearchAction.ShareResults -> shareItems(action.context)
            is SearchAction.TagItems -> tagItems(action.tag)
            is SearchAction.Search -> search(action.duplicateOnlySearch)
            is SearchAction.ViewResult -> viewResult(action.item)
            is SearchAction.ToggleSelectedResult -> toggleSelectedResult(action.item)
            is SearchAction.Reset -> reset(action.resetRequest)
            is SearchAction.ClearResultView -> clearResultView()
            is SearchAction.SetSelectAll -> setSelectAll(action.selectAll)
            is SearchAction.ToggleSelectionMode -> toggleSelectionMode()
            is SearchAction.ResetSelection -> resetSelection()
            is SearchAction.ClearSelection -> clearSelection()
            is SearchAction.Delete -> deleteFromDevice(action.onDelete)
            is SearchAction.ClearRecentSearches -> clearRecentSearches()
            is SearchAction.RemoveRecentSearch -> removeRecentSearch(action.query)
            is SearchAction.ClearStartDateFilter -> setStartDateFilter(null)
            is SearchAction.ClearEndDateFilter -> setEndDateFilter(null)
            is SearchAction.SetDuplicateFilter -> setDuplicateFilter(action.duplicateFilter)
        }
    }

    fun externalSearch(intentSearchQuery: SemanticSearchQuery?) {
        if (intentSearchQuery == null || hasHandledExternalSearch) return

        when (intentSearchQuery) {
            is SemanticSearchQuery.Image -> {
                setMediaTypeFilter(intentSearchQuery.mediaType)
                setQueryImage(intentSearchQuery.uri)
                search()
                hasHandledExternalSearch = true
            }

            is SemanticSearchQuery.Text -> {
                setMediaTypeFilter(intentSearchQuery.mediaType)
                searchFieldState.edit {
                    replace(
                        0,
                        searchFieldState.text.length,
                        intentSearchQuery.text
                    )
                }
                search()
                hasHandledExternalSearch = true
            }
        }
    }

    fun handleQueryEvent(event: SearchEvent) {
        if (event.type !in setOf(SearchEventType.TEXT_QUERY, SearchEventType.IMAGE_QUERY)) return
        if (event.success) {
            when (event.type) {
                SearchEventType.TEXT_QUERY -> {
                    val model = ModelName.CLIP_VIT_B_32_TEXT
                    val modelToCheck = ModelName.CLIP_VIT_B_32_IMAGE
                    modelRepository.updateModelLastUsage(model, System.currentTimeMillis())
                    if (modelRepository.shouldShutdownModel(
                            modelToCheck,
                            MODEL_SHUTDOWN_DURATION_THRESHOLD
                        )
                    ) imageEmbedder.closeSession()
                }

                SearchEventType.IMAGE_QUERY -> {
                    val model = ModelName.CLIP_VIT_B_32_IMAGE
                    val modelToCheck = ModelName.CLIP_VIT_B_32_TEXT
                    modelRepository.updateModelLastUsage(model, System.currentTimeMillis())
                    if (modelRepository.shouldShutdownModel(
                            modelToCheck,
                            MODEL_SHUTDOWN_DURATION_THRESHOLD
                        )
                    ) textEmbedder.closeSession()
                }

                else -> {}
            }
        }
    }

    fun handleAutoCompletionCheck(
        query: CharSequence,
        substringEnd: Int,
        startWithHashtag: Boolean = true
    ): List<String> {
        return tagManager.checkAutoCompletion(
            query,
            substringEnd,
            allTags.value.map { it.name },
            startWithHashtag
        )
    }

    fun onSelectAutoCompleteResult(tag: String) {
        searchFieldState.edit { replace(0, searchFieldState.text.length, "#$tag ") }
    }


    private fun clearSelection() = _state.update { it.copy(selection = SelectionUtils.clearSelection(it.selection)) }

    private fun resetSelection() = _state.update { it.copy(selection = SelectionUtils.resetSelection(it.selection)) }

    private fun toggleSelectionMode() = _state.update { it.copy(selection = SelectionUtils.toggleSelectionMode(it.selection)) }


    private fun clearTextQuery(){
        searchFieldState.clearText()
    }

    private fun clearImageQuery(){
        setQueryImage(null)
    }
    private fun reset(resetRequest: Boolean = false) {
        _state.update { state ->
            if (resetRequest) {
                when (state.mediaRequest) {
                    is MediaRequest.SemanticTextSearch -> clearTextQuery()
                    is MediaRequest.SemanticImageSearch -> clearImageQuery()
                    else -> Unit
                }
            }
            state.copy(
                selection = SelectionState(),
                resultToView = null,
                error = null,
                totalResults = if (resetRequest) null else state.totalResults,
                mediaRequest = if (resetRequest) null else state.mediaRequest
            )
        }
    }

    private fun search(duplicatesSearch: Boolean = false) {
        reset()
        _state.update { it.copy(loading = true) }

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val parsedQuery = parseTextQuery(searchFieldState.text.toString())
                val tag = parsedQuery.tag
                // Persist last request
                val currentState = _state.value
                val mediaRequest: MediaRequest? = when {
                    currentState.queryImage != null -> semanticImageSearch(currentState.queryImage)
                    searchFieldState.text.toString().isNotBlank() -> semanticTextSearch(parsedQuery)
                    duplicatesSearch && searchFieldState.text.toString().isBlank() -> duplicatesSearch()

                    parsedQuery.query.isBlank() && tag != null -> tagOnlySearch(tag)
                    else -> null
                }
                Log.d(TAG, "mediaRequest=$mediaRequest")
                _state.update { it.copy(mediaRequest = mediaRequest) }

            } catch (e: Exception) {
                Log.e(TAG, "$e")
                _state.update { it.copy(error = getApplication<Application>().getString(R.string.search_error_unknown)) }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    private fun tagOnlySearch(tag: Tag): MediaRequest.TagOnly {
        val currentState = _state.value
        val query = MediaRequest.TagOnly(tag = tag, filter = currentState.filter)
        return query
    }

    private fun duplicatesSearch(): MediaRequest.DuplicatesOnly {
        val currentState = _state.value
        val filter = currentState.filter.copy(isDuplicate = true)
        val query = MediaRequest.DuplicatesOnly(filter = filter)
        return query
    }

    private suspend fun semanticTextSearch(parsedQuery: ParsedQuery): MediaRequest.SemanticTextSearch {
        val currentState = _state.value

        val filterIds = parsedQuery.tag?.let { t ->
            getMediaMatchingTag(
                t.name,
                currentState.mediaType,
                currentState.filter.startDate,
                currentState.filter.endDate
            )
        }
        val searchQuery = SemanticSearchQuery.Text(
            text = parsedQuery.query,
            isDescriptionSearch = parsedQuery.isDescriptionSearch,
            mediaType = currentState.mediaType,
            startDate = currentState.filter.startDate,
            endDate = currentState.filter.endDate,
            ids = filterIds
        )
        val results = searchEngine.search(getApplication(), searchQuery)
        addRecentSearch(searchQuery.text)
        _event.emit(SearchEvent(SearchEventType.TEXT_QUERY, success = true))
        return MediaRequest.SemanticTextSearch(ids = results, filter = currentState.filter, parsedQuery = parsedQuery)
    }

    private suspend fun semanticImageSearch(image: Uri): MediaRequest.SemanticImageSearch {
        val currentState = _state.value
        val searchQuery = SemanticSearchQuery.Image(
            uri = image,
            mediaType = currentState.mediaType,
            startDate = currentState.filter.startDate,
            endDate = currentState.filter.endDate
        )
        val results = searchEngine.search(getApplication(), searchQuery)
        _event.emit(SearchEvent(SearchEventType.IMAGE_QUERY, success = true))
        return MediaRequest.SemanticImageSearch(
            ids = results,
            filter = currentState.filter,
            uri = image
        )
    }

    private suspend fun semanticSearch(query: MediaRequest.SemanticSearch) {
        when(query){
            is MediaRequest.SemanticImageSearch -> semanticImageSearch(query.uri)
            is MediaRequest.SemanticTextSearch ->  semanticTextSearch(query.parsedQuery)

        }
    }

    private suspend fun parseTextQuery(query: String): ParsedQuery {
        val regex = Regex("""^\s*#([a-zA-Z0-9_]+)""")
        val match = regex.find(query)
        val tagName = match?.groupValues?.get(1)
        val actualQueryStart = match?.range?.last?.plus(1) ?: 0
        var actualQuery = query.substring(actualQueryStart).trim()
        val isDescriptionSearch =
            if (actualQuery.startsWith(SemanticSearchQuery.DESCRIPTION_SEARCH_PREFIX)) {
                actualQuery =
                    actualQuery.removePrefix(SemanticSearchQuery.DESCRIPTION_SEARCH_PREFIX).trim()
                true
            } else {
                false
            }

        val tag = tagName?.let { tagManager.getTagByName(it) }

        return ParsedQuery(tag, isDescriptionSearch, actualQuery)
    }

    private suspend fun onMediaRequestChange(mediaRequest: MediaRequest?) {
        val total = mediaRequest?. let {countTotalResults(mediaRequest)}
        _state.update { it.copy(totalResults = total) }
    }
    private suspend fun countTotalResults(mediaRequest: MediaRequest): Int{
        return when(mediaRequest){
            is MediaRequest.DuplicatesOnly ->  mediaMetadataRepository.count(
                mediaType = mediaRequest.filter.mediaType,
                isDuplicate = true, // override
                startDate = mediaRequest.filter.startDate,
                endDate = mediaRequest.filter.endDate
            )
            is MediaRequest.SemanticSearch -> if(mediaRequest is MediaRequest.SemanticTextSearch && mediaRequest.parsedQuery.tag != null ){
                mediaMetadataRepository.countByTag(
                    tagId=mediaRequest.parsedQuery.tag!!.id,
                    mediaIds = mediaRequest.ids,
                    mediaType = mediaRequest.filter.mediaType,
                    isDuplicate = mediaRequest.filter.isDuplicate,
                    startDate = mediaRequest.filter.startDate,
                    endDate = mediaRequest.filter.endDate
                )
            }else{
                mediaMetadataRepository.count(
                    mediaIds = mediaRequest.ids,
                    mediaType = mediaRequest.filter.mediaType,
                    isDuplicate = mediaRequest.filter.isDuplicate,
                    startDate = mediaRequest.filter.startDate,
                    endDate = mediaRequest.filter.endDate
                )
            }
            is MediaRequest.TagOnly -> mediaMetadataRepository.countByTag(
                tagId=mediaRequest.tag.id,
                mediaType = mediaRequest.filter.mediaType,
                isDuplicate = mediaRequest.filter.isDuplicate,
                startDate = mediaRequest.filter.startDate,
                endDate = mediaRequest.filter.endDate
            )
        }

    }

    private fun viewResult(item: MediaItem){
        if(!canOpenUri(getApplication(), item.uri)){
            _state.update { currentState ->
                val request = currentState.mediaRequest
                if (request is MediaRequest.SemanticSearch) {
                    val resultIds = request.ids.filter { it != item.id }

                    val updated = when (request) {
                        is MediaRequest.SemanticTextSearch -> request.copy(ids = resultIds)
                        is MediaRequest.SemanticImageSearch -> request.copy(ids = resultIds)
                    }

                    currentState.copy(mediaRequest = updated)
                }else{
                    currentState
                }
            }
            viewModelScope.launch {
                _event.emit(SearchEvent(SearchEventType.REMOVED_NON_EXISTENT_RESULT, success = true, message = "Media not found"))
            }
            return
        }
        _state.update{it.copy(resultToView = item)}
    }

    private fun deleteFromDevice(onDelete: (List<MediaItem>) -> Unit){
        viewModelScope.launch{
            val items = withContext(Dispatchers.IO) {
                getSelectedResults().toList()
            }
            onDelete(items)
            resetSelection()
        }
    }
    private fun clearResultView() = _state.update {it.copy(resultToView = null)}

    private fun setQueryImage(uri: Uri?) = _state.update{it.copy(queryImage = uri)}

    private fun updateFilter(transform: (BaseMediaFilter) -> BaseMediaFilter) {
        _state.update { state ->
            val filter = transform(state.filter)
            if (filter == state.filter) return@update state

            // Atomic
            state.copy(
                filter = filter,
                mediaRequest = state.mediaRequest?.updateFilter(filter)
            )
        }

        val updatedRequest = _state.value.mediaRequest

        if (updatedRequest is MediaRequest.SemanticSearch) {
            viewModelScope.launch { semanticSearch(updatedRequest) }
        }
    }

    private fun setStartDateFilter(date: Long?) =
        updateFilter { it.copy(startDate = date) }

    private fun setEndDateFilter(date: Long?) =
        updateFilter { it.copy(endDate = date) }

    private fun setDuplicateFilter(duplicateFilter: Boolean?) {
        updateFilter { it.copy(isDuplicate = duplicateFilter)
        }
    }

    private fun setMediaTypeFilter(mediaType: MediaType) {
        updateFilter { it.copy(mediaType = mediaType) }
    }
    private fun resetFilters() = updateFilter { BaseMediaFilter(mediaType = defaultMediaType) }


    private fun copyItem(clipboard: Clipboard, context: Context){
        viewModelScope.launch {
            val itemToCopy = getSelectedResults().first().uri
            clipboard.nativeClipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "smartscan_media", itemToCopy))
            resetSelection()
        }
    }

    private fun shareItems(context: Context){
        viewModelScope.launch {
            val selected = getSelectedResults()
            shareMediaMulti(context, selected.map{it.uri})
            resetSelection()
        }
    }

    private fun tagItems(tag: String){
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val selected = getSelectedResults()
                tagManager.tagItems(tag, selected)
                val message = if(selected.size == 1 ) "Tagged ${selected.size} item" else "Tagged ${selected.size} items"
                _event.emit(SearchEvent(SearchEventType.TAG, success = true, message = message))
            }catch (e: Exception){
                val message = "Error tagging results"
                Log.e(TAG, "$message: $e")
                _event.emit(SearchEvent(SearchEventType.TAG, success = false, message = message))
            }
        }
    }

    private fun toggleSelectedResult(item: MediaItem){
        _state.update { it.copy(selection = SelectionUtils.toggleSelectedItem(it.selection, item, it.totalResults?: 0)) }
    }

    private fun setSelectAll(selectAll: Boolean) {
        _state.update { it.copy(selection = SelectionUtils.setSelectAll(it.selection, selectAll, it.totalResults?: 0))}
    }

    private suspend fun getSelectedResults(): Set<MediaItem> = SelectionUtils.getSelectedItems(_state.value.selection){getAllResults()}

    private suspend fun getAllResults(): MutableSet<MediaItem> {
        val currentState = _state.value
        val allResults = when(val request = currentState.mediaRequest){
            is MediaRequest.DuplicatesOnly -> mediaMetadataRepository.get(
                mediaType=currentState.mediaType,
                isDuplicate = true,
                startDate = currentState.filter.startDate,
                endDate = currentState.filter.endDate
            )
            is MediaRequest.SemanticSearch -> if(request is MediaRequest.SemanticTextSearch && request.parsedQuery.tag != null){
                mediaMetadataRepository.getByTag(
                    tagId = request.parsedQuery.tag!!.id,
                    mediaIds = request.ids,
                    mediaType=currentState.mediaType,
                    isDuplicate = currentState.filter.isDuplicate,
                    startDate = currentState.filter.startDate,
                    endDate = currentState.filter.endDate
                )
            }else{
                mediaMetadataRepository.getByIds(
                    mediaIds = request.ids,
                    type=currentState.mediaType,
                    isDuplicate = currentState.filter.isDuplicate,
                    startDate = currentState.filter.startDate,
                    endDate = currentState.filter.endDate
                )
            }
            is MediaRequest.TagOnly -> mediaMetadataRepository.getByTag(
                tagId = request.tag.id,
                mediaType=currentState.mediaType,
                isDuplicate = currentState.filter.isDuplicate,
                startDate = currentState.filter.startDate,
                endDate = currentState.filter.endDate
            )
            null -> emptyList()
        }
        return  allResults.map { it.toItem() }.toMutableSet()
    }
    private suspend fun getMediaMatchingTag(tagName: String?, mediaType: MediaType, startDateFilter: Long? = null, endDateFilter: Long? = null): List<Long>{
        val tag = tagName?.let {tagManager.getTagByName(tagName)}?: return emptyList()
        return mediaMetadataRepository.getIdsByTag(tag.id, mediaType, startDate = startDateFilter, endDate =endDateFilter)
    }


    private fun loadRecentSearches(){
        _state.update { it.copy(recentSearches = getRecentSearches(sharedPrefs, PrefsKeys.RECENT_SEARCHES_KEY)) }
    }

    private fun addRecentSearch(query: String){
        val trimmedQuery = query.trim()
        if(trimmedQuery in _state.value.recentSearches) return
        val updatedRecentSearches = (listOf(trimmedQuery) + _state.value.recentSearches).take(RECENT_SEARCHES_LIMIT)
        _state.update { it.copy(recentSearches = updatedRecentSearches) }
        saveRecentSearches(updatedRecentSearches, sharedPrefs, PrefsKeys.RECENT_SEARCHES_KEY)
    }

    private fun removeRecentSearch(query: String){
        _state.update { it.copy(recentSearches = it.recentSearches - query) }
        saveRecentSearches(_state.value.recentSearches, sharedPrefs, PrefsKeys.RECENT_SEARCHES_KEY)
    }

    private fun clearRecentSearches(){
        _state.update { it.copy(recentSearches = emptyList()) }
        saveRecentSearches(_state.value.recentSearches, sharedPrefs, PrefsKeys.RECENT_SEARCHES_KEY)
    }

    override fun onCleared() {
        textEmbedder.closeSession()
        imageEmbedder.closeSession()
    }
}
