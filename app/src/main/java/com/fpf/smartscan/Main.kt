package com.fpf.smartscan

import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.fpf.smartscan.cloud.utils.rememberNetworkAvailable
import com.fpf.smartscan.core.concepts.Concept
import com.fpf.smartscan.core.models.ModelDownloadStatus
import com.fpf.smartscan.core.index.IndexingStatus
import com.fpf.smartscan.core.collections.MediaCollection
import com.fpf.smartscan.core.media.MediaType
import com.fpf.smartscan.navigation.Routes
import com.fpf.smartscan.ui.components.navigation.BottomNavigationBar
import com.fpf.smartscan.navigation.NavDataKeys
import com.fpf.smartscan.ui.components.navigation.TopBarState
import com.fpf.smartscan.core.search.SemanticSearchQuery
import com.fpf.smartscan.notifications.NotificationChannels
import com.fpf.smartscan.notifications.showNotification
import com.fpf.smartscan.ui.components.ScanLoadingView
import com.fpf.smartscan.ui.components.ScanModal
import com.fpf.smartscan.ui.components.UpdatePopUp
import com.fpf.smartscan.ui.components.modals.ProgressModal
import com.fpf.smartscan.permissions.RequestPermissions
import com.fpf.smartscan.permissions.StorageAccess
import com.fpf.smartscan.permissions.getStorageAccess
import com.fpf.smartscan.ui.components.navigation.BottomNavItem
import com.fpf.smartscan.ui.screens.bin.BinScreen
import com.fpf.smartscan.ui.screens.collections.CollectionItemsScreen
import com.fpf.smartscan.ui.screens.collections.CollectionsScreen
import com.fpf.smartscan.ui.screens.concepts.ConceptItemsScreen
import com.fpf.smartscan.ui.screens.concepts.ConceptsScreen
import com.fpf.smartscan.ui.screens.donate.DonateScreen
import com.fpf.smartscan.ui.screens.models.DownloadModelScreen
import com.fpf.smartscan.ui.screens.search.SearchScreen
import com.fpf.smartscan.ui.screens.settings.SettingsDetailScreen
import com.fpf.smartscan.ui.screens.settings.SettingsScreen
import com.fpf.smartscan.ui.screens.settings.SettingsViewModel
import com.fpf.smartscan.ui.shared.MediaViewModel
import com.fpf.smartscansdk.ml.models.ModelName
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun Main(
    intentSearchQuery: SemanticSearchQuery?,
    onAppReady: () -> Unit,
    onRestartApp: () -> Unit,
) {
    val bottomNavItems = listOf(
        BottomNavItem(Routes.EXPLORE, stringResource(R.string.title_explore), Icons.Filled.Explore),
        BottomNavItem(Routes.COLLECTIONS, stringResource(R.string.title_collections), Icons.Filled.PhotoLibrary),
        BottomNavItem(Routes.CONCEPTS, stringResource(R.string.title_concepts), Icons.Filled.Lightbulb),
    )

    val context = LocalContext.current
    val topBarState = remember { mutableStateOf(TopBarState()) }
    val navController = rememberNavController()
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val mainRoute = Routes.EXPLORE
    val mainViewModel: MainViewModel = koinViewModel()
    val settingsViewModel: SettingsViewModel = koinViewModel()
    val mediaViewModel: MediaViewModel = koinViewModel()
    val isUpdatePopUpVisible by mainViewModel.isUpdatePopUpVisible.collectAsState()

    // Indexing
    val imageIndexProgress by mainViewModel.imageIndexProgress.collectAsState()
    val videoIndexProgress by mainViewModel.videoIndexProgress.collectAsState()
    val imageIndexStatus by mainViewModel.imageIndexStatus.collectAsState()
    val videoIndexStatus by mainViewModel.videoIndexStatus.collectAsState()
    val cloudImageIndexProgress by mainViewModel.cloudImageIndexProgress.collectAsState()
    val cloudImageIndexStatus by mainViewModel.cloudImageIndexStatus.collectAsState()
    val hasIndexedImages by mainViewModel.hasIndexedImages.collectAsState()
    val hasIndexedVideos by mainViewModel.hasIndexedVideos.collectAsState()
    val isIndexing by mainViewModel.isIndexing.collectAsState(false)

    var showFirstScanModal by remember { mutableStateOf(false) }
    var showScanAndRebuildModal by remember { mutableStateOf(false) }
    var showRefreshScanModel by remember { mutableStateOf(false) }
    var requiredMediaTypeToIndex by remember { mutableStateOf<MediaType?>(null) }

    // Model downloading
    val networkAvailable = rememberNetworkAvailable(context)
    val modelDownloadStatus by mainViewModel.modelDownloadStatus.collectAsState()
    val modelDownloadProgress by mainViewModel.modelDownloadProgress.collectAsState()
    val installedModels by mainViewModel.installedModels.collectAsState()
    val modelDownloadRequired =  ModelName.ALL_MINILM_L6_V2 !in installedModels
    val downloadFailedMessage = stringResource(R.string.model_download_failed)

    var hasStoragePermission by remember { mutableStateOf(false) }
    var pendingIntentSearchQuery by remember {
        mutableStateOf(intentSearchQuery)
    }

    LaunchedEffect(Unit) {
        hasStoragePermission = getStorageAccess(context) != StorageAccess.Denied
        mainViewModel.prepareApp { onAppReady() }
    }

    LaunchedEffect(imageIndexStatus) {
        when(imageIndexStatus){
            IndexingStatus.COMPLETE,IndexingStatus.FAILED, IndexingStatus.CANCELLED  -> {
                mainViewModel.onIndexingFinished(MediaType.IMAGE)
            }
            else -> {}
        }
    }

    LaunchedEffect(videoIndexStatus) {
        when(videoIndexStatus){
            IndexingStatus.COMPLETE, IndexingStatus.FAILED, IndexingStatus.CANCELLED  -> {
                mainViewModel.onIndexingFinished(MediaType.VIDEO)
            }
            else -> {}
        }
    }

    LaunchedEffect(cloudImageIndexStatus) {
        when(cloudImageIndexStatus){
            IndexingStatus.COMPLETE,IndexingStatus.FAILED, IndexingStatus.CANCELLED  -> {
                mainViewModel.onCloudIndexingFinished(MediaType.IMAGE)
            }
            else -> {}
        }
    }

    LaunchedEffect(modelDownloadStatus) {
        if(modelDownloadStatus ==  ModelDownloadStatus.FAILED){
            Toast.makeText(context, downloadFailedMessage, Toast.LENGTH_SHORT).show()
        }

        if (modelDownloadStatus in listOf(ModelDownloadStatus.COMPLETE, ModelDownloadStatus.FAILED)) {
            mainViewModel.resetModelProgress()
        }
    }

    LaunchedEffect(Unit) {
        mainViewModel.benchmarkResult.collect { results ->
            results.entries.forEachIndexed { idx, [mediaType, res] ->
                val resultMessage = "$mediaType: macroPrecision=${res.macroPrecision}, macroRecall=${res.macroRecall}"
                Log.i("benchmarkResult", "benchmarkResult[$mediaType]=$res")

                showNotification(
                    context,
                    title = "Cluster benchmark results",
                    text = resultMessage,
                    channelId = NotificationChannels.INDEX,
                    id = idx,
                )
            }
        }
    }

    if(isUpdatePopUpVisible || modelDownloadRequired){
        when {
            isUpdatePopUpVisible -> UpdatePopUp(
                isVisible = true,
                updates = mainViewModel.getUpdates(),
                onClose = { mainViewModel.closeUpdatePopUp() },
            )
            else -> DownloadModelScreen(
                networkAvailable=networkAvailable,
                message = stringResource(R.string.download_model_message),
                onDownload = { mainViewModel.downloadModel() }
            )
        }
    }else {
        if (currentRoute == mainRoute) {
            RequestPermissions { _, storageGranted -> hasStoragePermission = storageGranted }
        }

        Scaffold(
            topBar = {
                if(!isIndexing) {
                    TopAppBar(
                        title = {
                            Text(topBarState.value.title)
                        },
                        navigationIcon = {
                            topBarState.value.navigationIcon?.invoke()
                        },
                        actions = {
                            topBarState.value.actions?.invoke(this)
                        }
                    )
                }
            },
            bottomBar = { if(!isIndexing){
                BottomNavigationBar(navController, bottomNavItems)
            } }
        ) { paddingValues ->
            Box(
                modifier = Modifier.padding(paddingValues)
            ) {
                NavHost(
                    navController = navController,
                    startDestination = mainRoute,
                ) {
                    composable(Routes.EXPLORE) {
                        val query =
                            navController.previousBackStackEntry?.savedStateHandle?.get<SemanticSearchQuery.Image>(
                                NavDataKeys.SEARCH_QUERY
                            )
                        SearchScreen(
                            mediaViewModel = mediaViewModel,
                            appSettings = settingsViewModel.appSettings,
                            onTopBarChange = { topBarState.value = it },
                            externalSearchQuery = query?: pendingIntentSearchQuery,
                            hasIndexedImages = hasIndexedImages,
                            hasIndexedVideos = hasIndexedVideos,
                            hasStoragePermission = hasStoragePermission,
                            onExternalSearchComplete = {
                                pendingIntentSearchQuery = null

                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.remove<SemanticSearchQuery>(NavDataKeys.SEARCH_QUERY)
                            },
                            onIndex = {
                                if(!isIndexing) {
                                    requiredMediaTypeToIndex = it
                                    showFirstScanModal = true
                                }
                            },
                            onViewCollection = { collection ->
                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(NavDataKeys.COLLECTION, collection)

                                navController.navigate(Routes.COLLECTION_ITEMS)
                            },
                            onNavigateToSettings = { navController.navigate(Routes.SETTINGS) },
                            onNavigateToRecyclingBin = { navController.navigate(Routes.BIN) },
                            )
                    }
                    composable(Routes.COLLECTIONS) {
                        CollectionsScreen(
                            isMainScanRequired = hasIndexedImages == false && hasIndexedVideos == false,
                            hasStoragePermission = hasStoragePermission,
                            onTopBarChange = { topBarState.value = it },
                            onViewCollection = { collection ->
                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(NavDataKeys.COLLECTION, collection)

                                navController.navigate(Routes.COLLECTION_ITEMS)
                            },
                            onNavigateToSettings = { navController.navigate(Routes.SETTINGS) },
                            onNavigateToRecyclingBin = { navController.navigate(Routes.BIN) },
                            onBenchmarkClusters = { mainViewModel.runClusterBenchmark()}
                            )
                    }
                    composable(
                        route = Routes.COLLECTION_ITEMS,
                    ) { _ ->
                        val collection =
                            navController.previousBackStackEntry?.savedStateHandle?.get<MediaCollection>(
                                NavDataKeys.COLLECTION
                            )

                        CollectionItemsScreen(
                            mediaViewModel = mediaViewModel,
                            onTopBarChange = { topBarState.value = it },
                            collection = collection,
                            appSettings = settingsViewModel.appSettings,
                            onBack = { navController.popBackStack() },
                            onSearch = { query ->
                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(NavDataKeys.SEARCH_QUERY, query)
                                navController.navigate(Routes.EXPLORE)
                            },
                            onViewCollection = { collection ->
                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(NavDataKeys.COLLECTION, collection)

                                navController.navigate(Routes.COLLECTION_ITEMS)
                            },
                        )
                    }
                    composable(Routes.CONCEPTS) {
                        ConceptsScreen(
                            openaiApiKey = settingsViewModel.openaiApiKey,
                            isMainScanRequired = hasIndexedImages == false && hasIndexedVideos == false,
                            hasStoragePermission = hasStoragePermission,
                            onTopBarChange = { topBarState.value = it },
                            onGenerateSummaries = {
                                mainViewModel.startConceptIndexing(listOf(MediaType.IMAGE))
                            },
                            onViewConcept = { concept ->
                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(NavDataKeys.CONCEPT, concept)

                                navController.navigate(Routes.CONCEPT_ITEMS)
                            },
                            onNavigateToSettings = { navController.navigate(Routes.SETTINGS) }
                        )
                    }
                    composable(
                        route = Routes.CONCEPT_ITEMS,
                    ) { _ ->
                        val concept =
                            navController.previousBackStackEntry?.savedStateHandle?.get<Concept>(
                                NavDataKeys.CONCEPT
                            )

                        ConceptItemsScreen(
                            mediaViewModel = mediaViewModel,
                            onTopBarChange = { topBarState.value = it },
                            concept = concept,
                            onBack = { navController.popBackStack() },
                            onViewCollection = { collection ->
                                navController.currentBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(NavDataKeys.COLLECTION, collection)

                                navController.navigate(Routes.COLLECTION_ITEMS)
                            },
                        )
                    }
                    composable(Routes.SETTINGS) {
                        SettingsScreen(
                            onTopBarChange = { topBarState.value = it },
                            viewModel = settingsViewModel,
                            onNavigate = { route: String ->
                                navController.navigate(route)
                            },
                            onRestoreStart = {mainViewModel.closeDb()},
                            onRestartApp = onRestartApp,
                            onScanRebuild = { showScanAndRebuildModal = true },
                            onScanRefresh = { showRefreshScanModel = true },
                            onBack = { navController.popBackStack() },
                            )
                    }
                    composable(
                        route = Routes.SETTINGS_DETAIL,
                        arguments = listOf(navArgument("type") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val type = backStackEntry.arguments?.getString("type") ?: ""
                        SettingsDetailScreen(
                            onTopBarChange = { topBarState.value = it },
                            type = type,
                            viewModel = settingsViewModel,
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(Routes.DONATE) {
                        DonateScreen(
                            onTopBarChange = { topBarState.value = it },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(Routes.BIN) {
                        BinScreen(
                            appSettings = settingsViewModel.appSettings,
                            mediaViewModel = mediaViewModel,
                            onTopBarChange = { topBarState.value = it },
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
                if(isIndexing){
                    ScanLoadingView(
                        isIndexing = true,
                        imageIndexStatus = if (cloudImageIndexStatus == IndexingStatus.ACTIVE) cloudImageIndexStatus else imageIndexStatus,
                        videoIndexStatus = videoIndexStatus,
                        videoIndexProgress = videoIndexProgress,
                        imageIndexProgress = if (cloudImageIndexStatus == IndexingStatus.ACTIVE) cloudImageIndexProgress else imageIndexProgress,
                        title = stringResource(R.string.scan_in_progress_title),
                        message = stringResource(R.string.scan_in_progress_content),
                        onCancel = {mainViewModel.cancelIndexing()}
                    )
                }
            }
        }
    }



    ProgressModal(
        isVisible = modelDownloadStatus == ModelDownloadStatus.ACTIVE,
        progress = modelDownloadProgress,
        title = "Downloading model"
    )

    ScanModal(
        showFirstScanModal,
        onClose = {
            showFirstScanModal = false
            requiredMediaTypeToIndex = null
        },
        onConfirm = {
            mainViewModel.index(it)
            showFirstScanModal = false
            requiredMediaTypeToIndex = null
        },
        title = requiredMediaTypeToIndex?.let {
            stringResource(
                R.string.scan_media_action,
                it.name.lowercase() + "s"
            )
        } ?: stringResource(R.string.scan_action),
        description = requiredMediaTypeToIndex?.let {
            stringResource(
                R.string.alert_first_media_scan_content,
                it.name.lowercase()
            )
        } ?: stringResource(R.string.alert_first_scan_content),
        mediaType = requiredMediaTypeToIndex
    )

    ScanModal(
        showRefreshScanModel,
        onClose = {
            showRefreshScanModel = false
        },
        onConfirm = {
            mainViewModel.index(it)
            showRefreshScanModel = false
        },
        title = stringResource(R.string.scan_action),
        description = stringResource(R.string.alert_scan_refresh_description),
    )

    ScanModal(
        showScanAndRebuildModal,
        onClose = {
            showScanAndRebuildModal = false
        },
        onConfirm = {
            mainViewModel.indexRebuild(it)
            showScanAndRebuildModal = false
        },
        title = stringResource(R.string.scan_rebuild_action),
        description = stringResource(R.string.alert_scan_rebuild_description),
    )
}
