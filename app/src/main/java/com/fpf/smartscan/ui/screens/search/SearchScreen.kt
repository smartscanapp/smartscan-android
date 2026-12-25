package com.fpf.smartscan.ui.screens.search

import android.app.Activity
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.zIndex
import androidx.paging.compose.collectAsLazyPagingItems
import com.fpf.smartscan.R
import com.fpf.smartscan.events.SearchEventType
import com.fpf.smartscan.core.collections.MediaCollection
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.core.media.format
import com.fpf.smartscan.core.search.MediaRequest
import com.fpf.smartscan.navigation.TopBarState
import com.fpf.smartscan.core.search.SemanticSearchQuery
import com.fpf.smartscan.settings.AppSettings
import com.fpf.smartscan.ui.components.media.MediaViewer
import com.fpf.smartscan.ui.components.common.SelectionHeaderRow
import com.fpf.smartscan.ui.components.common.SlideRevealBox
import com.fpf.smartscan.ui.components.search.AutoCompleter
import com.fpf.smartscan.ui.components.tags.TagAdder
import com.fpf.smartscan.ui.components.common.ActionBar
import com.fpf.smartscan.ui.action.ActionConfig
import com.fpf.smartscan.ui.action.MenuActionConfig
import com.fpf.smartscan.ui.components.common.DropDownMenuWrapper
import com.fpf.smartscan.ui.components.common.Grid
import com.fpf.smartscan.ui.components.common.Header
import com.fpf.smartscan.ui.components.media.MediaItemCard
import com.fpf.smartscan.ui.components.search.RecentSearchesList
import com.fpf.smartscan.ui.components.search.FilterControls
import com.fpf.smartscan.ui.components.search.MultiModalSearcher
import com.fpf.smartscan.ui.shared.MediaViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import org.koin.compose.viewmodel.koinViewModel
import java.util.Calendar
import java.util.TimeZone
import kotlin.collections.map
import kotlin.math.max
import kotlin.time.Duration.Companion.milliseconds


@OptIn(FlowPreview::class)
@Composable
fun SearchScreen(
    hasIndexedImages: Boolean?,
    hasIndexedVideos: Boolean?,
    hasStoragePermission: Boolean,
    appSettings:  StateFlow<AppSettings>,
    onIndex: (mediaType: MediaType?) -> Unit,
    onNavigateToSettings: () -> Unit,
    onViewCollection: (MediaCollection) -> Unit,
    onNavigateToRecyclingBin: () -> Unit,
    onTopBarChange: (TopBarState) -> Unit,
    onExternalSearchComplete: () -> Unit,
    externalSearchQuery: SemanticSearchQuery? = null,
    searchViewModel: SearchViewModel = koinViewModel(),
    mediaViewModel: MediaViewModel = koinViewModel(),
) {
    val appSettings by appSettings.collectAsState()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val screenTitle = stringResource(R.string.title_explore)

    // Search state
    val searchResults = searchViewModel.searchResults.collectAsLazyPagingItems()
    val state by searchViewModel.state.collectAsState()
    val tags by searchViewModel.allTags.collectAsState()
    val searchBarPlaceholders = listOf(
        when (state.mediaType) {
            MediaType.IMAGE -> stringResource(R.string.placeholders_search_images)
            MediaType.VIDEO -> stringResource(R.string.placeholders_search_videos)
        },
        stringResource(R.string.placeholders_search_descriptions),
        stringResource(R.string.placeholders_search_by_tag),
        stringResource(R.string.placeholders_search_by_tag_query),
        )


    val isDuplicateOnlySearch = state.mediaRequest is MediaRequest.DuplicatesOnly
    val isRecentSearchesVisible = state.recentSearches.isNotEmpty()
            && searchViewModel.searchFieldState.text.isBlank()
            && state.queryImage == null
            && !isDuplicateOnlySearch
    val searchResultsVisible = searchResults.itemCount > 0
    val searchEnabled =  hasStoragePermission && !state.loading
    var mediaItems by remember {mutableStateOf<List<MediaItem>?>(null)}

    // Dynamic hide animation
    val isActionBarVisible =  state.selection.isSelecting && state.selection.selectedCount > 0
    var offset by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val actionBarHeight = 70
    val actionBarHeightPx = with(density) {actionBarHeight.dp.toPx() }
    val searchBarHeightPx = with(density) { (if(state.queryImage != null) 240 else 120).dp.toPx() }
    val maxCollapsePx = max(actionBarHeightPx, searchBarHeightPx).toInt()

    var showMenu by remember { mutableStateOf(false) }
    var isAddingTag by remember { mutableStateOf(false) }
    var tagAutoCompleteTagResults by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingDeleteItems by remember { mutableStateOf<List<MediaItem>?>(null) }
    var showMoreActions by remember { mutableStateOf(false) }
    var showRecentSearches by remember { mutableStateOf(false) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri: Uri? ->
            uri?.let { searchViewModel.onAction(SearchAction.SetQueryImageAndSearch(it)) }
        }
    )

    val trashLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pendingDeleteItems?.let{mediaViewModel.trash(it)}
            searchResults.refresh()
            pendingDeleteItems = null
        }else{
            pendingDeleteItems = null
        }
    }

    val allTime = stringResource(R.string.all_time)
    val pastWeek = stringResource(R.string.past_week)
    val pastMonth = stringResource(R.string.past_month)
    val pastYear = stringResource(R.string.past_year)

    val dateOptions = remember {
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        listOf(
            allTime to null,
            pastWeek to (calendar.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, -7)
            }.timeInMillis / 1000,
            pastMonth to (calendar.clone() as Calendar).apply {
                add(Calendar.MONTH, -1)
            }.timeInMillis / 1000,
            pastYear to (calendar.clone() as Calendar).apply {
                add(Calendar.YEAR, -1)
            }.timeInMillis / 1000
        )
    }

    val mediaTypeOptions = remember {
        MediaType.entries.map { it.format() to it }
    }

    val menuActions: List<MenuActionConfig> = listOf(
        MenuActionConfig.Button(
            label = stringResource(R.string.search_view_duplicates),
            onClick = { searchViewModel.onAction(SearchAction.Search(duplicateOnlySearch = true))},
        ),
        MenuActionConfig.Button(
            label = stringResource(R.string.title_recycle_bin),
            onClick = { onNavigateToRecyclingBin() },
        ),
        MenuActionConfig.Button(
            label = stringResource(R.string.title_settings),
            onClick = { onNavigateToSettings() },
        ),
    )


    // action bar actions
    val actionBarActions: List<ActionConfig> = listOf(
        ActionConfig(
            label = stringResource(R.string.share_action),
            onClick = {
                searchViewModel.onAction(SearchAction.ShareResults(context))
            },
            icon = Icons.Filled.Share
        ),
        ActionConfig(
            label = stringResource(R.string.search_action),
            onClick = {
                searchViewModel.onAction(SearchAction.SetQueryImageAndSearch(state.selection.selectedItems.first().uri))
                      },
            enabled = state.selection.selectedItems.size == 1 && state.mediaType == MediaType.IMAGE,
            icon = Icons.Filled.Search
        ),
        ActionConfig(
            label = stringResource(R.string.add_tag_action),
            onClick = { isAddingTag = true },
            icon = Icons.Filled.Tag),
        ActionConfig(
            label = stringResource(R.string.more_action),
            onClick = { showMoreActions = true },
            icon = Icons.Filled.MoreVert
        )
    )

    val moreActions: List<MenuActionConfig> = listOf(
        MenuActionConfig.Button(
            label = stringResource(R.string.copy_to_clipboard_action),
            onClick = { searchViewModel.onAction(SearchAction.CopyResult(clipboard, context)) },
            enabled = state.selection.selectedItems.size == 1 && state.selection.selectedItems.first().type == MediaType.IMAGE
        ),
        MenuActionConfig.Button(
            label = stringResource(R.string.delete_action),
            onClick = { searchViewModel.onAction(SearchAction.Delete{ items ->
                pendingDeleteItems = items
                val pendingIntent = MediaStore.createTrashRequest(context.contentResolver, items.map{it.uri}, true)
                val request = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                trashLauncher.launch(request)
            }) },
        ),
    )

    LaunchedEffect(Unit) {
        when {
            hasIndexedImages ==true && hasIndexedVideos==false -> searchViewModel.onAction(SearchAction.SetMediaTypeFilter(MediaType.IMAGE))
            hasIndexedVideos == true && hasIndexedImages==false -> searchViewModel.onAction(SearchAction.SetMediaTypeFilter(MediaType.VIDEO))
        }
    }

    LaunchedEffect(hasIndexedVideos, hasIndexedImages, state.mediaType, hasStoragePermission) {
        if ( !hasStoragePermission) return@LaunchedEffect

        val firstImageIndexRequired = state.mediaType == MediaType.IMAGE && hasIndexedImages ==false
        val firstVideoIndexRequired = state.mediaType == MediaType.VIDEO && hasIndexedVideos==false
        val bothRequired = hasIndexedImages ==false && hasIndexedVideos==false

        when {
            bothRequired -> onIndex(null)
            firstImageIndexRequired || firstVideoIndexRequired -> onIndex(state.mediaType)
        }
    }

    LaunchedEffect(state.mediaRequest) {
        if(state.mediaRequest == null )offset = 0
    }

    LaunchedEffect(Unit) {
        externalSearchQuery?.let {
            searchViewModel.externalSearch(it)
            onExternalSearchComplete()
        }
    }

    LaunchedEffect(Unit) {
        onTopBarChange(
            TopBarState(
                title = screenTitle,
                actions = {
                    Box{
                        IconButton (onClick = { showMenu = true }) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "menu"
                            )
                        }
                        DropDownMenuWrapper(
                            modifier = Modifier.widthIn(min = 144.dp) ,
                            expanded = showMenu,
                            actions = menuActions,
                            onClose = {showMenu = false}
                        )
                    }
                }
            )
        )
    }

    LaunchedEffect(Unit) {
        snapshotFlow { searchViewModel.searchFieldState.text }
            .debounce(50.milliseconds)
            .collectLatest { query: CharSequence ->
                val subStringEnd = searchViewModel.searchFieldState.selection.end
                tagAutoCompleteTagResults = searchViewModel.handleAutoCompletionCheck(query, subStringEnd)
            }
    }

    LaunchedEffect(Unit) {
        searchViewModel.event.collect { event ->
            event.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }

            when (event.type) {
                SearchEventType.IMAGE_QUERY,
                SearchEventType.TEXT_QUERY -> searchViewModel.handleQueryEvent(event)
                SearchEventType.REMOVED_NON_EXISTENT_RESULT -> searchResults.refresh()
                else -> {}
            }
        }
    }

    LaunchedEffect(state.resultToView, searchResults.loadState.isIdle) {
        if (state.resultToView != null) {
            if (mediaItems == null || searchResults.loadState.isIdle) {
                mediaItems = searchResults.itemSnapshotList.items.toList()
            }
        } else {
            mediaItems = null
        }
    }

    BackHandler(enabled = state.selection.isSelecting || state.mediaRequest != null) {
        searchViewModel.onAction(SearchAction.Reset(resetRequest = state.mediaRequest != null && !state.selection.isSelecting))
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
     Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
         if (!hasStoragePermission && !state.loading) {
             Text(
                 text = stringResource(R.string.search_storage_permissions),
                 color = Color.Red,
                 modifier = Modifier.padding(vertical = 8.dp),
                 style = MaterialTheme.typography.bodyMedium
             )
         }

         SlideRevealBox(
             isVisible = state.selection.isSelecting,
             offsetPx = offset,
             modifier = Modifier.zIndex(1f).fillMaxWidth()
         ) {
             SelectionHeaderRow(
                 selectedCount = state.selection.selectedCount,
                 checked = (state.selection.selectAll && state.selection.excludedItems.isEmpty()) || (state.selection.selectedItems.size == state.totalResults),
                 onSelectAllChange = { searchViewModel.onAction(SearchAction.SetSelectAll(it)) }
             )
         }

         Grid(
             items = searchResults,
             numGridColumns = appSettings.resultsPerRow,
             key = { it.id },
             isVisible = true,
             onOffsetChange = { offset = it },
             maxCollapsePx = maxCollapsePx,
             headerRow = if (state.hasResult) {
                 { Header("${state.totalResults} Results") }
             } else null,
             itemContent = { item ->
                 MediaItemCard(
                     item = item,
                     onExpand = {
                         searchViewModel.onAction(SearchAction.ViewResult(it))
                     },
                     onItemClick = {
                         if (state.selection.isSelecting) {
                             searchViewModel.onAction(SearchAction.ToggleSelectedResult(it))
                         } else {
                             searchViewModel.onAction(SearchAction.ViewResult(it))
                         }
                     },
                     onLongItemClick = {
                         searchViewModel.onAction(SearchAction.ToggleSelectionMode)
                         searchViewModel.onAction(SearchAction.ToggleSelectedResult(it))
                         offset = 0
                     },
                     isSelecting = state.selection.isSelecting,
                     isChecked = { item in state.selection.selectedItems || (state.selection.selectAll && item !in state.selection.excludedItems) },
                     onError = mediaViewModel::onErrorAsyncImage,
                 )
             }
         ) {
             Column(
                 verticalArrangement = Arrangement.spacedBy(8.dp),
                 modifier = Modifier.fillMaxSize(),
             ) {
                 SearchPlaceholderDisplay(isVisible = !searchResultsVisible)

                 MultiModalSearcher(
                     searchEnabled = searchEnabled,
                     searchBarFieldState = searchViewModel.searchFieldState,
                     queryImage = state.queryImage,
                     mediaType = state.mediaType,
                     loading = state.loading,
                     onPasteImage = { searchViewModel.onAction(SearchAction.SetQueryImageAndSearch(it)) },
                     onClearRequest = { searchViewModel.onAction(SearchAction.Reset(resetRequest = true)) },
                     onFocusedChange = { showRecentSearches = it },
                     searchBarPlaceholders = if(isDuplicateOnlySearch) listOf("Searching duplicates") else searchBarPlaceholders,
                     onSearch = { searchViewModel.onAction(SearchAction.Search()) },
                     onUploadImage = { imagePickerLauncher.launch("image/*") },
                 )
                 FilterControls(
                     modifier = Modifier.padding( bottom = 16.dp),
                     mediaTypeFilterEnabled = !isDuplicateOnlySearch,
                     mediaTypeFilter = state.filter.mediaType,
                     dateFilter = state.filter.startDate,
                     mediaTypeOptions = mediaTypeOptions,
                     dateOptions = dateOptions,
                     onDateChange = {
                         searchViewModel.onAction(SearchAction.SetStartDateFilter(it))
                     },
                     onMediaTypeChange = { type ->
                         type?.let {searchViewModel.onAction(SearchAction.SetMediaTypeFilter(it))}
                     }

                 )

                 RecentSearchesList(
                     modifier = Modifier.padding(horizontal = 8.dp),
                     isVisible = isRecentSearchesVisible,
                     recentSearches = state.recentSearches.toList(),
                     onSelect = {
                         searchViewModel.searchFieldState.edit { replace(0, searchViewModel.searchFieldState.text.length, it) }
                         searchViewModel.onAction(SearchAction.Search())
                     },
                     onRemoveRecentSearch = { searchViewModel.onAction(SearchAction.RemoveRecentSearch(it)) },
                     onClearAll = { searchViewModel.onAction(SearchAction.ClearRecentSearches) },
                     label = stringResource(R.string.search_recent_searches_label)
                 )
                 AutoCompleter(
                     isVisible = tagAutoCompleteTagResults.isNotEmpty() && !isAddingTag,
                     autoCompleteResults = tagAutoCompleteTagResults,
                     query = searchViewModel.searchFieldState.text.toString(),
                     onSelect = searchViewModel::onSelectAutoCompleteResult,
                     label = stringResource(R.string.search_tags_label)
                 )
                 state.error?.let {
                     Text(
                         text = it,
                         color = Color.Red,
                         modifier = Modifier.padding(vertical = 8.dp)
                     )
                 }
             }
         }
     }

        if(state.resultToView != null && mediaItems != null){
           val result = state.resultToView!!
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(animationSpec = tween(500)) + scaleIn(initialScale = 0.8f, animationSpec = tween(500)),
                exit = fadeOut(animationSpec = tween(300)) + scaleOut(targetScale = 0.8f, animationSpec = tween(300))
            ) {
                MediaViewer(
                    items = mediaItems!!,
                    initialIndex = mediaItems!!.indexOf(result),
                    onClose = { searchViewModel.onAction(SearchAction.ClearResultView)},
                    onUpdateSearchImage = {
                        searchViewModel.onAction(SearchAction.ClearResultView)
                        searchViewModel.onAction(SearchAction.SetQueryImageAndSearch(it))
                    },
                    onSaveUpdatedItem = { updatedMedia, index ->
                        mediaItems = mediaItems?.toMutableList()?.apply {
                            this[index] = updatedMedia
                        }
                        mediaViewModel.updateDescription(updatedMedia)
                        searchResults.refresh()
                    },
                    onGetCollections = mediaViewModel::getCollectionsMatchingMedia,
                    onCollectionClick = { id, type ->
                        mediaViewModel.viewCollection(id, type){ collection->
                            onViewCollection(collection)
                        }
                    }
                )
            }
        }

        SlideRevealBox(
            isVisible = isActionBarVisible,
            offsetPx = offset,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(1f)
                .then(
                    if (offset != 0)
                        Modifier.clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) {}
                    else Modifier
                )
            ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
            ) {
                ActionBar(
                    actions = actionBarActions,
                    modifier = Modifier.height(actionBarHeight.dp),
                )
                Box(
                    modifier = Modifier.align(Alignment.BottomEnd)
                ) {
                    DropDownMenuWrapper(
                        expanded = showMoreActions,
                        actions = moreActions,
                        offset = DpOffset(x = 0.dp, y = -(actionBarHeight).dp),
                        onClose = { showMoreActions = false }
                    )
                }
            }
        }
    }

    TagAdder(
        isVisible = isAddingTag,
        onAddTag = {
            searchViewModel.onAction(SearchAction.TagItems(it))
            isAddingTag = false
        },
        onClose = {
            isAddingTag = false
        },
        onCheckAutoCompletion = searchViewModel::handleAutoCompletionCheck
    )
}