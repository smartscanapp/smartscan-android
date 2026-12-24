package com.fpf.smartscan.ui.screens.bin

import android.app.Activity
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.fpf.smartscan.R
import com.fpf.smartscan.core.media.MediaItem
import com.fpf.smartscan.navigation.TopBarState
import com.fpf.smartscan.settings.AppSettings
import com.fpf.smartscan.ui.components.common.SelectionHeaderRow
import com.fpf.smartscan.ui.action.MenuActionConfig
import com.fpf.smartscan.ui.components.common.DropDownMenuWrapper
import com.fpf.smartscan.ui.components.common.SlideRevealBox
import com.fpf.smartscan.ui.components.common.ActionBar
import com.fpf.smartscan.ui.action.ActionConfig
import com.fpf.smartscan.ui.components.common.Grid
import com.fpf.smartscan.ui.components.media.MediaItemCard
import com.fpf.smartscan.ui.components.media.MediaViewer
import com.fpf.smartscan.ui.components.placeholders.EmptyItemsScreen
import com.fpf.smartscan.ui.screens.collections.CollectionItemAction
import com.fpf.smartscan.ui.shared.MediaViewModel
import kotlinx.coroutines.flow.StateFlow
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun BinScreen(
    appSettings: StateFlow<AppSettings>,
    onTopBarChange: (TopBarState) -> Unit,
    onBack: () -> Unit,
    mediaViewModel: MediaViewModel = koinViewModel(),
    viewModel: BinViewModel = koinViewModel(),
) {

    val context = LocalContext.current
    val actionBarHeight = 70
    val state by viewModel.state.collectAsState()
    val appSettings by appSettings.collectAsState()
    val items = viewModel.trashedItems.collectAsLazyPagingItems()
    val isEmpty = items.loadState.refresh is LoadState.NotLoading && items.itemCount == 0

    // actions
    var showMenu by remember { mutableStateOf(false) }
    var itemPendingAction by remember { mutableStateOf<List<MediaItem>?>(null) }

    val deleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            itemPendingAction?.let{mediaViewModel.delete(it)}
            items.refresh()
            itemPendingAction = null
        }else{
            itemPendingAction = null
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            itemPendingAction?.let{mediaViewModel.restore(it)}
            items.refresh()
            itemPendingAction = null
        }else{
            itemPendingAction = null
        }
    }

    val menuActions: List<MenuActionConfig> = listOf(
        MenuActionConfig.Button(
            label = stringResource(R.string.empty_bin_action),
            onClick = {
                viewModel.onAction(BinAction.SetSelectAll(true))
                viewModel.onAction(
                BinAction.Delete{ items ->
                    itemPendingAction = items
                    val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, items.map{it.uri})
                    val request = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                    deleteLauncher.launch(request)
                }
            )},
        ),
    )

    val actionBarActions: List<ActionConfig> = listOf(
        ActionConfig(
            label = stringResource(R.string.delete_action),
            onClick = {
                viewModel.onAction(
                BinAction.Delete{ items ->
                    itemPendingAction = items
                    val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, items.map{it.uri})
                    val request = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                    deleteLauncher.launch(request)
                }
            ) },
            icon=Icons.Filled.Delete
        ),
        ActionConfig(
            label = stringResource(R.string.restore_action),
            onClick = { viewModel.onAction(BinAction.Restore{ items ->
                itemPendingAction = items
                val pendingIntent = MediaStore.createTrashRequest(context.contentResolver, items.map{it.uri}, false)
                val request = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                restoreLauncher.launch(request)
            })},
            icon=Icons.Filled.Restore
        ),
    )

    // For dynamic smooth hiding effect of action bars and other components
    var offset by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val maxCollapsablePx = with(density) { 70.dp.toPx() }.toInt()
    val screenTitle = stringResource(R.string.title_recycle_bin)

    LaunchedEffect(Unit) {
        onTopBarChange(
            TopBarState(
                title = screenTitle,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null
                        )
                    }
                },
                actions = {
                    Box{
                        IconButton (onClick = { showMenu = true }) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "menu"
                            )
                        }
                        DropDownMenuWrapper(
                            expanded = showMenu,
                            actions = menuActions,
                            onClose = {showMenu = false}
                        )
                    }
                }
            )
        )
    }

    BackHandler(enabled = state.selection.isSelecting) {
        viewModel.onAction(BinAction.ResetSelection)
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.Top
        ) {
            SlideRevealBox(
                isVisible = state.selection.isSelecting,
                reverse = true,
                offsetPx = offset,
                modifier = Modifier
                    .zIndex(1f)
                    .heightIn(max = maxCollapsablePx.dp)
                    .padding(bottom = 8.dp)
            ) {
                SelectionHeaderRow(
                    selectedCount = state.selection.selectedCount,
                    checked = (state.selection.selectAll && state.selection.excludedItems.isEmpty()) || (state.selection.selectedItems.size == state.trashedIds.size),
                    onSelectAllChange = { viewModel.onAction(BinAction.SetSelectAll(it)) }
                )
            }

            Grid(
                items = items,
                numGridColumns = appSettings.resultsPerRow,
                key =  { it.id },
                isVisible = !isEmpty,
                onOffsetChange = { offset = it },
                maxCollapsePx = maxCollapsablePx,
                itemContent = { item ->
                    MediaItemCard(
                        item=item,
                        onExpand = {
                            viewModel.onAction(BinAction.SetMediaToView(it))
                        },
                        onItemClick = { item ->
                            if(state.selection.isSelecting){
                                viewModel.onAction(BinAction.ToggleSelectedMedia(item))
                            }else{
                                viewModel.onAction(BinAction.SetMediaToView(item))
                            }
                        },
                        onLongItemClick = {
                            viewModel.onAction(BinAction.ToggleSelectionMode)
                            viewModel.onAction(BinAction.ToggleSelectedMedia(it))
                            offset = 0
                        },
                        isSelecting = state.selection.isSelecting,
                        isChecked = { item in state.selection.selectedItems || (state.selection.selectAll && item !in state.selection.excludedItems)},
                        onError = mediaViewModel::onErrorAsyncImage
                    )
                },
                placeholder = {
                    EmptyItemsScreen(
                    isVisible = isEmpty,
                    description = stringResource(R.string.bin_description)
                )}
            )
        }

        state.mediaToView?.let { item ->
            val mediaItems by remember {
                derivedStateOf {
                    List(items.itemCount) { index -> items[index] }.filterNotNull()
                }
            }
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(animationSpec = tween(500)) + scaleIn(
                    initialScale = 0.8f,
                    animationSpec = tween(500)
                ),
                exit = fadeOut(animationSpec = tween(300)) + scaleOut(
                    targetScale = 0.8f,
                    animationSpec = tween(300)
                )
            ) {
                MediaViewer(
                    items = mediaItems,
                    initialIndex = mediaItems.indexOf(item),
                    onClose = { viewModel.onAction(BinAction.SetMediaToView(null)) },
                    onLoadMore = {
                        val lastIndex = (items.itemCount - 1).coerceAtLeast(0)
                        items[lastIndex]
                    },
                    onSaveUpdatedItem = null,
                    onGetCollections =null,
                    onCollectionClick = null,
                    actionsEnabled = false
                )
            }
        }


        SlideRevealBox(
            isVisible = state.selection.isSelecting && state.selection.selectedCount > 0,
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
            }
        }
    }
}