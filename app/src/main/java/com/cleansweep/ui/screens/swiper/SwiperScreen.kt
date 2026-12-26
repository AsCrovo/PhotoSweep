/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.ui.screens.swiper

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import android.view.TextureView
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cleansweep.R
import com.cleansweep.data.model.MediaItem
import com.cleansweep.data.repository.FolderBarLayout
import com.cleansweep.data.repository.FolderNameLayout
import com.cleansweep.data.repository.SwipeDownAction
import com.cleansweep.data.repository.SwipeSensitivity
import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.domain.task.CompletedTaskReviewPolicy
import com.cleansweep.domain.search.QueueFilteredViewPolicy
import com.cleansweep.domain.search.QueueSearchHelper
import com.cleansweep.domain.search.QueueStatusFilter
import com.cleansweep.domain.swiper.ActionBarConfig
import com.cleansweep.domain.swiper.ActionBarLayout
import com.cleansweep.domain.swiper.SwiperBarAction
import com.cleansweep.ui.components.AmbientBackdrop
import com.cleansweep.ui.components.AppDropdownMenu
import com.cleansweep.ui.components.AppMenuDivider
import com.cleansweep.ui.components.FolderSearchDialog
import com.cleansweep.ui.components.GradientProgressBar
import com.cleansweep.ui.components.RenameFolderDialog
import com.cleansweep.ui.components.SourceAlbumManagerHost
import com.cleansweep.ui.components.TargetAlbumManagerHost
import com.cleansweep.ui.components.cardHairlineBorder
import com.cleansweep.ui.components.sortOrderLabelRes
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import com.cleansweep.ui.theme.semanticColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material3.ButtonDefaults
import java.text.DecimalFormat
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SwiperScreen(
    windowSizeClass: WindowSizeClass,
    taskId: Long,
    onNavigateUp: () -> Unit,
    onNavigateUpAndReset: () -> Unit,
    onNavigateToSettings: () -> Unit = {},
    onNavigateToMoveHistory: () -> Unit = {},
    viewModel: SwiperViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val invertSwipe by viewModel.invertSwipe.collectAsState()
    val swipeSensitivity by viewModel.swipeSensitivity.collectAsState()
    val swipeDownAction by viewModel.swipeDownAction.collectAsState()
    val folderBarLayout by viewModel.folderBarLayout.collectAsState()
    val folderNameLayout by viewModel.folderNameLayout.collectAsState()
    val skipPartialExpansion by viewModel.skipPartialExpansion.collectAsState()
    val screenshotDeletesVideo by viewModel.screenshotDeletesVideo.collectAsState()
    val addFolderFocusTarget by viewModel.addFolderFocusTarget.collectAsState()
    val addFavoriteToTargetByDefault by viewModel.addFavoriteToTargetByDefault.collectAsState()
    val hintOnExistingFolderName by viewModel.hintOnExistingFolderName.collectAsState()
    // The stored layout is the source of truth, but a drag has to redraw on every hovered slot.
    // This local copy absorbs the intermediate moves and is persisted once the finger lifts.
    val storedActionBarLayout by viewModel.actionBarLayout.collectAsState()
    var actionBarLayout by remember { mutableStateOf(storedActionBarLayout) }
    LaunchedEffect(storedActionBarLayout) { actionBarLayout = storedActionBarLayout }
    var showOverflowMenu by remember { mutableStateOf(false) }
    val appContext = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isExpandedScreen = windowSizeClass.widthSizeClass > WindowWidthSizeClass.Compact
    val folderSearchState by viewModel.folderSearchManager.state.collectAsState()
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    BackHandler {
        if (uiState.isReviewingCompleted) {
            if (uiState.isFilteredViewActive && uiState.isFilteredViewExhausted) {
                viewModel.exitFilteredView()
            } else {
                viewModel.exitCompletedReview()
            }
        } else if (uiState.isFilteredViewActive && uiState.isFilteredViewExhausted) {
            viewModel.exitFilteredView()
        } else if (uiState.isSortingComplete && uiState.pendingChanges.isEmpty()) {
            onNavigateUpAndReset()
        } else {
            viewModel.onNavigateUp()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.navigationEvent.collectLatest { event ->
            when (event) {
                is NavigationEvent.NavigateUp -> onNavigateUp()
            }
        }
    }

    // The platform asks once per batch before it deletes anything: `createTrashRequest` when the
    // delete mode is the system recycle bin, `createDeleteRequest` when it is a permanent delete.
    // Both arrive on the same flow, because a batch only ever raises one of them.
    val deleteRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onDeleteRequestConfirmed()
        } else {
            viewModel.onDeleteRequestCancelled()
        }
    }
    LaunchedEffect(Unit) {
        viewModel.deleteRequest.collect { request ->
            try {
                deleteRequestLauncher.launch(request)
            } catch (e: Exception) {
                android.util.Log.e("SwiperScreen", "Could not launch the platform delete request", e)
                viewModel.onDeleteRequestCancelled()
            }
        }
    }

    // Plan A: the Android 11+ media write request asks once per batch before the app may rewrite
    // RELATIVE_PATH. Same launcher contract as the system bin above, so the screen has one uniform
    // way of answering a platform dialog.
    val moveWriteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onMoveWriteConfirmed()
        } else {
            viewModel.onMoveWriteCancelled()
        }
    }
    LaunchedEffect(Unit) {
        viewModel.moveWriteRequest.collect { request ->
            try {
                moveWriteLauncher.launch(request)
            } catch (e: Exception) {
                android.util.Log.e("SwiperScreen", "Could not launch the media write request", e)
                viewModel.onMoveWriteCancelled()
            }
        }
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(appContext).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
        }
    }
    var videoPlaybackFailed by remember { mutableStateOf(false) }
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.w("SwiperScreen", "Video playback error", error)
                videoPlaybackFailed = true
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }
    val hasBlockingOverlay = uiState.showSummarySheet ||
        uiState.showQueueJumpSheet ||
        uiState.showAddTargetFolderDialog ||
        uiState.showForgetMediaSearchDialog ||
        uiState.showConfirmExitDialog ||
        uiState.showRenameDialogForPath != null
    LaunchedEffect(uiState.videoPlaybackSpeed) {
        exoPlayer.setPlaybackSpeed(uiState.videoPlaybackSpeed)
    }
    LaunchedEffect(uiState.isVideoMuted) {
        exoPlayer.volume = if (uiState.isVideoMuted) 0f else 1f
    }
    LaunchedEffect(hasBlockingOverlay, uiState.currentItem?.id) {
        if (uiState.currentItem?.isVideo == true) {
            if (hasBlockingOverlay) {
                exoPlayer.pause()
            } else if (!videoPlaybackFailed) {
                exoPlayer.playWhenReady = true
            }
        }
    }
    uiState.showRenameDialogForPath?.let { path ->
        val folderName = uiState.targetFolders.find { it.first == path }?.second
        if (folderName != null) {
            RenameFolderDialog(
                currentFolderName = folderName,
                onConfirm = { newName ->
                    viewModel.renameTargetFolder(path, newName)
                },
                onDismiss = { viewModel.dismissRenameDialog() }
            )
        }
    }
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    if (exoPlayer.isPlaying) {
                        viewModel.saveVideoPlaybackPosition(exoPlayer.currentPosition)
                        exoPlayer.pause()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (uiState.currentItem?.isVideo == true && !hasBlockingOverlay && !videoPlaybackFailed) {
                        exoPlayer.play()
                    }
                    // Coming back from the camera, a chat app or the system gallery is exactly when
                    // the album changed, so reconcile the queue without waiting for a provider tick.
                    viewModel.requestExternalSync()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.release()
        }
    }
    LaunchedEffect(uiState.currentItem) {
        val currentItem = uiState.currentItem
        videoPlaybackFailed = false
        exoPlayer.playWhenReady = false
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        if (currentItem != null && currentItem.isVideo) {
            val exoMediaItem = ExoMediaItem.fromUri(currentItem.uri)
            exoPlayer.setMediaItem(exoMediaItem)
            exoPlayer.prepare()

            if (uiState.videoPlaybackPosition > 0L) {
                exoPlayer.seekTo(uiState.videoPlaybackPosition)
            }
            exoPlayer.playWhenReady = !hasBlockingOverlay
        }
    }
    LaunchedEffect(taskId) {
        viewModel.initializeTask(taskId)
    }
    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            viewModel.toastMessageShown()
        }
    }
    if (uiState.showConfirmExitDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelExit() },
            title = { Text(stringResource(R.string.unsaved_changes_title)) },
            text = { Text(stringResource(R.string.unsaved_changes_message)) },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmExit() }
                ) {
                    Text(stringResource(R.string.cancel_all_changes))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelExitAndShowSummary() }) {
                    Text(stringResource(R.string.review_changes))
                }
            }
        )
    }

    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val nextItem = uiState.nextCardItem
    val hasThirdCard = uiState.hasThirdCardItem

    AmbientBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent
                        ),
                        title = {
                            Column(modifier = Modifier.padding(end = 4.dp)) {
                                Text(
                                    text = uiState.taskTitle.ifBlank { stringResource(R.string.app_name) },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (uiState.taskId > 0L && uiState.totalCount > 0) {
                                    Text(
                                        text = stringResource(
                                            R.string.task_progress_numbers,
                                            uiState.processedCount,
                                            uiState.totalCount
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    positioning = TooltipAnchorPosition.Above,
                                    spacingBetweenTooltipAndAnchor = 4.dp
                                ),
                                tooltip = { PlainTooltip { Text(stringResource(R.string.navigate_back)) } },
                                state = rememberTooltipState()
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (isAmoled) MaterialTheme.semanticColors.amoledElevatedPill else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
                                    border = cardHairlineBorder(),
                                    modifier = Modifier.padding(start = 8.dp)
                                ) {
                                    IconButton(
                                        onClick = { viewModel.onNavigateUp() },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = stringResource(R.string.navigate_back),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        },
                        actions = {
                            // No search icon here: the progress bar right below is the entry point to the
                            // jump sheet, and a second icon for the same destination only cost toolbar space.
                            Box {
                                TooltipBox(
                                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                        positioning = TooltipAnchorPosition.Above,
                                        spacingBetweenTooltipAndAnchor = 4.dp
                                    ),
                                    tooltip = { PlainTooltip { Text(stringResource(R.string.sort_order_title)) } },
                                    state = rememberTooltipState()
                                ) {
                                    IconButton(onClick = { viewModel.toggleSortOrderMenu() }) {
                                        Icon(
                                            Icons.Default.Sort,
                                            contentDescription = stringResource(R.string.sort_order_title),
                                            tint = if (uiState.showSortOrderMenu) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                        )
                                    }
                                }
                                AppDropdownMenu(
                                    expanded = uiState.showSortOrderMenu,
                                    onDismissRequest = { viewModel.dismissSortOrderMenu() }
                                ) {
                                    Text(
                                        text = stringResource(R.string.sort_order_title),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                    MediaSortOrder.entries.forEach { order ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(sortOrderLabelRes(order))) },
                                            leadingIcon = {
                                                if (uiState.sortOrder == order) {
                                                    Icon(
                                                        Icons.Default.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            },
                                            onClick = { viewModel.changeSortOrder(order) }
                                        )
                                    }
                                }
                            }
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    positioning = TooltipAnchorPosition.Above,
                                    spacingBetweenTooltipAndAnchor = 4.dp
                                ),
                                tooltip = { PlainTooltip { Text(stringResource(R.string.settings)) } },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = onNavigateToSettings) {
                                    Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
                                }
                            }
                            Box {
                                TooltipBox(
                                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                        positioning = TooltipAnchorPosition.Above,
                                        spacingBetweenTooltipAndAnchor = 4.dp
                                    ),
                                    tooltip = { PlainTooltip { Text(stringResource(R.string.more_options)) } },
                                    state = rememberTooltipState()
                                ) {
                                    IconButton(onClick = { showOverflowMenu = true }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more_options))
                                    }
                                }
                                AppDropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false }
                                ) {
                                    if (uiState.taskId > 0L) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.manage_source_albums_title)) },
                                            leadingIcon = { Icon(Icons.Default.PhotoLibrary, null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                viewModel.openManageSourceAlbums()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.manage_target_albums_title)) },
                                            leadingIcon = { Icon(Icons.Default.SwapHoriz, null) },
                                            onClick = {
                                                showOverflowMenu = false
                                                viewModel.openManageTargetAlbums()
                                            }
                                        )
                                        AppMenuDivider()
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.move_history_title)) },
                                        leadingIcon = { Icon(Icons.Default.History, null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            onNavigateToMoveHistory()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.reset_action_bar_layout_title)) },
                                        leadingIcon = { Icon(Icons.Default.RestartAlt, null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            viewModel.resetActionBarLayout()
                                        }
                                    )
                                }
                            }
                        }
                    )
                    if (uiState.isFilteredViewActive && uiState.activeFilterSpec != null) {
                        FilteredViewBanner(
                            spec = uiState.activeFilterSpec!!,
                            positionOneBased = uiState.filteredViewSnapshot?.positionOneBased ?: 0,
                            total = uiState.filteredViewSnapshot?.total ?: 0,
                            onAdjust = { viewModel.showQueueJump() },
                            onExit = viewModel::exitFilteredView
                        )
                    } else {
                        QueueTopProgressBar(
                            uiState = uiState,
                            onClick = { viewModel.showQueueJump() }
                        )
                    }
                }
            }
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = paddingValues.calculateTopPadding())
                    .focusRequester(focusRequester)
                    .focusable()
                    .onKeyEvent { event ->
                        if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                            if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                                if (uiState.isVideoMuted) {
                                    val hasAudio = exoPlayer.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
                                    viewModel.toggleMute(hasAudio)
                                }
                                return@onKeyEvent true
                            }
                        }
                        false
                    }
            ) {
                when {
                    uiState.isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    uiState.error != null -> ErrorMessage(message = uiState.error!!, onRetry = { viewModel.retryLoad() })
                    uiState.isFilteredViewActive && uiState.isFilteredViewExhausted -> {
                        val isZeroMatch = uiState.filteredIndices.isEmpty()
                        FilteredViewEmptyState(
                            isZeroMatch = isZeroMatch,
                            isReviewingCompleted = uiState.isReviewingCompleted,
                            pendingCount = uiState.pendingChanges.size,
                            onExitFilteredView = viewModel::exitFilteredView,
                            onAdjustFilter = viewModel::showQueueJump,
                            onReviewPending = viewModel::showSummarySheet
                        )
                    }
                    uiState.isReviewingCompleted && uiState.currentItem != null -> {
                        CompletedReviewViewer(
                            uiState = uiState,
                            exoPlayer = exoPlayer,
                            imageLoader = viewModel.imageLoader,
                            gifImageLoader = viewModel.gifImageLoader,
                            videoPlaybackFailed = videoPlaybackFailed,
                            onSetVideoPlaybackSpeed = viewModel::setPlaybackSpeed,
                            onToggleMute = {
                                val hasAudio = exoPlayer.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
                                viewModel.toggleMute(hasAudio)
                            },
                            onPrevious = { viewModel.stepCompletedReview(-1) },
                            onNext = { viewModel.stepCompletedReview(1) },
                            onOpenJumpSheet = viewModel::showQueueJump,
                            onExit = viewModel::exitCompletedReview
                        )
                    }
                    uiState.currentItem != null -> {
                        if (isExpandedScreen) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                MainContent(
                                    modifier = Modifier
                                        .weight(1f)
                                        .zIndex(1f),
                                    currentItem = uiState.currentItem!!,
                                    nextItem = nextItem,
                                    hasThirdCard = hasThirdCard,
                                    exoPlayer = exoPlayer,
                                    imageLoader = viewModel.imageLoader,
                                    gifImageLoader = viewModel.gifImageLoader,
                                    onSwipeLeft = viewModel::handleSwipeLeft,
                                    onSwipeRight = viewModel::handleSwipeRight,
                                    onSwipeDown = viewModel::handleSwipeDown,
                                    onLongPress = viewModel::showMediaItemMenu,
                                    hideFilename = uiState.hideFilename,
                                    invertSwipe = invertSwipe,
                                    sensitivity = swipeSensitivity,
                                    swipeDownAction = swipeDownAction,
                                    videoPlaybackSpeed = uiState.videoPlaybackSpeed,
                                    onSetVideoPlaybackSpeed = viewModel::setPlaybackSpeed,
                                    isVideoMuted = uiState.isVideoMuted,
                                    onToggleMute = {
                                        val hasAudio = exoPlayer.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
                                        viewModel.toggleMute(hasAudio)
                                    },
                                    onTap = {
                                        if (it.isVideo) {
                                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        }
                                    },
                                    isPendingConversion = uiState.isCurrentItemPendingConversion,
                                    screenshotDeletesVideo = screenshotDeletesVideo,
                                    folderNameLayout = folderNameLayout,
                                    fullScreenSwipe = uiState.fullScreenSwipe,
                                    isNewExternal = uiState.currentItemIsNewExternal,
                                    videoPlaybackFailed = videoPlaybackFailed
                                )
                                Box(modifier = Modifier
                                    .fillMaxHeight()
                                    .width(340.dp)) {
                                    BottomFolderBar(
                                        targetFolders = uiState.targetFolders,
                                        compactFoldersView = uiState.compactFoldersView,
                                        isFolderBarExpanded = uiState.isFolderBarExpanded,
                                        onSetExpanded = viewModel::setFolderBarExpanded,
                                        currentTheme = uiState.currentTheme,
                                        useLegacyFolderIcons = uiState.useLegacyFolderIcons,
                                        pendingChangesCount = uiState.pendingChanges.size,
                                        currentItem = uiState.currentItem,
                                        targetFavorites = uiState.targetFavorites,
                                        isSkipButtonHidden = uiState.isSkipButtonHidden,
                                        isCurrentItemPendingConversion = uiState.isCurrentItemPendingConversion,
                                        onSelectFolder = viewModel::moveToFolder,
                                        onLongPressFolder = viewModel::showFolderMenu,
                                        onCreateNewAlbum = viewModel::showAddTargetFolderDialog,
                                        onToggleExpansion = viewModel::toggleFolderBarExpansion,
                                        onShowSummary = viewModel::showSummarySheet,
                                        onUndo = viewModel::revertLastChange,
                                        onSkip = viewModel::handleSkip,
                                        onKeep = viewModel::keepCurrentItem,
                                        onDelete = viewModel::deleteCurrentItem,
                                        onShare = viewModel::shareCurrentItem,
                                        onOpen = viewModel::openCurrentItem,
                                        onMoveToEdit = viewModel::moveToEditFolder,
                                        onScreenshot = { viewModel.addScreenshotChange(exoPlayer.currentPosition * 1000) },
                                        onTrace = viewModel::traceCurrentItem,
                                        actionBarLayout = actionBarLayout,
                                        onMoveActionBarItem = { from, to -> actionBarLayout = ActionBarLayout.moveAction(actionBarLayout, from, to) },
                                        onActionBarDragFinished = { if (actionBarLayout != storedActionBarLayout) viewModel.setActionBarLayout(actionBarLayout) },
                                        // Fix 7: follow the stored preference instead of forcing a layout,
                                        // so the horizontal/vertical setting finally does something here.
                                        layout = folderBarLayout,
                                        folderName = if (folderNameLayout == FolderNameLayout.BELOW) uiState.currentItem!!.bucketName else null
                                    )
                                }
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                MainContent(
                                    modifier = Modifier
                                        .weight(1f)
                                        .zIndex(1f),
                                    currentItem = uiState.currentItem!!,
                                    nextItem = nextItem,
                                    hasThirdCard = hasThirdCard,
                                    exoPlayer = exoPlayer,
                                    imageLoader = viewModel.imageLoader,
                                    gifImageLoader = viewModel.gifImageLoader,
                                    onSwipeLeft = viewModel::handleSwipeLeft,
                                    onSwipeRight = viewModel::handleSwipeRight,
                                    onSwipeDown = viewModel::handleSwipeDown,
                                    onLongPress = viewModel::showMediaItemMenu,
                                    hideFilename = uiState.hideFilename,
                                    invertSwipe = invertSwipe,
                                    sensitivity = swipeSensitivity,
                                    swipeDownAction = swipeDownAction,
                                    videoPlaybackSpeed = uiState.videoPlaybackSpeed,
                                    onSetVideoPlaybackSpeed = viewModel::setPlaybackSpeed,
                                    isVideoMuted = uiState.isVideoMuted,
                                    onToggleMute = {
                                        val hasAudio = exoPlayer.currentTracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
                                        viewModel.toggleMute(hasAudio)
                                    },
                                    onTap = {
                                        if (it.isVideo) {
                                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        }
                                    },
                                    isPendingConversion = uiState.isCurrentItemPendingConversion,
                                    screenshotDeletesVideo = screenshotDeletesVideo,
                                    folderNameLayout = folderNameLayout,
                                    fullScreenSwipe = uiState.fullScreenSwipe,
                                    isNewExternal = uiState.currentItemIsNewExternal,
                                    videoPlaybackFailed = videoPlaybackFailed
                                )
                                BottomFolderBar(
                                    targetFolders = uiState.targetFolders,
                                    compactFoldersView = uiState.compactFoldersView,
                                    isFolderBarExpanded = uiState.isFolderBarExpanded,
                                    onSetExpanded = viewModel::setFolderBarExpanded,
                                    currentTheme = uiState.currentTheme,
                                    useLegacyFolderIcons = uiState.useLegacyFolderIcons,
                                    pendingChangesCount = uiState.pendingChanges.size,
                                    currentItem = uiState.currentItem,
                                    targetFavorites = uiState.targetFavorites,
                                    isSkipButtonHidden = uiState.isSkipButtonHidden,
                                    isCurrentItemPendingConversion = uiState.isCurrentItemPendingConversion,
                                    onSelectFolder = viewModel::moveToFolder,
                                    onLongPressFolder = viewModel::showFolderMenu,
                                    onCreateNewAlbum = viewModel::showAddTargetFolderDialog,
                                    onToggleExpansion = viewModel::toggleFolderBarExpansion,
                                    onShowSummary = viewModel::showSummarySheet,
                                    onUndo = viewModel::revertLastChange,
                                    onSkip = viewModel::handleSkip,
                                    onKeep = viewModel::keepCurrentItem,
                                    onDelete = viewModel::deleteCurrentItem,
                                    onShare = viewModel::shareCurrentItem,
                                    onOpen = viewModel::openCurrentItem,
                                    onMoveToEdit = viewModel::moveToEditFolder,
                                    onScreenshot = { viewModel.addScreenshotChange(exoPlayer.currentPosition * 1000) },
                                    onTrace = viewModel::traceCurrentItem,
                                    actionBarLayout = actionBarLayout,
                                    onMoveActionBarItem = { from, to -> actionBarLayout = ActionBarLayout.moveAction(actionBarLayout, from, to) },
                                    onActionBarDragFinished = { if (actionBarLayout != storedActionBarLayout) viewModel.setActionBarLayout(actionBarLayout) },
                                    layout = folderBarLayout,
                                    folderName = if (folderNameLayout == FolderNameLayout.BELOW) uiState.currentItem!!.bucketName else null
                                )
                            }
                        }
                    }
                    uiState.isSortingComplete && uiState.pendingChanges.isEmpty() -> {
                        val rememberProcessedMedia by viewModel.rememberProcessedMedia.collectAsState()
                        if (uiState.taskId > 0L) {
                            // A task run ends on its own screen. Opening a finished task must never
                            // require resetting progress: the panel offers read-only entries into
                            // the kept / processed / all / skipped photos through the jump sheet.
                            TaskCompletedPanel(
                                taskTitle = uiState.taskTitle,
                                processedCount = uiState.processedCount,
                                totalCount = uiState.totalCount,
                                skippedCount = uiState.sessionSkippedMediaIds.size,
                                summary = uiState.completedReviewSummary,
                                onBrowse = viewModel::startCompletedReview,
                                onReviewSkipped = viewModel::reviewSkippedItems,
                                onBackToTaskList = onNavigateUp,
                                onClose = { (appContext as? Activity)?.finish() }
                            )
                        } else {
                            AlreadyOrganizedDialog(
                                onSelectNewFolders = onNavigateUpAndReset,
                                showResetHistoryButton = rememberProcessedMedia,
                                onResetHistory = viewModel::resetProcessedMedia,
                                onResetSingleFolderHistory = viewModel::showForgetMediaInFolderDialog,
                                skippedCount = uiState.sessionSkippedMediaIds.size,
                                onReviewSkipped = viewModel::reviewSkippedItems,
                                onClose = { (appContext as? Activity)?.finish() }
                            )
                        }
                    }
                    else -> {
                        NoMoreItemsMessage(
                            pendingChanges = uiState.pendingChanges,
                            onShowSummarySheet = viewModel::showSummarySheet
                        )
                    }
                }
            // Photos that appeared in the album while the task was open. With the manual strategy
            // they wait here until the user pulls them into the queue.
            if (uiState.pendingExternalNewMedia.isNotEmpty()) {
                ExternalNewMediaBanner(
                    count = uiState.pendingExternalNewMedia.size,
                    onAccept = viewModel::acceptPendingExternalNewMedia,
                    onDismiss = viewModel::dismissPendingExternalNewMedia,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
            // Plan A-1: the batch that came back after the process was killed. Non-modal by design -
            // the user can keep swiping, and the strip disappears by itself once the batch is gone.
            if (uiState.isRecoveryBannerVisible) {
                PendingRecoveryBanner(
                    pendingCount = uiState.recoveredPendingCount,
                    deleteCount = uiState.recoveredDeleteCount,
                    moveCount = uiState.recoveredMoveCount,
                    missingMoveTargetCount = uiState.recoveredMissingMoveTargetCount,
                    onReview = viewModel::reviewRecoveredChanges,
                    onDiscard = viewModel::discardRecoveredChanges,
                    onDismiss = viewModel::dismissRecoveryBanner,
                    // Offset below the external-media strip, which owns the very top slot.
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(
                            horizontal = 12.dp,
                            vertical = if (uiState.pendingExternalNewMedia.isNotEmpty()) 66.dp else 8.dp
                        )
                )
            }
            if (uiState.showAddTargetFolderDialog) {
                AddTargetFolderDialog(
                    folderSearchState = folderSearchState,
                    addFolderFocusTarget = addFolderFocusTarget,
                    addFavoriteToTargetByDefault = addFavoriteToTargetByDefault,
                    hintOnExistingFolderName = hintOnExistingFolderName,
                    currentItemPath = uiState.currentItem?.id,
                    targetFavorites = uiState.targetFavorites,
                    onDismissRequest = viewModel::dismissAddTargetFolderDialog,
                    onSearchQueryChange = viewModel.folderSearchManager::updateSearchQuery,
                    onPathSelected = viewModel::onPathSelected,
                    onSearchFocusChanged = viewModel::onSearchFocusChanged,
                    onResetFolderSelection = viewModel::resetFolderSelectionToDefault,
                    onConfirm = viewModel::confirmFolderSelection
                )
            }
            if (uiState.showForgetMediaSearchDialog) {
                var showConfirmDialog by remember { mutableStateOf(false) }
                val folderToForget = folderSearchState.browsePath
                FolderSearchDialog(
                    state = folderSearchState,
                    title = stringResource(R.string.forget_sorted_media_title),
                    searchLabel = stringResource(R.string.search_folder_reset_label),
                    confirmButtonText = stringResource(R.string.forget_action),
                    autoConfirmOnSelection = false,
                    onDismiss = viewModel::dismissForgetMediaSearchDialog,
                    onQueryChanged = viewModel.folderSearchManager::updateSearchQuery,
                    onFolderSelected = viewModel::onPathSelected,
                    onConfirm = {
                        if (folderToForget != null) {
                            showConfirmDialog = true
                        }
                    }
                )
                if (showConfirmDialog && folderToForget != null) {
                    AlertDialog(
                        onDismissRequest = { showConfirmDialog = false },
                        title = { Text(stringResource(R.string.forget_confirm_title)) },
                        text = { Text(stringResource(R.string.forget_confirm_body, File(folderToForget).name)) },
                        confirmButton = {
                            Button(onClick = {
                                viewModel.forgetSortedMediaInFolder(folderToForget)
                                showConfirmDialog = false
                                viewModel.dismissForgetMediaSearchDialog()
                            }) { Text(stringResource(R.string.confirm)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showConfirmDialog = false }) { Text(stringResource(R.string.cancel)) }
                        }
                    )
                }
            }
            FolderContextMenu(
                folderMenuState = uiState.folderMenuState,
                targetFavorites = uiState.targetFavorites,
                onDismiss = viewModel::dismissFolderMenu,
                onRename = viewModel::showRenameDialog,
                onToggleFavorite = viewModel::toggleTargetFavorite,
                onRemove = viewModel::removeTargetFolder
            )
            TargetAlbumManagerHost(manager = viewModel.targetAlbumManager)
            SourceAlbumManagerHost(manager = viewModel.sourceAlbumManager)
            MediaItemContextMenu(
                isVisible = uiState.showMediaItemMenu,
                menuOffset = uiState.mediaItemMenuOffset,
                currentItem = uiState.currentItem,
                isPendingConversion = uiState.isCurrentItemPendingConversion,
                exoPlayer = exoPlayer,
                onDismiss = viewModel::dismissMediaItemMenu,
                onScreenshot = viewModel::addScreenshotChange,
                onMoveToEdit = viewModel::moveToEditFolder,
                onShare = viewModel::shareCurrentItem,
                onOpen = viewModel::openCurrentItem,
                onTrace = viewModel::traceCurrentItem
            )
        }
        if (uiState.showSummarySheet) {
            val isApplyingNow by rememberUpdatedState(uiState.isApplyingChanges)
            val sheetState = rememberModalBottomSheetState(
                skipPartiallyExpanded = skipPartialExpansion,
                confirmValueChange = { targetValue ->
                    !(targetValue == SheetValue.Hidden && isApplyingNow)
                }
            )
            val summaryListState = rememberLazyListState()
            val isAmoled = uiState.currentTheme == AppTheme.AMOLED
            val containerColor = if (isAmoled) {
                MaterialTheme.colorScheme.surface
            } else {
                BottomSheetDefaults.ContainerColor
            }
            val tonalElevation = if (isAmoled) 0.dp else BottomSheetDefaults.Elevation

            if (uiState.pendingChanges.isEmpty()) {
                LaunchedEffect(Unit) {
                    viewModel.dismissSummarySheet()
                }
            }

            ModalBottomSheet(
                onDismissRequest = { if (!isApplyingNow) viewModel.dismissSummarySheet() },
                sheetState = sheetState,
                containerColor = containerColor,
                tonalElevation = tonalElevation,
                modifier = Modifier.fillMaxWidth(),
                contentWindowInsets = { WindowInsets(0) }
            ) {
                SummarySheet(
                    pendingChanges = uiState.pendingChanges,
                    toDelete = uiState.toDelete,
                    toKeep = uiState.toKeep,
                    toConvert = uiState.toConvert,
                    groupedMoves = uiState.groupedMoves,
                    isApplyingChanges = uiState.isApplyingChanges,
                    folderIdNameMap = uiState.folderIdToNameMap,
                    onDismiss = viewModel::dismissSummarySheet,
                    onConfirm = { if (!uiState.isApplyingChanges) viewModel.applyChanges() },
                    onResetChanges = viewModel::resetPendingChanges,
                    onRevertChange = viewModel::revertChange,
                    viewMode = uiState.summaryViewMode,
                    onToggleViewMode = viewModel::toggleSummaryViewMode,
                    applyChangesButtonLabel = stringResource(R.string.apply_changes_button),
                    cancelChangesButtonLabel = stringResource(R.string.cancel_all_changes),
                    sheetScrollState = summaryListState,
                    isMaximized = uiState.useFullScreenSummarySheet,
                    newExternalPaths = uiState.newExternalPaths,
                    onApplySingleChange = viewModel::applySinglePendingChange,
                    onChangePendingAction = viewModel::updatePendingChangeAction,
                    onJumpToChange = viewModel::jumpToPendingChange,
                    actionMenuPath = uiState.summaryActionMenuPath,
                    onShowActionMenu = viewModel::showSummaryActionMenu,
                    onDismissActionMenu = viewModel::dismissSummaryActionMenu,
                    onDynamicHeightChange = { shouldBeMaximized ->
                        scope.launch {
                            if (shouldBeMaximized) {
                                if (sheetState.currentValue != SheetValue.Expanded) {
                                    sheetState.expand()
                                }
                            } else {
                                if (sheetState.currentValue == SheetValue.Expanded) {
                                    sheetState.show()
                                }
                            }
                        }
                    }
                )
            }
        }
        // ----- Phase 4: jump and search sheet -----
        if (uiState.showQueueJumpSheet) {
            val jumpSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val isAmoledSheet = uiState.currentTheme == AppTheme.AMOLED
            ModalBottomSheet(
                onDismissRequest = viewModel::dismissQueueJump,
                sheetState = jumpSheetState,
                containerColor = if (isAmoledSheet) {
                    MaterialTheme.colorScheme.surface
                } else {
                    BottomSheetDefaults.ContainerColor
                },
                tonalElevation = if (isAmoledSheet) 0.dp else BottomSheetDefaults.Elevation,
                modifier = Modifier.fillMaxWidth(),
                contentWindowInsets = { WindowInsets(0) }
            ) {
                QueueJumpSheet(
                    uiState = uiState,
                    onDismiss = viewModel::dismissQueueJump,
                    onQueryChange = viewModel::updateQueueJumpQuery,
                    onApplyDateRange = viewModel::setQueueJumpDateRange,
                    onToggleStatusFilter = viewModel::toggleQueueJumpStatusFilter,
                    onClearStatusFilters = viewModel::clearQueueJumpStatusFilters,
                    onClearAllFilters = viewModel::clearAllQueueJumpFilters,
                    onToggleOnlyExternalNew = viewModel::toggleQueueJumpOnlyExternalNew,
                    onJumpToIndex = viewModel::jumpToIndexAndDismiss,
                    onChangeSortOrder = viewModel::changeSortOrder,
                    isFilteredViewActive = uiState.isFilteredViewActive,
                    onEnterFilteredView = viewModel::enterFilteredView,
                    onExitFilteredView = viewModel::exitFilteredView
                )
            }
        }
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
}

/**
 * The always-visible "第 X / N 张" strip under the top bar.
 *
 * Doubles as the entry point to [QueueJumpSheet]: tapping anywhere on the strip opens it, and the
 * bar itself answers "how far am I" without the user having to count the photos left.
 */
@Composable
private fun FilteredViewBanner(
    spec: com.cleansweep.domain.search.QueueFilteredViewSpec,
    positionOneBased: Int,
    total: Int,
    onAdjust: () -> Unit,
    onExit: () -> Unit
) {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val fromPrefix = stringResource(R.string.queue_date_range_from)
    val toPrefix = stringResource(R.string.queue_date_range_to)
    val newOnlyLabel = stringResource(R.string.queue_filter_view_only_new_label)
    val fallbackLabel = stringResource(R.string.queue_filter_view_only_banner_label)
    val statusLabels = mapOf(
        QueueStatusFilter.UNPROCESSED to stringResource(R.string.queue_filter_view_only_status_unprocessed),
        QueueStatusFilter.KEPT to stringResource(R.string.queue_filter_view_only_status_kept),
        QueueStatusFilter.DELETE to stringResource(R.string.queue_filter_view_only_status_delete),
        QueueStatusFilter.MOVE to stringResource(R.string.queue_filter_view_only_status_move),
        QueueStatusFilter.SKIPPED to stringResource(R.string.queue_filter_view_only_status_skipped)
    )
    val filterSummary = remember(spec, statusLabels, fromPrefix, toPrefix, newOnlyLabel, fallbackLabel) {
        QueueFilteredViewPolicy.formatFilterSummary(
            spec = spec,
            statusLabels = statusLabels,
            fromPrefix = fromPrefix,
            toPrefix = toPrefix,
            newOnlyLabel = newOnlyLabel,
            fallbackLabel = fallbackLabel
        )
    }
    val progressFraction = QueueSearchHelper.progressFraction(positionOneBased, total)
    val animatedProgress by animateFloatAsState(
        targetValue = progressFraction,
        animationSpec = tween(durationMillis = 250),
        label = "filteredViewProgress"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isAmoled) {
                Color(0xFF0A1220)
            } else {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            },
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onAdjust)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.queue_filter_view_only_banner_prefix, filterSummary),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (total > 0) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = if (isAmoled) 0.28f else 0.16f)
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.queue_filter_view_only_banner_progress,
                                        positionOneBased,
                                        total
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    TextButton(
                        onClick = onAdjust,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.queue_filter_view_only_adjust),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    Surface(
                        onClick = onExit,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = if (isAmoled) 0.55f else 0.78f),
                        border = BorderStroke(
                            0.75.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.queue_filter_view_only_exit),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = stringResource(R.string.queue_filter_view_only_exit),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
                if (total > 0 && positionOneBased > 0) {
                    GradientProgressBar(
                        progress = animatedProgress,
                        height = 2.5.dp,
                        startColor = MaterialTheme.colorScheme.primary,
                        endColor = semantics.accentCyan,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun FilteredViewEmptyState(
    isZeroMatch: Boolean,
    isReviewingCompleted: Boolean,
    pendingCount: Int,
    onExitFilteredView: () -> Unit,
    onAdjustFilter: () -> Unit,
    onReviewPending: () -> Unit
) {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = if (isAmoled) MaterialTheme.semanticColors.amoledCardSurface else MaterialTheme.colorScheme.surfaceContainerLow,
            border = cardHairlineBorder(emphasized = true, accentColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isZeroMatch) Icons.Default.FilterAltOff else Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(
                        if (isZeroMatch) {
                            R.string.queue_filter_view_only_empty_title
                        } else {
                            R.string.queue_filter_view_only_done_title
                        }
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(
                        when {
                            isZeroMatch -> R.string.queue_filter_view_only_empty_message
                            isReviewingCompleted -> R.string.queue_filter_view_only_review_done_message
                            else -> R.string.queue_filter_view_only_done_message
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onExitFilteredView,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.queue_filter_view_only_exit_full),
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilledTonalButton(
                        onClick = onAdjustFilter,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.queue_filter_view_only_adjust_full), maxLines = 1)
                    }
                    if (!isReviewingCompleted && pendingCount > 0) {
                        OutlinedButton(
                            onClick = onReviewPending,
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(R.string.queue_filter_view_only_review_pending, pendingCount),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueTopProgressBar(
    uiState: SwiperUiState,
    onClick: () -> Unit
) {
    val total = uiState.allMediaItems.size
    if (total <= 0 || uiState.currentItem == null) return
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val position = uiState.currentPositionOneBased
    val counterLabel = stringResource(R.string.queue_progress_counter, position, total)
    val animatedProgress by animateFloatAsState(
        targetValue = QueueSearchHelper.progressFraction(position, total).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 300),
        label = "queueProgress"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = if (isAmoled) MaterialTheme.semanticColors.amoledCardSurface else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.92f),
            border = cardHairlineBorder(),
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .semantics {
                    contentDescription = counterLabel
                }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Text(
                        text = counterLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                GradientProgressBar(
                    progress = animatedProgress,
                    height = 6.dp,
                    startColor = MaterialTheme.colorScheme.primary,
                    endColor = semantics.accentCyan,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = stringResource(R.string.queue_jump_open),
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.queue_jump_pill_cta),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MainContent(
    modifier: Modifier = Modifier,
    currentItem: MediaItem,
    nextItem: MediaItem?,
    hasThirdCard: Boolean,
    exoPlayer: ExoPlayer,
    imageLoader: ImageLoader,
    gifImageLoader: ImageLoader,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    onSwipeDown: () -> Unit,
    onLongPress: (offset: DpOffset) -> Unit,
    hideFilename: Boolean,
    invertSwipe: Boolean,
    sensitivity: SwipeSensitivity,
    swipeDownAction: SwipeDownAction,
    videoPlaybackSpeed: Float,
    onSetVideoPlaybackSpeed: (Float) -> Unit,
    isVideoMuted: Boolean,
    onToggleMute: () -> Unit,
    onTap: (MediaItem) -> Unit,
    isPendingConversion: Boolean,
    screenshotDeletesVideo: Boolean,
    folderNameLayout: FolderNameLayout,
    fullScreenSwipe: Boolean,
    isNewExternal: Boolean = false,
    videoPlaybackFailed: Boolean = false
) {
    Column(modifier) {
        if (folderNameLayout == FolderNameLayout.ABOVE) {
            FolderNameHeader(currentItem.bucketName)
        }
        // Keying the MediaItemCard forces a full recomposition when the item ID changes,
        // preventing stale UI issues (e.g., image not updating after skip during swiping).
        key(currentItem.id) {
            MediaItemCard(
                item = currentItem,
                nextItem = nextItem,
                hasThirdCard = hasThirdCard,
                exoPlayer = exoPlayer,
                imageLoader = imageLoader,
                gifImageLoader = gifImageLoader,
                onSwipeLeft = onSwipeLeft,
                onSwipeRight = onSwipeRight,
                onSwipeDown = onSwipeDown,
                onLongPress = onLongPress,
                modifier = Modifier.weight(1f),
                hideFilename = hideFilename,
                invertSwipe = invertSwipe,
                sensitivity = sensitivity,
                swipeDownAction = swipeDownAction,
                videoPlaybackSpeed = videoPlaybackSpeed,
                onSetVideoPlaybackSpeed = onSetVideoPlaybackSpeed,
                isVideoMuted = isVideoMuted,
                onToggleMute = onToggleMute,
                onTap = onTap,
                isPendingConversion = isPendingConversion,
                screenshotDeletesVideo = screenshotDeletesVideo,
                fullScreenSwipe = fullScreenSwipe,
                isNewExternal = isNewExternal,
                videoPlaybackFailed = videoPlaybackFailed
            )
        }
    }
}

@Composable
private fun FolderNameHeader(folderName: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            border = cardHairlineBorder()
        ) {
            Text(
                text = folderName,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}


@Composable
private fun FolderContextMenu(
    folderMenuState: FolderMenuState,
    targetFavorites: Set<String>,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    if (folderMenuState is FolderMenuState.Visible) {
        val isFavorite = folderMenuState.folderPath in targetFavorites
        AppDropdownMenu(
            expanded = true,
            onDismissRequest = onDismiss,
            offset = folderMenuState.pressOffset
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.rename)) },
                onClick = {
                    onRename(folderMenuState.folderPath)
                    onDismiss()
                },
                leadingIcon = { Icon(Icons.Default.Edit, null) }
            )
            DropdownMenuItem(
                text = { Text(if (isFavorite) stringResource(R.string.unfavorite) else stringResource(R.string.favorite)) },
                onClick = {
                    onToggleFavorite(folderMenuState.folderPath)
                    onDismiss()
                },
                leadingIcon = { Icon(Icons.Default.Star, null) }
            )
            AppMenuDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.remove_from_bar), color = MaterialTheme.colorScheme.error) },
                onClick = {
                    onRemove(folderMenuState.folderPath)
                    onDismiss()
                },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) }
            )
        }
    }
}

private fun formatFileSize(size: Long): String {
    if (size <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(size.toDouble()) / log10(1024.0)).toInt()
    val formatter = DecimalFormat("#,##0.#")
    return formatter.format(size / 1024.0.pow(digitGroups.toDouble())) + " " + units[digitGroups]
}

@Composable
private fun MediaItemContextMenu(
    isVisible: Boolean,
    menuOffset: DpOffset,
    currentItem: MediaItem?,
    isPendingConversion: Boolean,
    exoPlayer: ExoPlayer,
    onDismiss: () -> Unit,
    onScreenshot: (Long) -> Unit,
    onMoveToEdit: () -> Unit,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    onTrace: () -> Unit
) {
    val appContext = LocalContext.current
    val copiedString = stringResource(R.string.filename_copied)

    if (isVisible && currentItem != null) {
        AppDropdownMenu(
            expanded = true,
            onDismissRequest = onDismiss,
            offset = menuOffset
        ) {
            DropdownMenuItem(
                text = {
                    Column {
                        Text(
                            currentItem.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            stringResource(R.string.file_size_label, formatFileSize(currentItem.size)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                onClick = {
                    val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("Filename", currentItem.displayName)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(appContext, copiedString, Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            )
            AppMenuDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.move_to_to_edit)) },
                leadingIcon = { Icon(Icons.Default.Edit, null) },
                onClick = onMoveToEdit
            )
            if (currentItem.isVideo) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.screenshot)) },
                    leadingIcon = { Icon(Icons.Default.Image, null) },
                    onClick = {
                        val timestampMicros = exoPlayer.currentPosition * 1000
                        onScreenshot(timestampMicros)
                    },
                    enabled = !isPendingConversion
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.share)) },
                onClick = onShare,
                leadingIcon = { Icon(Icons.Default.Share, null) }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.open_with)) },
                onClick = onOpen,
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) }
            )
            // Image-only, like the action-bar button: the tracer indexes still pictures.
            if (!currentItem.isVideo) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.trace_source)) },
                    onClick = onTrace,
                    leadingIcon = { Icon(Icons.Default.TravelExplore, null) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ControlBar(
    isExpanded: Boolean,
    showExpandButton: Boolean,
    hasPendingChanges: Boolean,
    pendingChangesCount: Int,
    isSkipButtonHidden: Boolean,
    isVideo: Boolean,
    isPendingConversion: Boolean,
    actionBarLayout: ActionBarConfig,
    onToggleExpansion: () -> Unit,
    onCreateNewAlbum: () -> Unit,
    onShowSummary: () -> Unit,
    onUndo: () -> Unit,
    onSkip: () -> Unit,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    onMoveToEdit: () -> Unit,
    onScreenshot: () -> Unit,
    onMoveActionBarItem: (SwiperBarAction, SwiperBarAction) -> Unit,
    onActionBarDragFinished: () -> Unit,
    onTrace: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val slotBounds = remember { mutableStateMapOf<SwiperBarAction, Rect>() }
    var draggingAction by remember { mutableStateOf<SwiperBarAction?>(null) }
    var pointerRoot by remember { mutableStateOf(Offset.Zero) }
    var dragDownInNode by remember { mutableStateOf(Offset.Zero) }

    // Undo keeps its old "only while there is something to undo" behaviour, but that is decided
    // here rather than in the stored layout: the button must never lose its slot.
    val visiblePrimary = ActionBarLayout
        .visiblePrimaryRow(actionBarLayout, isSkipButtonHidden, isVideo)
        .filter { it != SwiperBarAction.UNDO || hasPendingChanges }
    val visibleTools = ActionBarLayout.visibleToolRow(actionBarLayout, isSkipButtonHidden, isVideo)

    val startDrag: (SwiperBarAction, Rect, Offset) -> Unit = { action, bounds, down ->
        pointerRoot = bounds.topLeft + down
        dragDownInNode = down
        draggingAction = action
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    val dragBy: (SwiperBarAction, Offset) -> Unit = { action, delta ->
        pointerRoot += delta
        val hovered = visiblePrimary.firstOrNull { candidate ->
            candidate != action && slotBounds[candidate]?.contains(pointerRoot) == true
        } ?: visibleTools.firstOrNull { candidate ->
            candidate != action && slotBounds[candidate]?.contains(pointerRoot) == true
        }
        if (hovered != null) {
            onMoveActionBarItem(action, hovered)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val endDrag: () -> Unit = {
        if (draggingAction != null) {
            draggingAction = null
            onActionBarDragFinished()
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // ----- Row 1: the decision row, always visible -----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            visiblePrimary.forEach { action ->
                // key(action) is load-bearing: without it a reorder re-uses the composition slot for
                // a neighbouring action and the in-flight pointerInput(action) restarts, which
                // cancels the drag mid-gesture and reports a finished drag on every hover.
                key(action) {
                    DraggableActionSlot(
                        action = action,
                        isDragging = draggingAction == action,
                        pointerRoot = pointerRoot,
                        dragDownInNode = dragDownInNode,
                        slotBounds = slotBounds,
                        onBoundsChange = { slotAction, bounds -> slotBounds[slotAction] = bounds },
                        onDragStart = startDrag,
                        onDragDelta = dragBy,
                        onDragEnd = endDrag
                    ) {
                        ActionBarItemButton(
                            action = action,
                            compact = false,
                            enabled = true,
                            pendingChangesCount = pendingChangesCount,
                            onCreateNewAlbum = onCreateNewAlbum,
                            onShowSummary = onShowSummary,
                            onUndo = onUndo,
                            onSkip = onSkip,
                            onKeep = onKeep,
                            onDelete = onDelete,
                            onShare = onShare,
                            onOpen = onOpen,
                            onMoveToEdit = onMoveToEdit,
                            onScreenshot = onScreenshot,
                            onTrace = onTrace
                        )
                    }
                }
            }
        }

        // ----- Row 2: compact quick tools, previously buried in the long-press menu -----
        val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
        Surface(
            shape = CircleShape,
            color = if (isAmoled) MaterialTheme.semanticColors.amoledElevatedPill else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.8f),
            border = cardHairlineBorder(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 3.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                visibleTools.forEach { action ->
                    // See the decision row above: the key keeps the dragged slot's pointerInput alive
                    // while its position in the list changes.
                    key(action) {
                        DraggableActionSlot(
                            action = action,
                            isDragging = draggingAction == action,
                            pointerRoot = pointerRoot,
                            dragDownInNode = dragDownInNode,
                            slotBounds = slotBounds,
                            onBoundsChange = { slotAction, bounds -> slotBounds[slotAction] = bounds },
                            onDragStart = startDrag,
                            onDragDelta = dragBy,
                            onDragEnd = endDrag
                        ) {
                            ActionBarItemButton(
                                action = action,
                                compact = true,
                                enabled = !(action == SwiperBarAction.SCREENSHOT && isPendingConversion),
                                pendingChangesCount = pendingChangesCount,
                                onCreateNewAlbum = onCreateNewAlbum,
                                onShowSummary = onShowSummary,
                                onUndo = onUndo,
                                onSkip = onSkip,
                                onKeep = onKeep,
                                onDelete = onDelete,
                                onShare = onShare,
                                onOpen = onOpen,
                                onMoveToEdit = onMoveToEdit,
                                onScreenshot = onScreenshot,
                                onTrace = onTrace
                            )
                        }
                    }
                }
                if (showExpandButton) {
                    val rotationAngle by animateFloatAsState(
                        targetValue = if (isExpanded) 180f else 0f,
                        label = "expand_icon_rotation"
                    )
                    val contentDesc = if (isExpanded) stringResource(R.string.collapse) else stringResource(R.string.expand)
                    CompactToolButton(
                        icon = { Icon(Icons.Default.KeyboardArrowUp, null, modifier = Modifier.rotate(rotationAngle)) },
                        label = contentDesc,
                        onClick = onToggleExpansion
                    )
                }
            }
        }
    }
}

/**
 * One draggable slot of the action bar.
 *
 * The slot registers its own bounds so the drag hit test can work in root coordinates, and while it
 * is dragged it floats above its neighbours with a lift, a highlight ring and a slight scale-up.
 */
@Composable
private fun DraggableActionSlot(
    action: SwiperBarAction,
    isDragging: Boolean,
    pointerRoot: Offset,
    dragDownInNode: Offset,
    slotBounds: Map<SwiperBarAction, Rect>,
    onBoundsChange: (SwiperBarAction, Rect) -> Unit,
    onDragStart: (SwiperBarAction, Rect, Offset) -> Unit,
    onDragDelta: (SwiperBarAction, Offset) -> Unit,
    onDragEnd: () -> Unit,
    content: @Composable () -> Unit
) {
    // The pointerInput block outlives a single recomposition (its key is only the action), so the
    // callbacks are read through rememberUpdatedState and never capture a stale list of slots.
    val currentBoundsChange by rememberUpdatedState(onBoundsChange)
    val currentDragStart by rememberUpdatedState(onDragStart)
    val currentDragDelta by rememberUpdatedState(onDragDelta)
    val currentDragEnd by rememberUpdatedState(onDragEnd)
    val boundsRef by rememberUpdatedState(slotBounds)
    Box(
        modifier = Modifier
            .zIndex(if (isDragging) 10f else 0f)
            .onGloballyPositioned { coordinates ->
                currentBoundsChange(
                    action,
                    Rect(
                        offset = coordinates.localToWindow(Offset.Zero),
                        size = Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat())
                    )
                )
            }
            .pointerInput(action) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { down ->
                        val bounds = boundsRef[action] ?: Rect.Zero
                        currentDragStart(action, bounds, down)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentDragDelta(action, dragAmount)
                    },
                    onDragEnd = { currentDragEnd() },
                    onDragCancel = { currentDragEnd() }
                )
            }
            .graphicsLayer {
                if (isDragging) {
                    scaleX = 1.12f
                    scaleY = 1.12f
                    shadowElevation = 12.dp.toPx()
                    val base = slotBounds[action]?.topLeft ?: Offset.Zero
                    translationX = pointerRoot.x - base.x - dragDownInNode.x
                    translationY = pointerRoot.y - base.y - dragDownInNode.y
                }
            },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * The one and only button renderer for a [SwiperBarAction].
 *
 * The `when` blocks below are fully exhaustive on purpose. The bar used to have two renderers -
 * one for the decision row and one for the tool row - each ending in an `else` that fell back to
 * "Review Changes" or "Add Target Folder". That is fine only while every action stays in the row it
 * was designed for, and the whole point of the draggable bar is that it does not: dragging "Open
 * with" up to the decision row used to paint a second, identical "Review Changes" button in its
 * place. Every action now renders its own icon, label and click behaviour in either row; the row
 * only decides the icon size through [compact].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionBarItemButton(
    action: SwiperBarAction,
    compact: Boolean,
    enabled: Boolean,
    pendingChangesCount: Int,
    onCreateNewAlbum: () -> Unit,
    onShowSummary: () -> Unit,
    onUndo: () -> Unit,
    onSkip: () -> Unit,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    onMoveToEdit: () -> Unit,
    onScreenshot: () -> Unit,
    onTrace: () -> Unit
) {
    val labelRes = when (action) {
        SwiperBarAction.DELETE -> R.string.delete_item
        SwiperBarAction.UNDO -> R.string.undo_last_action
        SwiperBarAction.KEEP -> R.string.keep_item
        SwiperBarAction.SKIP -> R.string.skip_item
        SwiperBarAction.SUMMARY -> R.string.review_changes
        SwiperBarAction.SHARE -> R.string.share
        SwiperBarAction.OPEN -> R.string.open_with
        SwiperBarAction.MOVE_TO_EDIT -> R.string.move_to_to_edit
        SwiperBarAction.SCREENSHOT -> R.string.video_frame_grab
        SwiperBarAction.ADD_FOLDER -> R.string.add_target_folder
        SwiperBarAction.TRACE_SOURCE -> R.string.trace_source
    }
    val onClick: () -> Unit = when (action) {
        SwiperBarAction.DELETE -> onDelete
        SwiperBarAction.UNDO -> onUndo
        SwiperBarAction.KEEP -> onKeep
        SwiperBarAction.SKIP -> onSkip
        SwiperBarAction.SUMMARY -> onShowSummary
        SwiperBarAction.SHARE -> onShare
        SwiperBarAction.OPEN -> onOpen
        SwiperBarAction.MOVE_TO_EDIT -> onMoveToEdit
        SwiperBarAction.SCREENSHOT -> onScreenshot
        SwiperBarAction.ADD_FOLDER -> onCreateNewAlbum
        SwiperBarAction.TRACE_SOURCE -> onTrace
    }
    // Summary carries its live pending count in the accessibility label, exactly as before.
    val contentDescription = if (action == SwiperBarAction.SUMMARY) {
        stringResource(R.string.pending_items_label, pendingChangesCount)
    } else {
        stringResource(labelRes)
    }
    val icon: @Composable () -> Unit = {
        when (action) {
            SwiperBarAction.DELETE -> Icon(Icons.Default.Delete, contentDescription)
            SwiperBarAction.UNDO -> Icon(Icons.AutoMirrored.Filled.Undo, contentDescription)
            SwiperBarAction.KEEP -> Icon(Icons.Default.Check, contentDescription)
            SwiperBarAction.SKIP -> Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription)
            SwiperBarAction.SUMMARY -> Icon(Icons.Default.Preview, contentDescription)
            SwiperBarAction.SHARE -> Icon(Icons.Default.Share, contentDescription)
            SwiperBarAction.OPEN -> Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription)
            SwiperBarAction.MOVE_TO_EDIT -> Icon(Icons.Default.Edit, contentDescription)
            SwiperBarAction.SCREENSHOT -> Icon(Icons.Default.Image, contentDescription)
            SwiperBarAction.ADD_FOLDER -> Icon(Icons.Default.CreateNewFolder, contentDescription)
            SwiperBarAction.TRACE_SOURCE -> Icon(Icons.Default.TravelExplore, contentDescription)
        }
    }
    val semantics = MaterialTheme.semanticColors
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val isHeroAction = action == SwiperBarAction.KEEP || action == SwiperBarAction.DELETE
    // Destructive and confirming decisions keep their filled weight wherever they are dropped; the
    // rest stay quiet tonal/icon buttons so a tool dragged into the decision row does not shout.
    val containerColor = when (action) {
        SwiperBarAction.DELETE -> semantics.deleteContainer
        SwiperBarAction.KEEP -> semantics.keepStrong
        else -> if (!compact) {
            if (isAmoled) semantics.amoledElevatedPill else MaterialTheme.colorScheme.surfaceContainerHigh
        } else null
    }
    val contentColor = when (action) {
        SwiperBarAction.DELETE -> semantics.delete
        SwiperBarAction.KEEP -> Color.White
        else -> if (!compact) MaterialTheme.colorScheme.onSurface else null
    }
    val borderStroke = when {
        action == SwiperBarAction.DELETE -> BorderStroke(1.dp, semantics.delete.copy(alpha = 0.36f))
        action == SwiperBarAction.KEEP -> BorderStroke(1.dp, semantics.keepBorder.copy(alpha = 0.38f))
        !compact -> cardHairlineBorder()
        else -> null
    }
    val buttonSize = when {
        compact -> 36.dp
        isHeroAction -> 50.dp
        else -> 42.dp
    }

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            positioning = TooltipAnchorPosition.Above,
            spacingBetweenTooltipAndAnchor = 4.dp
        ),
        tooltip = { PlainTooltip { Text(stringResource(labelRes)) } },
        state = rememberTooltipState()
    ) {
        val button: @Composable () -> Unit = {
            if (containerColor != null && contentColor != null) {
                Surface(
                    onClick = onClick,
                    enabled = enabled,
                    shape = CircleShape,
                    color = containerColor,
                    contentColor = contentColor,
                    border = borderStroke,
                    shadowElevation = if (isHeroAction && !isAmoled) 3.dp else 0.dp,
                    modifier = Modifier.size(buttonSize)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        icon()
                    }
                }
            } else {
                IconButton(
                    onClick = onClick,
                    enabled = enabled,
                    modifier = Modifier.size(buttonSize)
                ) {
                    icon()
                }
            }
        }
        if (action == SwiperBarAction.SUMMARY) {
            // The pending-count badge belongs to the action, not to the row it happens to sit in.
            BadgedBox(
                badge = {
                    if (pendingChangesCount > 0) {
                        Badge {
                            Text(
                                text = pendingChangesCount.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
            ) {
                button()
            }
        } else {
            button()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactToolButton(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            positioning = TooltipAnchorPosition.Above,
            spacingBetweenTooltipAndAnchor = 4.dp
        ),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState()
    ) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp)) {
            icon()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BottomFolderBar(
    targetFolders: List<Pair<String, String>>,
    compactFoldersView: Boolean,
    isFolderBarExpanded: Boolean,
    onSetExpanded: (Boolean) -> Unit,
    currentTheme: AppTheme,
    useLegacyFolderIcons: Boolean,
    pendingChangesCount: Int,
    currentItem: MediaItem?,
    targetFavorites: Set<String>,
    isSkipButtonHidden: Boolean,
    isCurrentItemPendingConversion: Boolean,
    onSelectFolder: (String) -> Unit,
    onLongPressFolder: (String, DpOffset) -> Unit,
    onCreateNewAlbum: () -> Unit,
    onToggleExpansion: () -> Unit,
    onShowSummary: () -> Unit,
    onUndo: () -> Unit,
    onSkip: () -> Unit,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    onMoveToEdit: () -> Unit,
    onScreenshot: () -> Unit,
    actionBarLayout: ActionBarConfig,
    onMoveActionBarItem: (SwiperBarAction, SwiperBarAction) -> Unit,
    onActionBarDragFinished: () -> Unit,
    layout: FolderBarLayout,
    folderName: String?,
    onTrace: () -> Unit
) {
    BoxWithConstraints {
        val containerWidth = this.maxWidth
        val containerHeight = this.maxHeight
        val folderCount = targetFolders.size
        val chipWidth = if (compactFoldersView) 60.dp else 85.dp
        val chipHeight = if (compactFoldersView) 70.dp else 100.dp
        val chipSpacingHorizontal = 8.dp
        val chipSpacingVertical = 4.dp // From FlowRow verticalArrangement

        val gridHorizontalPadding = 16.dp * 2
        val availableWidthForGrid = containerWidth - gridHorizontalPadding
        val maxChipsPerLine = (availableWidthForGrid / (chipWidth + chipSpacingHorizontal)).toInt().coerceAtLeast(1)

        val singleRowHeight = chipHeight + (chipSpacingVertical * 2)
        val contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)

        val numChipsInOneFlowRowLine = (availableWidthForGrid / (chipWidth + chipSpacingHorizontal)).toInt().coerceAtLeast(1)
        val estimatedTotalRowsForFlowRow = (folderCount + numChipsInOneFlowRowLine - 1) / numChipsInOneFlowRowLine
        val estimatedFlowRowContentHeight = (chipHeight * estimatedTotalRowsForFlowRow) + (chipSpacingVertical * (estimatedTotalRowsForFlowRow - 1)) + (contentPadding.calculateTopPadding().value + contentPadding.calculateBottomPadding().value).dp
        val showExpandButton = folderCount > maxChipsPerLine

        LaunchedEffect(folderCount, maxChipsPerLine, layout, isFolderBarExpanded, showExpandButton) {
            if (isFolderBarExpanded && !showExpandButton) {
                onSetExpanded(false)
            }
        }

        val isAmoled = currentTheme == AppTheme.AMOLED
        val barColor = if (isAmoled) MaterialTheme.semanticColors.amoledBarSurface else MaterialTheme.colorScheme.surfaceContainerLow
        val barElevation = if (isAmoled) 0.dp else 4.dp
        val barShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = barShape,
            color = barColor,
            border = cardHairlineBorder(emphasized = isAmoled),
            tonalElevation = barElevation,
            shadowElevation = if (isAmoled) 0.dp else 6.dp
        ) {
            Column(
                modifier = Modifier
                    .animateContentSize()
                    .padding(top = 4.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                if (folderName != null) {
                    FolderNameHeader(folderName)
                }

                ControlBar(
                    isExpanded = isFolderBarExpanded,
                    showExpandButton = showExpandButton,
                    hasPendingChanges = pendingChangesCount > 0,
                    pendingChangesCount = pendingChangesCount,
                    isSkipButtonHidden = isSkipButtonHidden,
                    isVideo = currentItem?.isVideo == true,
                    isPendingConversion = isCurrentItemPendingConversion,
                    actionBarLayout = actionBarLayout,
                    onMoveActionBarItem = onMoveActionBarItem,
                    onActionBarDragFinished = onActionBarDragFinished,
                    onToggleExpansion = onToggleExpansion,
                    onCreateNewAlbum = onCreateNewAlbum,
                    onShowSummary = onShowSummary,
                    onUndo = onUndo,
                    onSkip = onSkip,
                    onKeep = onKeep,
                    onDelete = onDelete,
                    onShare = onShare,
                    onOpen = onOpen,
                    onMoveToEdit = onMoveToEdit,
                    onScreenshot = onScreenshot,
                    onTrace = onTrace
                )

                if (targetFolders.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val maxContainerHeight = containerHeight * 0.4f

                    when (layout) {
                        FolderBarLayout.HORIZONTAL -> {
                            if (!isFolderBarExpanded) {
                                LazyRow(
                                    modifier = Modifier
                                        .height(singleRowHeight)
                                        .fillMaxWidth(),
                                    contentPadding = contentPadding,
                                    horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally)
                                ) {
                                    items(items = targetFolders, key = { it.first }) { (folderId, fName) ->
                                        FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                    }
                                }
                            } else {
                                val flowRowWouldOverflowMaxContainerHeight = estimatedFlowRowContentHeight > maxContainerHeight
                                if (!flowRowWouldOverflowMaxContainerHeight) {
                                    FlowRow(
                                        modifier = Modifier
                                            .heightIn(min = singleRowHeight, max = maxContainerHeight)
                                            .fillMaxWidth()
                                            .padding(contentPadding),
                                        horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(chipSpacingVertical)
                                    ) {
                                        targetFolders.forEach { (folderId, fName) ->
                                            FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                        }
                                    }
                                } else {
                                    val maxRowsInHorizontalGrid = (maxContainerHeight / (chipHeight + chipSpacingVertical)).toInt().coerceAtLeast(1)
                                    LazyHorizontalGrid(
                                        rows = GridCells.Fixed(maxRowsInHorizontalGrid),
                                        modifier = Modifier
                                            .heightIn(min = singleRowHeight, max = maxContainerHeight)
                                            .fillMaxWidth(),
                                        contentPadding = contentPadding,
                                        horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(chipSpacingVertical)
                                    ) {
                                        items(items = targetFolders, key = { it.first }) { (folderId, fName) ->
                                            FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                        }
                                    }
                                }
                            }
                        }
                        FolderBarLayout.VERTICAL -> {
                            // Fix 7: collapsed used to lock the bar to exactly one chip row, which
                            // clipped every extra row of the grid. It now starts at one row and grows
                            // up to a share of the container before the grid scrolls; expanding gives
                            // it the larger share.
                            val verticalMaxHeight = containerHeight *
                                if (isFolderBarExpanded) 0.45f else 0.28f
                            if (!isFolderBarExpanded) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = singleRowHeight, max = verticalMaxHeight)
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(contentPadding),
                                        horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(chipSpacingVertical)
                                    ) {
                                        targetFolders.forEach { (folderId, fName) ->
                                            FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                        }
                                    }
                                }
                            } else {
                                val minColumnsInExpandedGrid = maxChipsPerLine.coerceAtLeast(1)
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(minColumnsInExpandedGrid),
                                    modifier = Modifier
                                        .heightIn(min = singleRowHeight, max = verticalMaxHeight)
                                        .fillMaxWidth(),
                                    contentPadding = contentPadding,
                                    horizontalArrangement = Arrangement.spacedBy(chipSpacingHorizontal, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(chipSpacingVertical)
                                ) {
                                    items(items = targetFolders, key = { it.first }) { (folderId, fName) ->
                                        FolderChipWrapper(currentItem, compactFoldersView, folderId in targetFavorites, useLegacyFolderIcons, folderId, fName, onSelectFolder, onLongPressFolder)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun FolderChipWrapper(
    currentItem: MediaItem?,
    compactFoldersView: Boolean,
    isFavorite: Boolean,
    useLegacyFolderIcons: Boolean,
    folderId: String,
    folderName: String,
    onSelectFolder: (String) -> Unit,
    onLongPressFolder: (String, DpOffset) -> Unit
) {
    val isEnabled = remember(currentItem?.id, folderId) {
        val currentItemPath = currentItem?.id ?: return@remember true
        val parentDirectory = try {
            File(currentItemPath).parent
        } catch (e: Exception) {
            null
        }
        parentDirectory != folderId
    }

    val chipHeight = if (compactFoldersView) 70.dp else 100.dp
    val chipWidth = if (compactFoldersView) 60.dp else 85.dp
    val iconSize = if (compactFoldersView) 28.dp else 40.dp
    val density = LocalDensity.current
    var globalPosition by remember { mutableStateOf(Offset.Zero) }
    FolderChip(
        modifier = Modifier.onGloballyPositioned {
            globalPosition = it.localToWindow(Offset.Zero)
        },
        name = folderName,
        isFavorite = isFavorite,
        onClick = { onSelectFolder(folderId) },
        onLongClick = { pressOffset ->
            val absolutePressOffset = globalPosition + pressOffset
            val dpOffset = with(density) {
                DpOffset(absolutePressOffset.x.toDp(), absolutePressOffset.y.toDp())
            }
            onLongPressFolder(folderId, dpOffset)
        },
        chipWidth = chipWidth,
        chipHeight = chipHeight,
        iconSize = iconSize,
        useLegacyIcon = useLegacyFolderIcons,
        isCompact = compactFoldersView,
        isEnabled = isEnabled
    )
}

@Composable
private fun FolderChip(
    modifier: Modifier = Modifier,
    name: String,
    onClick: () -> Unit,
    onLongClick: (Offset) -> Unit,
    isFavorite: Boolean,
    chipWidth: Dp,
    chipHeight: Dp,
    iconSize: Dp,
    useLegacyIcon: Boolean,
    isCompact: Boolean,
    isEnabled: Boolean = true
) {
    val alpha = if (isEnabled) 1f else 0.45f
    val color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
    val contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    val textStyle = if (isCompact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    val iconShape = RoundedCornerShape(if (isCompact) 11.dp else 15.dp)
    Column(
        modifier = modifier
            .width(chipWidth)
            .height(chipHeight)
            .graphicsLayer(alpha = alpha)
            .pointerInput(onClick, onLongClick, isEnabled) {
                detectTapGestures(
                    onLongPress = { offset -> onLongClick(offset) },
                    onTap = { if (isEnabled) onClick() }
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(iconSize)
                    .clip(iconShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                color,
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            )
                        )
                    )
                    .border(
                        width = 0.85.dp,
                        color = if (isFavorite) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        },
                        shape = iconShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (useLegacyIcon) {
                    Text(
                        text = name
                            .take(1)
                            .uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = contentColor
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = name,
                        tint = contentColor,
                        modifier = Modifier.size(iconSize * 0.56f)
                    )
                }
            }
            if (isFavorite) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 4.dp, y = 4.dp)
                        .size(iconSize / 2.1f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = stringResource(R.string.favorite),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(iconSize / 3.4f)
                    )
                }
            }
        }
        Text(
            text = name,
            style = textStyle,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Banner that offers photos found outside the app.
 *
 * [ExternalNewMediaStrategy.PROMPT_MANUAL] stages new photos instead of touching the queue while
 * the user is working, so this strip is the only way they enter the task.
 */
@Composable
private fun ExternalNewMediaBanner(
    count: Int,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.NewReleases,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
            }
            Text(
                text = stringResource(R.string.external_new_media_banner_title, count),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            )
            FilledTonalButton(
                onClick = onAccept,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Text(
                    stringResource(R.string.external_new_media_banner_action),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.close),
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

/**
 * Plan A-1: the non-modal strip that reports a batch restored after the process was killed.
 *
 * It exists because the alternative - dropping the batch silently - was the bug, and because the
 * alternative of a modal dialog would block the very screen the user just reopened. So it is a
 * Material 3 surface in the strip position (the same slot [ExternalNewMediaBanner] uses), with the
 * two actions the user needs: look at the batch, or throw it away.
 *
 * A zero [pendingCount] with a non-zero [missingMoveTargetCount] is a legitimate state: every
 * restored change was invalidated because its destination album is gone, and only the explanation
 * is left to show. In that case "review" is meaningless, so only "discard" is offered.
 */
@Composable
private fun PendingRecoveryBanner(
    pendingCount: Int,
    deleteCount: Int,
    moveCount: Int,
    missingMoveTargetCount: Int,
    onReview: () -> Unit,
    onDiscard: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        shadowElevation = 4.dp
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp)
                ) {
                    if (pendingCount > 0) {
                        Text(
                            text = stringResource(
                                R.string.pending_recovery_banner_title,
                                pendingCount,
                                deleteCount,
                                moveCount
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (missingMoveTargetCount > 0) {
                        if (pendingCount > 0) Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = pluralStringResource(
                                R.plurals.pending_recovery_banner_missing_target,
                                missingMoveTargetCount,
                                missingMoveTargetCount
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.close),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDiscard,
                    shape = CircleShape
                ) {
                    Text(stringResource(R.string.pending_recovery_banner_discard))
                }
                if (pendingCount > 0) {
                    Button(
                        onClick = onReview,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text(
                            stringResource(R.string.pending_recovery_banner_review),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

/**
 * The pill badge that marks a photo as "added outside the app".
 *
 * Deliberately a solid high-contrast surface rather than a translucent overlay, so it stays
 * readable over a bright photo without covering the subject of the frame.
 */
@Composable
private fun NewExternalBadge(modifier: Modifier = Modifier) {
    val badgeDescription = stringResource(R.string.external_new_media_badge_desc)
    Surface(
        modifier = modifier.semantics { contentDescription = badgeDescription },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.25f)),
        shadowElevation = 4.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.external_new_media_badge),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaItemCard(
    item: MediaItem,
    nextItem: MediaItem? = null,
    hasThirdCard: Boolean = false,
    exoPlayer: ExoPlayer,
    imageLoader: ImageLoader,
    gifImageLoader: ImageLoader,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    onSwipeDown: () -> Unit,
    onLongPress: (offset: DpOffset) -> Unit,
    onTap: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    hideFilename: Boolean = false,
    invertSwipe: Boolean = false,
    sensitivity: SwipeSensitivity,
    swipeDownAction: SwipeDownAction,
    videoPlaybackSpeed: Float,
    onSetVideoPlaybackSpeed: (Float) -> Unit,
    isVideoMuted: Boolean,
    onToggleMute: () -> Unit,
    isPendingConversion: Boolean,
    screenshotDeletesVideo: Boolean,
    fullScreenSwipe: Boolean,
    isNewExternal: Boolean = false,
    videoPlaybackFailed: Boolean = false
) {
    var swipeOffsetX by remember { mutableFloatStateOf(0f) }
    var swipeOffsetY by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    var scale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    val swipeThreshold = when (sensitivity) {
        SwipeSensitivity.LOW -> with(density) { 60.dp.toPx() }
        SwipeSensitivity.MEDIUM -> with(density) { 80.dp.toPx() }
        SwipeSensitivity.HIGH -> with(density) { 140.dp.toPx() }
    }
    // Make swipe down slightly easier to trigger than horizontal swipes
    val swipeDownThreshold = swipeThreshold * 0.8f
    val currentSwipeThreshold by rememberUpdatedState(swipeThreshold)
    val currentSwipeDownThreshold by rememberUpdatedState(swipeDownThreshold)
    val currentOnSwipeLeft by rememberUpdatedState(onSwipeLeft)
    val currentOnSwipeRight by rememberUpdatedState(onSwipeRight)
    val currentOnSwipeDown by rememberUpdatedState(onSwipeDown)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentSwipeDownAction by rememberUpdatedState(swipeDownAction)
    val currentItemRef by rememberUpdatedState(item)

    val rotation = (swipeOffsetX / 30).coerceIn(-6f, 6f)
    val animatedOffsetX by animateFloatAsState(targetValue = swipeOffsetX, label = "offsetX", animationSpec = tween(durationMillis = 150))
    val animatedOffsetY by animateFloatAsState(targetValue = swipeOffsetY, label = "offsetY", animationSpec = tween(durationMillis = 150))
    val animatedScale by animateFloatAsState(targetValue = scale, label = "scale")
    val animatedPanOffset by animateOffsetAsState(targetValue = panOffset, label = "panOffset")

    val leftBorderAlpha = if (swipeOffsetX < 0) (abs(swipeOffsetX) / swipeThreshold).coerceIn(0f, 1f) else 0f
    val rightBorderAlpha = if (swipeOffsetX > 0) (swipeOffsetX / swipeThreshold).coerceIn(0f, 1f) else 0f
    val downProgress = if (swipeOffsetY > 0 && swipeDownAction != SwipeDownAction.NONE) {
        (swipeOffsetY / swipeDownThreshold).coerceIn(0f, 1f)
    } else 0f
    val semantics = MaterialTheme.semanticColors
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val keepTone = semantics.keepStrong
    val deleteTone = semantics.deleteStrong
    val leftIsKeep = invertSwipe
    val leftColor = if (leftIsKeep) keepTone else deleteTone
    val rightColor = if (leftIsKeep) deleteTone else keepTone
    var globalPosition by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(item.id) {
        scale = 1f
        panOffset = Offset.Zero
        swipeOffsetX = 0f
        swipeOffsetY = 0f
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(8.dp)
    ) {
        val maxCardWidth = this.maxWidth * 0.98f
        val maxCardHeight = this.maxHeight * 0.9f
        val cardAspectRatio = if (item.height > 0 && item.width > 0) {
            item.width.toFloat() / item.height.toFloat()
        } else {
            1.0f
        }
        val widthByHeight = maxCardHeight * cardAspectRatio
        val heightByWidth = maxCardWidth / cardAspectRatio
        val (cardWidth, cardHeight) = if (widthByHeight <= maxCardWidth) widthByHeight to maxCardHeight else maxCardWidth to heightByWidth

        val gestureModifier = Modifier.pointerInput(item.id, swipeDownAction, sensitivity) {
            coroutineScope {
                val gestureScope = this
                awaitEachGesture {
                    var wasDragging = false
                    var wasTransforming = false
                    var longPressFired = false

                    val down = awaitFirstDown(requireUnconsumed = true)
                    val longPressJob = gestureScope.launch {
                        delay(viewConfiguration.longPressTimeoutMillis)
                        longPressFired = true
                        if (scale > 1f) {
                            scale = 1f
                            panOffset = Offset.Zero
                        } else {
                            val dpOffset = with(density) {
                                DpOffset(globalPosition.x.toDp() + down.position.x.toDp(), globalPosition.y.toDp() + down.position.y.toDp())
                            }
                            currentOnLongPress(dpOffset)
                        }
                    }

                    do {
                        val event = awaitPointerEvent()
                        val anyPressed = event.changes.any { it.pressed }

                        if (event.changes.size > 1) {
                            longPressJob.cancel()
                            wasTransforming = true
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = scale * zoom

                            if (newScale < 1f) {
                                scale = 1f
                                panOffset = Offset.Zero
                            } else {
                                scale = newScale.coerceIn(1f, 5f)
                                if (scale > 1f) {
                                    val xMax = (cardWidth.toPx() * (scale - 1)) / 2
                                    val yMax = (cardHeight.toPx() * (scale - 1)) / 2
                                    // `calculatePan()` is already in screen coordinates; do not multiply by `scale`.
                                    panOffset = Offset(
                                        x = (panOffset.x + pan.x).coerceIn(-xMax, xMax),
                                        y = (panOffset.y + pan.y).coerceIn(-yMax, yMax)
                                    )
                                }
                            }
                            event.changes.forEach { it.consume() }
                        } else if (!wasTransforming) {
                            val change = event.changes.first()
                            val dragAmount = change.positionChange()

                            if (scale > 1f && dragAmount != Offset.Zero) {
                                longPressJob.cancel()
                                wasDragging = true
                                val xMax = (cardWidth.toPx() * (scale - 1)) / 2
                                val yMax = (cardHeight.toPx() * (scale - 1)) / 2
                                panOffset = Offset(
                                    x = (panOffset.x + dragAmount.x).coerceIn(-xMax, xMax),
                                    y = (panOffset.y + dragAmount.y).coerceIn(-yMax, yMax)
                                )
                                change.consume()
                            } else if (dragAmount.getDistance() > viewConfiguration.touchSlop) {
                                longPressJob.cancel()
                                wasDragging = true
                                if (abs(dragAmount.x) > abs(dragAmount.y)) {
                                    swipeOffsetX += dragAmount.x
                                } else if (abs(dragAmount.y) > abs(dragAmount.x)) {
                                    if (currentSwipeDownAction != SwipeDownAction.NONE) {
                                        // Prevent dragging card upwards
                                        swipeOffsetY = (swipeOffsetY + dragAmount.y).coerceAtLeast(0f)
                                    }
                                }
                                change.consume()
                            }
                        }
                    } while (anyPressed)

                    longPressJob.cancel()

                    if (wasDragging && scale <= 1f) {
                        when {
                            swipeOffsetX < -currentSwipeThreshold -> currentOnSwipeLeft()
                            swipeOffsetX > currentSwipeThreshold -> currentOnSwipeRight()
                            swipeOffsetY > currentSwipeDownThreshold -> {
                                currentOnSwipeDown()
                                swipeOffsetY = 0f
                            }
                            else -> {
                                swipeOffsetX = 0f
                                swipeOffsetY = 0f
                            }
                        }
                    } else if (!wasTransforming && !wasDragging && !longPressFired) {
                        if (scale > 1f) {
                            scale = 1f
                            panOffset = Offset.Zero
                        } else {
                            currentOnTap(currentItemRef)
                        }
                    }
                }
            }
        }

        val frameShape = RoundedCornerShape(20.dp)
        val swipeLift = maxOf(
            (abs(animatedOffsetX) / swipeThreshold).coerceIn(0f, 1f),
            (animatedOffsetY / swipeDownThreshold).coerceIn(0f, 1f)
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (fullScreenSwipe) gestureModifier else Modifier)
        ) {
            // Stacked deck layers behind the active card for physical depth without obscuring the photo
            if (animatedScale <= 1.01f && hasThirdCard) {
                Surface(
                    shape = frameShape,
                    color = if (isAmoled) semantics.amoledCardMuted else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = cardHairlineBorder(),
                    shadowElevation = if (isAmoled) 0.dp else 1.dp,
                    modifier = Modifier
                        .width(cardWidth)
                        .height(cardHeight)
                        .align(Alignment.Center)
                        .graphicsLayer {
                            val s = 0.89f + 0.03f * swipeLift
                            scaleX = s
                            scaleY = s
                            translationY = (14.dp - 5.dp * swipeLift).toPx()
                            rotationZ = -1.8f * (1f - swipeLift * 0.4f)
                            alpha = 0.72f
                        }
                ) {}
            }

            if (animatedScale <= 1.01f && nextItem != null) {
                val nextAspectRatio = if (nextItem.height > 0 && nextItem.width > 0) {
                    nextItem.width.toFloat() / nextItem.height.toFloat()
                } else {
                    cardAspectRatio
                }
                val nextWByH = maxCardHeight * nextAspectRatio
                val nextHByW = maxCardWidth / nextAspectRatio
                val (nextCardWidth, nextCardHeight) = if (nextWByH <= maxCardWidth) {
                    nextWByH to maxCardHeight
                } else {
                    maxCardWidth to nextHByW
                }

                Surface(
                    shape = frameShape,
                    color = if (isAmoled) semantics.amoledDeckMid else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = cardHairlineBorder(),
                    shadowElevation = if (isAmoled) 0.dp else 2.dp,
                    modifier = Modifier
                        .width(nextCardWidth)
                        .height(nextCardHeight)
                        .align(Alignment.Center)
                        .graphicsLayer {
                            val s = 0.942f + 0.045f * swipeLift
                            scaleX = s
                            scaleY = s
                            translationY = (7.dp - 5.dp * swipeLift).toPx()
                            rotationZ = 1.4f * (1f - swipeLift)
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(frameShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!nextItem.isVideo) {
                            val nextLoader = if (nextItem.mimeType == "image/gif") gifImageLoader else imageLoader
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current).data(nextItem.uri).crossfade(false).build(),
                                imageLoader = nextLoader,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.Center,
                                alpha = 0.32f + 0.45f * swipeLift,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .width(cardWidth)
                    .height(cardHeight)
                    .align(Alignment.Center)
                    .onGloballyPositioned {
                        globalPosition = it.localToWindow(Offset.Zero)
                    }
                    .then(if (!fullScreenSwipe) gestureModifier else Modifier)
                    .graphicsLayer {
                        translationX = if (animatedScale > 1f) animatedPanOffset.x else animatedOffsetX
                        translationY = if (animatedScale > 1f) animatedPanOffset.y else animatedOffsetY
                        scaleX = animatedScale
                        scaleY = animatedScale
                        rotationZ = if (animatedScale > 1f) 0f else rotation
                        clip = false
                    },
            ) {
                val activeHorizontalDrag = maxOf(leftBorderAlpha, rightBorderAlpha)
                val borderColor = when {
                    leftBorderAlpha > rightBorderAlpha && leftBorderAlpha > 0.08f -> leftColor.copy(alpha = 0.35f + 0.55f * leftBorderAlpha)
                    rightBorderAlpha > leftBorderAlpha && rightBorderAlpha > 0.08f -> rightColor.copy(alpha = 0.35f + 0.55f * rightBorderAlpha)
                    downProgress > 0.08f -> semantics.move.copy(alpha = 0.35f + 0.55f * downProgress)
                    isAmoled -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f)
                }
                val borderWidth = if (activeHorizontalDrag > 0.08f || downProgress > 0.08f) {
                    (1.dp + 1.5.dp * maxOf(activeHorizontalDrag, downProgress))
                } else {
                    1.dp
                }

                Card(
                    modifier = Modifier
                        .fillMaxSize()
                        .align(Alignment.Center),
                    shape = frameShape,
                    elevation = CardDefaults.cardElevation(defaultElevation = if (isAmoled) 0.dp else 4.dp),
                    border = BorderStroke(borderWidth, borderColor),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isAmoled) semantics.amoledBarSurface else MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(frameShape)
                    ) {
                        if (item.isVideo) {
                            if (videoPlaybackFailed) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current).data(item.uri).crossfade(true).build(),
                                        imageLoader = imageLoader,
                                        contentDescription = item.displayName,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Fit,
                                        alignment = Alignment.Center
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.68f),
                                        contentColor = Color.White,
                                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.25f))
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ErrorOutline,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(R.string.video_playback_error),
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                }
                            } else {
                                VideoPlayer(
                                    exoPlayer = exoPlayer,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            val loader = if (item.mimeType == "image/gif") gifImageLoader else imageLoader
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current).data(item.uri).crossfade(true).build(),
                                imageLoader = loader,
                                contentDescription = item.displayName,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.Center
                            )
                        }
                        if (leftBorderAlpha > 0f) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val intensity = (leftBorderAlpha * 0.45f).coerceAtMost(0.45f)
                                drawRect(brush = Brush.radialGradient(0.0f to leftColor.copy(alpha = intensity), 0.25f to leftColor.copy(alpha = intensity * 0.25f), 1.0f to Color.Transparent, center = Offset(0f, size.height), radius = size.maxDimension * (0.95f + leftBorderAlpha)))
                            }
                        }
                        if (rightBorderAlpha > 0f) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val intensity = (rightBorderAlpha * 0.42f).coerceAtMost(0.42f)
                                drawRect(brush = Brush.radialGradient(0.0f to rightColor.copy(alpha = intensity), 0.25f to rightColor.copy(alpha = intensity * 0.25f), 1.0f to Color.Transparent, center = Offset(size.width, size.height), radius = size.maxDimension * (0.95f + rightBorderAlpha)))
                            }
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            // Frosted corner action stamp during swipe without obscuring the photo center
                            val activeAlpha = maxOf(leftBorderAlpha, rightBorderAlpha)
                            if (activeAlpha > 0.12f) {
                                val isSwipingLeft = leftBorderAlpha > rightBorderAlpha
                                val stampIsKeep = if (isSwipingLeft) leftIsKeep else !leftIsKeep
                                val stampColor = if (stampIsKeep) keepTone else deleteTone
                                val stampAlpha = ((activeAlpha - 0.12f) / 0.88f).coerceIn(0f, 1f) * 0.94f
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = stampColor.copy(alpha = stampAlpha),
                                    contentColor = Color.White,
                                    border = BorderStroke(1.5.dp, Color.White.copy(alpha = stampAlpha * 0.75f)),
                                    shadowElevation = 6.dp,
                                    modifier = Modifier
                                        .align(if (isSwipingLeft) Alignment.TopEnd else Alignment.TopStart)
                                        .padding(14.dp)
                                        .graphicsLayer {
                                            rotationZ = if (isSwipingLeft) 7f else -7f
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (stampIsKeep) Icons.Default.Check else Icons.Default.Delete,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(if (stampIsKeep) R.string.swipe_stamp_keep else R.string.swipe_stamp_delete),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            } else if (downProgress > 0.15f) {
                                val downLabelRes = when (swipeDownAction) {
                                    SwipeDownAction.MOVE_TO_EDIT -> R.string.move_to_to_edit
                                    SwipeDownAction.SKIP_ITEM -> R.string.skip_item
                                    SwipeDownAction.ADD_TARGET_FOLDER -> R.string.add_target_folder
                                    SwipeDownAction.SHARE -> R.string.share
                                    SwipeDownAction.OPEN_WITH -> R.string.open_with
                                    SwipeDownAction.TRACE_SOURCE -> R.string.trace_source
                                    SwipeDownAction.NONE -> R.string.action_none
                                }
                                val downIcon = when (swipeDownAction) {
                                    SwipeDownAction.MOVE_TO_EDIT -> Icons.Default.Edit
                                    SwipeDownAction.SKIP_ITEM -> Icons.AutoMirrored.Filled.ArrowForwardIos
                                    SwipeDownAction.ADD_TARGET_FOLDER -> Icons.Default.CreateNewFolder
                                    SwipeDownAction.SHARE -> Icons.Default.Share
                                    SwipeDownAction.OPEN_WITH -> Icons.AutoMirrored.Filled.OpenInNew
                                    SwipeDownAction.TRACE_SOURCE -> Icons.Default.TravelExplore
                                    SwipeDownAction.NONE -> Icons.Default.ArrowDownward
                                }
                                val downAlpha = ((downProgress - 0.15f) / 0.85f).coerceIn(0f, 1f) * 0.94f
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = semantics.moveContainer.copy(alpha = downAlpha),
                                    contentColor = semantics.onMoveContainer,
                                    border = BorderStroke(1.25.dp, semantics.move.copy(alpha = downAlpha * 0.8f)),
                                    shadowElevation = 6.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 14.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                                    ) {
                                        Icon(downIcon, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(downLabelRes),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            if (isNewExternal) {
                                // Photos that appeared outside the app keep a badge until they are
                                // dealt with, so the user can tell them apart from the original album.
                                val showConversionIcon =
                                    item.isVideo && isPendingConversion && !screenshotDeletesVideo
                                NewExternalBadge(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(
                                            start = 8.dp,
                                            top = if (showConversionIcon) 56.dp else 8.dp
                                        )
                                )
                            }
                            if (item.isVideo) {
                                val muteDesc = if (isVideoMuted) stringResource(R.string.unmute_video) else stringResource(R.string.mute_video)
                                TooltipBox(
                                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                        positioning = TooltipAnchorPosition.Above,
                                        spacingBetweenTooltipAndAnchor = 4.dp
                                    ),
                                    tooltip = { PlainTooltip { Text(muteDesc) } },
                                    state = rememberTooltipState()
                                ) {
                                    IconButton(
                                        onClick = onToggleMute,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(10.dp)
                                            .size(36.dp)
                                            .background(Color.Black.copy(alpha = 0.44f), CircleShape)
                                    ) {
                                        Icon(
                                            imageVector = if (isVideoMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                            contentDescription = muteDesc,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                if (isPendingConversion && !screenshotDeletesVideo) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(8.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.5f))
                                            .padding(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Photo,
                                            contentDescription = stringResource(R.string.pending_conversion_desc),
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                if (item.isVideo) {
                                    Surface(
                                        onClick = {
                                            val nextSpeed = when (videoPlaybackSpeed) {
                                                1.0f -> 1.5f
                                                1.5f -> 2.0f
                                                else -> 1.0f
                                            }
                                            onSetVideoPlaybackSpeed(nextSpeed)
                                        },
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.46f),
                                        contentColor = Color.White,
                                        modifier = Modifier
                                            .align(Alignment.End)
                                            .padding(end = 10.dp, bottom = 8.dp)
                                    ) {
                                        Text(
                                            "${videoPlaybackSpeed}x",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (!hideFilename) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color.Transparent,
                                                        Color.Black.copy(alpha = 0.56f)
                                                    )
                                                )
                                            )
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Black.copy(alpha = 0.54f),
                                            contentColor = Color.White,
                                            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.22f))
                                        ) {
                                            Text(
                                                text = item.displayName,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun VideoPlayer(
    exoPlayer: ExoPlayer,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val textureView = remember { TextureView(context) }
    AndroidView(
        factory = {
            textureView.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            textureView
        },
        update = { view ->
            exoPlayer.setVideoTextureView(view)
        },
        onRelease = { view ->
            exoPlayer.clearVideoTextureView(view)
        },
        modifier = modifier
    )
}

@Composable
private fun NoMoreItemsMessage(pendingChanges: List<PendingChange>, onShowSummarySheet: () -> Unit) {
    Column(modifier = Modifier
        .fillMaxSize()
        .padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.no_more_items))
        Spacer(modifier = Modifier.height(16.dp))
        if (pendingChanges.isNotEmpty()) {
            Button(onClick = onShowSummarySheet) { Text(stringResource(R.string.review_changes)) }
        }
    }
}

@Composable
private fun ErrorMessage(message: String, onRetry: () -> Unit) {
    Column(modifier = Modifier
        .fillMaxSize()
        .padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(message)
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}
/**
 * Read-only photo viewer used while looking back at a task that is already completed.
 *
 * Deliberately *not* the swipe deck: no swipe gesture, no keep/delete/move action bar, and no
 * pending-change path is reachable from here, so browsing a finished task can never rewrite its
 * decisions or progress. The user can step through photos, open the search/jump sheet (its status
 * filter was preset by the entry they tapped) or go back to the completion panel.
 */
@Composable
private fun CompletedReviewViewer(
    uiState: SwiperUiState,
    exoPlayer: ExoPlayer,
    imageLoader: ImageLoader,
    gifImageLoader: ImageLoader,
    videoPlaybackFailed: Boolean,
    onSetVideoPlaybackSpeed: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenJumpSheet: () -> Unit,
    onExit: () -> Unit
) {
    val item = uiState.currentItem ?: return
    val filteredSnap = uiState.filteredViewSnapshot
    val hasPrevious = filteredSnap?.hasPrevious ?: (uiState.currentIndex > 0)
    val hasNext = filteredSnap?.hasNext ?: (uiState.currentIndex < uiState.allMediaItems.lastIndex)
    val displayedIndex = filteredSnap?.positionOneBased ?: (uiState.currentIndex + 1)
    val displayedTotal = filteredSnap?.total ?: uiState.allMediaItems.size
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val density = LocalDensity.current
    val swipeStepPx = with(density) { 72.dp.toPx() }
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var panOffset by remember(item.id) { mutableStateOf(Offset.Zero) }
    val currentHasPrev by rememberUpdatedState(hasPrevious)
    val currentHasNext by rememberUpdatedState(hasNext)
    val currentOnPrev by rememberUpdatedState(onPrevious)
    val currentOnNext by rememberUpdatedState(onNext)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isAmoled) MaterialTheme.semanticColors.amoledCardSurface else MaterialTheme.colorScheme.surfaceContainerLow,
            border = cardHairlineBorder(emphasized = true, accentColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.task_completed_browse_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.task_completed_browse_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = onExit) {
                    Text(stringResource(R.string.back_to_task_list))
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(if (isAmoled) MaterialTheme.semanticColors.amoledBarSurface else MaterialTheme.colorScheme.surfaceContainerLowest),
            contentAlignment = Alignment.Center
        ) {
            val boxWidthPx = with(density) { maxWidth.toPx() }
            val boxHeightPx = with(density) { maxHeight.toPx() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(item.id) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = true)
                            var totalDragX = 0f
                            var wasTransforming = false
                            var wasDragging = false
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.size > 1) {
                                    wasTransforming = true
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                                    scale = newScale
                                    if (newScale <= 1f) {
                                        panOffset = Offset.Zero
                                    } else {
                                        val xMax = (boxWidthPx * (newScale - 1f)) / 2f
                                        val yMax = (boxHeightPx * (newScale - 1f)) / 2f
                                        panOffset = Offset(
                                            x = (panOffset.x + pan.x).coerceIn(-xMax, xMax),
                                            y = (panOffset.y + pan.y).coerceIn(-yMax, yMax)
                                        )
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (!wasTransforming) {
                                    val change = event.changes.first()
                                    val delta = change.positionChange()
                                    if (scale > 1f) {
                                        wasDragging = true
                                        val xMax = (boxWidthPx * (scale - 1f)) / 2f
                                        val yMax = (boxHeightPx * (scale - 1f)) / 2f
                                        panOffset = Offset(
                                            x = (panOffset.x + delta.x).coerceIn(-xMax, xMax),
                                            y = (panOffset.y + delta.y).coerceIn(-yMax, yMax)
                                        )
                                        change.consume()
                                    } else if (abs(delta.x) > abs(delta.y)) {
                                        totalDragX += delta.x
                                        if (abs(totalDragX) > viewConfiguration.touchSlop) {
                                            wasDragging = true
                                            change.consume()
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            if (scale <= 1f && wasDragging && !wasTransforming) {
                                if (totalDragX <= -swipeStepPx && currentHasNext) {
                                    currentOnNext()
                                } else if (totalDragX >= swipeStepPx && currentHasPrev) {
                                    currentOnPrev()
                                }
                            } else if (!wasDragging && !wasTransforming && scale > 1f) {
                                scale = 1f
                                panOffset = Offset.Zero
                            }
                        }
                    }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = panOffset.x
                        translationY = panOffset.y
                    },
                contentAlignment = Alignment.Center
            ) {
                if (item.isVideo) {
                    if (videoPlaybackFailed) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current).data(item.uri).crossfade(true).build(),
                                imageLoader = imageLoader,
                                contentDescription = item.displayName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.68f),
                                contentColor = Color.White
                            ) {
                                Text(
                                    text = stringResource(R.string.video_playback_error),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    } else {
                        VideoPlayer(exoPlayer = exoPlayer, modifier = Modifier.fillMaxSize())
                    }
                } else {
                    val loader = if (item.mimeType == "image/gif") gifImageLoader else imageLoader
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current).data(item.uri).crossfade(true).build(),
                        imageLoader = loader,
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            if (item.isVideo && !videoPlaybackFailed) {
                val muteDesc = if (uiState.isVideoMuted) stringResource(R.string.unmute_video) else stringResource(R.string.mute_video)
                IconButton(
                    onClick = onToggleMute,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(36.dp)
                        .background(Color.Black.copy(alpha = 0.44f), CircleShape)
                ) {
                    Icon(
                        imageVector = if (uiState.isVideoMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = muteDesc,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Surface(
                    onClick = {
                        val nextSpeed = when (uiState.videoPlaybackSpeed) {
                            1.0f -> 1.5f
                            1.5f -> 2.0f
                            else -> 1.0f
                        }
                        onSetVideoPlaybackSpeed(nextSpeed)
                    },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.46f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                ) {
                    Text(
                        "${uiState.videoPlaybackSpeed}x",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.92f),
            border = cardHairlineBorder(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                IconButton(onClick = onPrevious, enabled = hasPrevious) {
                    Icon(
                        imageVector = Icons.Default.ChevronLeft,
                        contentDescription = stringResource(R.string.review_previous_item),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.queue_result_index,
                            displayedIndex,
                            displayedTotal
                        ),
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(onClick = onOpenJumpSheet, shape = CircleShape) {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.queue_jump_open), maxLines = 1)
                }
                IconButton(onClick = onNext, enabled = hasNext) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = stringResource(R.string.review_next_item),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/**
 * End-of-task screen for a to-do list run: congratulates the user, offers to review skipped photos
 * and lets them look back at the kept / processed / all photos without resetting the task.
 */
@Composable
private fun TaskCompletedPanel(
    taskTitle: String,
    processedCount: Int,
    totalCount: Int,
    skippedCount: Int,
    summary: CompletedTaskReviewPolicy.ReviewSummary,
    onBrowse: (CompletedTaskReviewPolicy.ReviewMode) -> Unit,
    onReviewSkipped: () -> Unit,
    onBackToTaskList: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(66.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            stringResource(R.string.task_completed_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (taskTitle.isNotBlank()) taskTitle else stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.task_completed_message, processedCount, totalCount),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (skippedCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = pluralStringResource(R.plurals.skipped_session_items_plurals, skippedCount, skippedCount),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
        // Read-only entries into the photos of the finished task: these are what make a completed
        // task viewable without resetting progress.
        val options = CompletedTaskReviewPolicy.optionsFor(summary).filterNot {
            // Skipped photos have their own dedicated entry below that also lets the user decide
            // them again; the read-only browser does not need a duplicate for them.
            it.mode == CompletedTaskReviewPolicy.ReviewMode.SKIPPED
        }
        options.forEach { option ->
            val labelRes = when (option.mode) {
                CompletedTaskReviewPolicy.ReviewMode.KEPT -> R.string.task_completed_review_kept
                CompletedTaskReviewPolicy.ReviewMode.PROCESSED -> R.string.task_completed_review_processed
                CompletedTaskReviewPolicy.ReviewMode.ALL -> R.string.task_completed_review_all
                CompletedTaskReviewPolicy.ReviewMode.SKIPPED -> return@forEach
            }
            if (option.mode == CompletedTaskReviewPolicy.ReviewMode.ALL) {
                FilledTonalButton(
                    onClick = { onBrowse(option.mode) },
                    enabled = option.enabled,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .height(50.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(labelRes, option.count))
                }
            } else {
                FilledTonalButton(
                    onClick = { onBrowse(option.mode) },
                    enabled = option.enabled,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .height(46.dp)
                ) {
                    Text(stringResource(labelRes, option.count))
                }
            }
        }
        Text(
            text = stringResource(R.string.task_completed_browse_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
        )
        if (skippedCount > 0) {
            FilledTonalButton(
                onClick = onReviewSkipped,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .height(50.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Redo,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.review_skipped_items))
            }
        }
        Button(
            onClick = onBackToTaskList,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .height(50.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.back_to_task_list))
        }
        OutlinedButton(
            onClick = onClose,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .height(50.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.close_app))
        }
    }
}

@Composable
private fun AlreadyOrganizedDialog(
    onSelectNewFolders: () -> Unit,
    showResetHistoryButton: Boolean,
    onResetHistory: () -> Unit,
    onResetSingleFolderHistory: () -> Unit,
    skippedCount: Int,
    onReviewSkipped: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(66.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            stringResource(R.string.all_organized_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        if (skippedCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            val skippedText = pluralStringResource(R.plurals.skipped_session_items_plurals, skippedCount, skippedCount)
            Text(
                text = skippedText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
        if (skippedCount > 0) {
            Button(
                onClick = onReviewSkipped,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .height(50.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Redo,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.review_skipped_items))
            }
        }
        Button(
            onClick = onSelectNewFolders,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .height(50.dp)
        ) {
            Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.select_different_folders))
        }
        FilledTonalButton(
            onClick = onResetSingleFolderHistory,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .height(50.dp)
        ) {
            Icon(
                imageVector = Icons.Default.FolderOff,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.reset_single_folder))
        }
        if (showResetHistoryButton) {
            FilledTonalButton(
                onClick = onResetHistory,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .height(50.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.reset_all_sorted_media))
            }
        }
        OutlinedButton(
            onClick = onClose,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .height(50.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.close_app))
        }
    }
}
