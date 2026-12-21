package com.fpf.smartscan.ui.screens.search

import com.fpf.smartscan.core.data.paging.SearchPagingSource
import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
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
import com.fpf.smartscan.events.SearchEvent
import com.fpf.smartscan.events.SearchEventType
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.utils.canOpenUri
import com.fpf.smartscan.core.search.SearchQuery
import com.fpf.smartscan.core.tag.TagManager
import com.fpf.smartscan.core.media.shareMediaMulti
import com.fpf.smartscan.core.models.ModelRepository
import com.fpf.smartscan.core.search.SearchEngine
import com.fpf.smartscan.core.search.SearchFilter
import com.fpf.smartscan.core.search.getRecentSearches
import com.fpf.smartscan.core.search.saveRecentSearches
import com.fpf.smartscan.core.search.toMediaFilter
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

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

    private data class ParsedQuery(
        val tag: String?,
        val isDescriptionSearch: Boolean,
        val query: String
    )

    private val textEmbedder  = ClipTextEmbedder(ModelAssetSource.Resource(application.resources, R.raw.clip_text_encoder_quant), vocabSource = ModelAssetSource.Resource(application.resources, R.raw.vocab), mergesSource = ModelAssetSource.Resource(application.resources, R.raw.merges))
    private val imageEmbedder = ClipImageEmbedder(ModelAssetSource.Resource(application.resources, R.raw.clip_image_encoder_quant))

    private val searchEngine = SearchEngine(
        dualEncoderVlm = Pair(textEmbedder, imageEmbedder),
        imageEmbedStore=imageEmbedStore,
        videoEmbedStore=videoEmbedStore,
        imageConceptEmbedStore=imageConceptEmbedStore,
        videoConceptEmbedStore=videoConceptEmbedStore,
        modelRepository=modelRepository
    )
    val allTags: StateFlow<List<Tag>> = tagManager.allTagsFlow.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val defaultMediaType = when{
        imageEmbedStore.exists && !videoEmbedStore.exists -> MediaType.IMAGE
        videoEmbedStore.exists && !imageEmbedStore.exists -> MediaType.VIDEO
        else -> MediaType.IMAGE
    }
    private val _state = MutableStateFlow(SearchState(filter = SearchFilter(mediaType = defaultMediaType)))
    val state: StateFlow<SearchState> = _state
    val searchFieldState: TextFieldState = TextFieldState()
    private var hasHandledExternalSearch = false

    private val _event = MutableSharedFlow<SearchEvent>()
    val event = _event.asSharedFlow()


    // TODO: Allow nullable resultIds
    @OptIn(ExperimentalCoroutinesApi::class)
    val searchResults = _state
        .map { Triple(it.filter, it.sortBy, it.resultIds) }
        .distinctUntilChanged()
        .flatMapLatest { (filters, sortBy, resultIds) ->

            if (resultIds.isNullOrEmpty()){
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
                            filter = filters.toMediaFilter(),
                            sortBy=sortBy,
                            resultIds = resultIds.toList(),
                            mediaMetadataRepository = mediaMetadataRepository,
                        )
                    }
                ).flow
            }
        }
        .cachedIn(viewModelScope)

    init {
        loadRecentSearches()
    }

    fun onAction(action: SearchAction){
        when(action){
            is SearchAction.ResetFilters -> resetFilters()
            is SearchAction.CopyResult -> copyItem(action.clipboard, action.context)
            is SearchAction.SetQueryImageAndSearch -> {
                setQueryImage(action.image)
                search()
            }
            is SearchAction.RemoveUploadedImage -> removeUploadedImage()
            is SearchAction.SetEndDateFilter -> setEndDateFilter(action.date)
            is SearchAction.SetMediaTypeFilter -> setMediaTypeFilter(action.mediaType)
            is SearchAction.SetStartDateFilter -> setStartDateFilter(action.date)
            is SearchAction.ShareResults -> shareItems(action.context)
            is SearchAction.TagItems -> tagItems(action.tag)
            is SearchAction.Search -> search(action.isDuplicateOnlySearch)
            is SearchAction.ViewResult -> viewResult(action.item)
            is SearchAction.ToggleSelectedResult -> toggleSelectedResult(action.item)
            is SearchAction.Reset -> reset()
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

    fun externalSearch(intentSearchQuery: SearchQuery?){
        if(intentSearchQuery == null || hasHandledExternalSearch) return

        when(intentSearchQuery) {
            is SearchQuery.ImageQuery -> {
                setMediaTypeFilter(intentSearchQuery.filter.mediaType?: MediaType.IMAGE)
                setQueryImage(intentSearchQuery.uri)
                search()
                hasHandledExternalSearch = true
            }

            is SearchQuery.TextQuery -> {
                setMediaTypeFilter(intentSearchQuery.filter.mediaType?: MediaType.IMAGE)
                searchFieldState.edit { replace(0, searchFieldState.text.length, intentSearchQuery.text) }
                search()
                hasHandledExternalSearch = true
            }
        }
    }

    fun handleQueryEvent(event: SearchEvent){
        if(event.type !in setOf(SearchEventType.TEXT_QUERY, SearchEventType.IMAGE_QUERY)) return
        if (event.success){
            when(event.type){
                SearchEventType.TEXT_QUERY -> {
                    val model = ModelName.CLIP_VIT_B_32_TEXT
                    val modelToCheck =  ModelName.CLIP_VIT_B_32_IMAGE
                    modelRepository.updateModelLastUsage(model, System.currentTimeMillis())
                    if(modelRepository.shouldShutdownModel(modelToCheck, MODEL_SHUTDOWN_DURATION_THRESHOLD)) imageEmbedder.closeSession()
                }
                SearchEventType.IMAGE_QUERY -> {
                    val model = ModelName.CLIP_VIT_B_32_IMAGE
                    val modelToCheck =  ModelName.CLIP_VIT_B_32_TEXT
                    modelRepository.updateModelLastUsage(model, System.currentTimeMillis())
                    if(modelRepository.shouldShutdownModel(modelToCheck, MODEL_SHUTDOWN_DURATION_THRESHOLD)) textEmbedder.closeSession()
                }
                else -> {}
            }
        }
    }

    fun handleAutoCompletionCheck(query: CharSequence, substringEnd: Int, startWithHashtag: Boolean =  true): List<String>{
        return tagManager.checkAutoCompletion(query, substringEnd, allTags.value.map{it.name}, startWithHashtag)
    }

    fun onSelectAutoCompleteResult(tag: String){
        searchFieldState.edit { replace(0, searchFieldState.text.length, "#$tag ") }
    }

    private fun clearSelection() = _state.update{it.copy(selection = SelectionUtils.clearSelection(it.selection))}
    private fun resetSelection() = _state.update{it.copy(selection = SelectionUtils.resetSelection(it.selection))}
    private fun toggleSelectionMode() = _state.update { it.copy(selection = SelectionUtils.toggleSelectionMode(it.selection)) }

    private fun reset(){
        _state.update{ it.copy(
            resultIds = null,
            selection = SelectionState(),
            resultToView = null,
            error = null,
            filter = it.filter.copy(tag = null, ids = emptyList()),
            tagOnlySearch = false,
            duplicateCount = 0
        ) }
    }

    private fun search(isDuplicateOnlySearch: Boolean = false){
        reset()
        _state.update { it.copy(loading = true) }

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val query = searchFieldState.text.toString()
                val parsedQuery = parseTextQuery(query)

                parsedQuery.tag?.let{ tag ->
                    val ids = getMediaMatchingTag(tag, _state.value.mediaType, state.value.filter.startDate, state.value.filter.endDate)
                    _state.update { it.copy(filter = it.filter.copy(tag=tag, ids = ids)) }
                    tagManager.updateLastUsage(tag)
                }
                val state = _state.value
                val isTagOnlySearch = parsedQuery.query.isBlank() && parsedQuery.tag != null
                val isImageSearch = state.queryImage != null
                val isTextSearch = searchFieldState.text.toString().isNotBlank()

                val queryResults =  when{
                    isTagOnlySearch -> state.filter.ids.toList()
                    isImageSearch -> {
                        val searchQuery =  SearchQuery.ImageQuery(uri = state.queryImage, filter = state.filter)
                        val results = searchEngine.search(getApplication(), searchQuery)
                        _event.emit(SearchEvent(SearchEventType.IMAGE_QUERY, success = true))
                        results
                    }
                    isTextSearch -> {
                        val searchQuery = SearchQuery.TextQuery(text = searchFieldState.text.toString(), isDescriptionSearch = parsedQuery.isDescriptionSearch, filter = state.filter)
                        val results = searchEngine.search(getApplication(), searchQuery)
                        addRecentSearch(searchQuery.text)
                        _event.emit(SearchEvent(SearchEventType.TEXT_QUERY, success = true))
                        results
                    }
                    isDuplicateOnlySearch -> searchDuplicates()
                    else -> emptyList()
                }
                handleSearchResult(queryResults)
            }catch (e: Exception) {
                Log.e(TAG, "$e")
                _state.update{it.copy(error = getApplication<Application>().getString(R.string.search_error_unknown))}
            } finally {
                _state.update{it.copy(loading = false)}
            }
        }
    }

    private suspend fun searchDuplicates(): List<Long>{
        reset()
        val currentState = _state.value
        val results =  mediaMetadataRepository.getIds(
            type = currentState.mediaType,
            isDuplicate = true
        )
        // Note: set filter?
        return results
    }

    private fun parseTextQuery(query: String): ParsedQuery{
        val regex = Regex("""^\s*#([a-zA-Z0-9_]+)""")
        val match = regex.find(query)
        val tag = match?.groupValues?.get(1)
        val actualQueryStart = match?.range?.last?.plus(1) ?: 0
        var actualQuery = query.substring(actualQueryStart).trim()
        val isDescriptionSearch = if (actualQuery.startsWith(SearchQuery.DESCRIPTION_SEARCH_PREFIX)) {
            actualQuery = actualQuery.removePrefix(SearchQuery.DESCRIPTION_SEARCH_PREFIX).trim()
            true
        } else {
            false
        }
        return ParsedQuery(tag, isDescriptionSearch, actualQuery)
    }

    private suspend fun handleSearchResult(queryResults: List<Long>) {
        val duplicateCount = mediaMetadataRepository.countDuplicatesByIds(queryResults, _state.value.mediaType)
        _state.update{ it.copy(resultIds = queryResults.toSet(), duplicateCount=duplicateCount)}
    }

    private fun viewResult(item: MediaItem){
        if(!canOpenUri(getApplication(), item.uri)){
            _state.update { currentState -> currentState.copy(resultIds = currentState.resultIds?.filter{it != item.id}?.toSet()) }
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

    private fun setStartDateFilter(date: Long?) = _state.update {it.copy(filter = it.filter.copy(startDate = date))}

    private fun setEndDateFilter(date: Long?) = _state.update {it.copy(filter = it.filter.copy(endDate = date))}
    private fun setDuplicateFilter(duplicateFilter: Boolean?) {
        _state.update { it.copy(filter = it.filter.copy(isDuplicate = duplicateFilter)) }
        resetSelection() //required
    }
    private fun setMediaTypeFilter(type: MediaType) {
        _state.update { it.copy(filter = it.filter.copy(mediaType = type)) }
        reset()
    }
    private fun resetFilters() = _state.update {it.copy(filter = it.filter.copy(endDate = null, startDate = null, mediaType = defaultMediaType, isDuplicate = null, ids=emptyList()))}

    private fun removeUploadedImage(){
        reset()
        setQueryImage(null)
    }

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
        _state.update { it.copy(selection = SelectionUtils.toggleSelectedItem(it.selection, item, it.totalResults)) }
    }

    private fun setSelectAll(selectAll: Boolean) {
        _state.update { it.copy(selection = SelectionUtils.setSelectAll(it.selection, selectAll, it.totalResults))}
    }

    private suspend fun getSelectedResults(): Set<MediaItem> = SelectionUtils.getSelectedItems(_state.value.selection){getAllResults()}

    private suspend fun getAllResults(): MutableSet<MediaItem> {
        val currentState = _state.value
        val resultIds = currentState.resultIds?: return mutableSetOf()
        val mediaMetadataList = mediaMetadataRepository.getByIds(resultIds.toList(), currentState.mediaType, isDuplicate = currentState.filter.isDuplicate)
        return  mediaMetadataList.map { it.toItem() }.toMutableSet()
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
