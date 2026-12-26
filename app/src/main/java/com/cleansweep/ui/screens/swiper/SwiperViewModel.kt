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

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Parcelable
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.ui.unit.DpOffset
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.request.ImageRequest
import com.cleansweep.R
import com.cleansweep.data.db.entity.MediaDecision
import com.cleansweep.data.db.entity.OrganizationTaskEntity
import com.cleansweep.data.db.entity.TaskMediaStateEntity
import com.cleansweep.data.db.entity.TaskStatus
import com.cleansweep.data.model.MediaItem
import com.cleansweep.data.media.MediaStoreChangeObserver
import com.cleansweep.data.repository.AddFolderFocusTarget
import com.cleansweep.data.repository.DeleteMode
import com.cleansweep.data.repository.ExternalNewMediaStrategy
import com.cleansweep.data.repository.FolderBarLayout
import com.cleansweep.data.repository.FolderNameLayout
import com.cleansweep.data.repository.MediaDeleteRepository
import com.cleansweep.data.repository.MediaMoveRepository
import com.cleansweep.data.repository.MoveHistoryRepository
import com.cleansweep.data.repository.MoveMode
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.data.repository.SummaryViewMode
import com.cleansweep.data.repository.SwipeDownAction
import com.cleansweep.data.repository.SwipeSensitivity
import com.cleansweep.data.repository.TaskBucketPathsCodec
import com.cleansweep.data.repository.TrashRepository
import com.cleansweep.di.AppModule
import com.cleansweep.domain.bus.AppLifecycleEventBus
import com.cleansweep.domain.bus.FileModificationEvent
import com.cleansweep.domain.bus.FileModificationEventBus
import com.cleansweep.domain.bus.FolderDelta
import com.cleansweep.domain.bus.FolderUpdateEvent
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.media.MediaShareUriResolver
import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.domain.model.sortedByMediaOrder
import com.cleansweep.domain.mover.ApplyBatchPlanner
import com.cleansweep.domain.mover.ApplyPipelinePolicy
import com.cleansweep.domain.mover.ApplyRunPolicy
import com.cleansweep.domain.mover.BatchSettlementPolicy
import com.cleansweep.domain.mover.DeleteModeCodec
import com.cleansweep.domain.mover.DeleteRequestPolicy
import com.cleansweep.domain.mover.MoveModeCodec
import com.cleansweep.domain.mover.MoveVerificationPolicy
import com.cleansweep.domain.mover.SettlementFeedbackPolicy
import com.cleansweep.domain.mover.SettlementPersistencePolicy
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.domain.repository.TaskRepository
import com.cleansweep.domain.search.FilteredViewSnapshot
import com.cleansweep.domain.search.PendingStatus
import com.cleansweep.domain.search.PendingStatusKind
import com.cleansweep.domain.search.QueueDateRange
import com.cleansweep.domain.search.QueueFilteredViewPolicy
import com.cleansweep.domain.search.QueueFilteredViewSpec
import com.cleansweep.domain.search.QueueItemStatus
import com.cleansweep.domain.search.QueueSearchHelper
import com.cleansweep.domain.search.QueueStatusFilter
import com.cleansweep.domain.swiper.ActionBarConfig
import com.cleansweep.domain.swiper.ActionBarLayout
import com.cleansweep.domain.swiper.ExternalRemovalFilter
import com.cleansweep.domain.swiper.PendingChangePolicy
import com.cleansweep.domain.swiper.PendingConversionPolicy
import com.cleansweep.domain.swiper.PendingRecoveryPolicy
import com.cleansweep.domain.swiper.ProgressSourcePolicy
import com.cleansweep.domain.swiper.SkipMergePolicy
import com.cleansweep.domain.swiper.SwipePersistencePolicy
import com.cleansweep.domain.sync.QueueSyncInput
import com.cleansweep.domain.sync.TaskQueueSyncEngine
import com.cleansweep.domain.task.CompletedTaskReviewPolicy
import com.cleansweep.domain.task.TaskCompletionPolicy
import com.cleansweep.domain.task.TaskSourceAlbumPolicy
import com.cleansweep.domain.task.TaskTargetAlbumPolicy
import com.cleansweep.domain.trace.AcgTraceIntentContract
import com.cleansweep.domain.trace.AcgTraceIntentFactory
import com.cleansweep.domain.trace.AcgTraceTargetResolver
import com.cleansweep.ui.components.FolderSearchManager
import com.cleansweep.ui.components.SourceAlbumManager
import com.cleansweep.ui.components.TargetAlbumManager
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.util.CoilPreloader
import com.cleansweep.util.FileOperationsHelper
import com.cleansweep.util.ThumbnailPrewarmer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

sealed class NavigationEvent {
    data object NavigateUp : NavigationEvent()
}

sealed class FolderMenuState {
    data object Hidden : FolderMenuState()
    data class Visible(val folderPath: String, val pressOffset: DpOffset) : FolderMenuState()
}

@Parcelize
data class PendingChange(
    val item: MediaItem,
    val action: SwiperAction,
    val timestamp: Long = System.currentTimeMillis()
) : Parcelable {

    /**
     * The identity of this change.
     *
     * The queue has exactly one pending change per photo, which is what
     * [com.cleansweep.domain.swiper.PendingChangePolicy] enforces and what the summary sheet relies on
     * for its stable list keys.
     */
    val itemPath: String get() = item.id

    /** True when applying this change removes the photo from its album. */
    val deletesItem: Boolean
        get() = action is SwiperAction.Delete || action is SwiperAction.ScreenshotAndDelete

    /** Human-facing grouping bucket, used by the summary sheet sections. */
    val category: PendingChangeCategory
        get() = when (action) {
            is SwiperAction.Keep -> PendingChangeCategory.KEEP
            is SwiperAction.Delete -> PendingChangeCategory.DELETE
            is SwiperAction.Move -> PendingChangeCategory.MOVE
            is SwiperAction.Screenshot -> PendingChangeCategory.CONVERT
            is SwiperAction.ScreenshotAndDelete -> PendingChangeCategory.CONVERT_AND_DELETE
        }
}

/** The five things a pending change can do, used for grouping and for the per-item action sheet. */
enum class PendingChangeCategory {
    KEEP,
    DELETE,
    MOVE,
    CONVERT,
    CONVERT_AND_DELETE;

    /** Whether this category still needs to touch the file system when the batch is applied. */
    val requiresFileOperation: Boolean
        get() = this != KEEP
}

data class SwiperUiState(
    val isLoading: Boolean = true,
    val allMediaItems: List<MediaItem> = emptyList(),
    val currentIndex: Int = 0,
    val currentItem: MediaItem? = null,
    val error: String? = null,
    val showAddTargetFolderDialog: Boolean = false,
    val showForgetMediaSearchDialog: Boolean = false,
    val showSuccessAnimation: Boolean = false,
    val targetFolders: List<Pair<String, String>> = emptyList(),
    val targetFavorites: Set<String> = emptySet(),
    val pendingChanges: List<PendingChange> = emptyList(),
    val showSummarySheet: Boolean = false,
    val compactFoldersView: Boolean = false,
    val hideFilename: Boolean = false,
    val summaryViewMode: SummaryViewMode = SummaryViewMode.LIST,
    val isApplyingChanges: Boolean = false,
    val toastMessage: String? = null,
    val defaultCreationPath: String = "",
    val folderIdToNameMap: Map<String, String> = emptyMap(),
    val isSortingComplete: Boolean = false,
    val isFolderBarExpanded: Boolean = false,
    val useLegacyFolderIcons: Boolean = false,
    val folderMenuState: FolderMenuState = FolderMenuState.Hidden,
    val showMediaItemMenu: Boolean = false,
    val mediaItemMenuOffset: DpOffset = DpOffset.Zero,
    val videoPlaybackPosition: Long = 0L,
    val videoPlaybackSpeed: Float = 1.0f,
    val isVideoMuted: Boolean = true,
    val showRenameDialogForPath: String? = null,
    val showConfirmExitDialog: Boolean = false,
    val currentTheme: AppTheme = AppTheme.SYSTEM,
    val isCurrentItemPendingConversion: Boolean = false,
    val isSkipButtonHidden: Boolean = true,
    /**
     * Fix 9: "keep" and "skip" collapsed into one decision.
     *
     * When on, the skip button disappears from the bar and every skip - the button, the swipe-down
     * gesture, the queue's "later" action - is treated as a keep, so it counts toward the progress
     * instead of leaving the photo in the review bucket.
     */
    val mergeKeepAndSkip: Boolean = false,
    val sessionSkippedMediaIds: Set<String> = emptySet(),
    val useFullScreenSummarySheet: Boolean = false,
    val fullScreenSwipe: Boolean = false,

    // ----- Phase 2: task-driven session state -----
    /** The organizing task this session belongs to. 0 means a legacy, task-less session. */
    val taskId: Long = 0L,
    val taskTitle: String = "",
    val sortOrder: MediaSortOrder = MediaSortOrder.DEFAULT,
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val isTaskCompleted: Boolean = false,
    /**
     * True while the user is looking back at the photos of an already completed task.
     *
     * Browsing is read-only: swipes are ignored and no progress write runs, so revisiting the
     * kept / processed / all photos of a finished task never resets or mutates it.
     */
    val isReviewingCompleted: Boolean = false,
    val showSortOrderMenu: Boolean = false,


    // ----- Phase 3: photos that arrived from outside the app -----
    /** Externally added photos waiting for the user to pull them into the queue. */
    val pendingExternalNewMedia: List<MediaItem> = emptyList(),
    /** Photos currently carrying the "NEW" badge. */
    val newExternalPaths: Set<String> = emptySet(),

    // ----- Phase 4: queue jump and search sheet -----
    /** Open/closed state of the [QueueJumpSheet]. */
    val showQueueJumpSheet: Boolean = false,
    /** Live text of the sheet's search field. */
    val queueJumpQuery: String = "",
    /** `yyyy-MM-dd` the sheet is filtered to, or null for the whole queue. */
    val queueJumpSelectedDate: String? = null,
    /**
     * Full date range the sheet is filtered to, or null when no date filter is active.
     *
     * Supersedes [queueJumpSelectedDate] whenever it is non-null (see the effective range rule in
     * [QueueSearchHelper.filterQueueWithCounts]); the legacy single-day field is kept in lock-step
     * for single-day selections so existing callers keep reading the day they expect.
     */
    val queueJumpDateRange: QueueDateRange? = null,
    /** Status buckets the sheet is filtered to; empty means "all statuses". */
    val queueJumpStatusFilters: Set<QueueStatusFilter> = emptySet(),
    /** Whether the sheet hides everything that is not an externally added photo. */
    val queueJumpOnlyExternalNew: Boolean = false,

    // ----- Filtered view ("view only matching") mode -----
    /** True while the main view traverses only the subset matching [activeFilterSpec]. */
    val isFilteredViewActive: Boolean = false,
    /** Canonical filter criteria active in the main view; null when viewing the full queue. */
    val activeFilterSpec: QueueFilteredViewSpec? = null,
    /** True when [isFilteredViewActive] is true and no matching photos remain to show. */
    val isFilteredViewExhausted: Boolean = false,
    /** Full-queue indices matching [activeFilterSpec] in queue order; empty when inactive. */
    val filteredIndices: List<Int> = emptyList(),

    // Pre-processed lists for Summary Sheet performance
    val toDelete: List<PendingChange> = emptyList(),
    val toKeep: List<PendingChange> = emptyList(),
    val toConvert: List<PendingChange> = emptyList(),
    val groupedMoves: List<Pair<String, List<PendingChange>>> = emptyList(),

    /**
     * Status of every photo the jump sheet can show, keyed by media path.
     *
     * The sheet lists photos that are not on screen, so their state cannot come from [currentItem].
     * This map merges pending changes, persisted task decisions and session skips (see
     * [QueueItemStatus.buildStatusMap]); a path that is missing is [QueueItemStatus.Unprocessed].
     */
    val itemStatusByPath: Map<String, QueueItemStatus> = emptyMap(),

    /** The item whose row had its action menu opened from the summary sheet, if any. */
    val summaryActionMenuPath: String? = null,

    // ----- Plan A-1: non-modal recovery banner -----
    /**
     * Whether the "we restored your unapplied swipes" strip was raised by the last task load.
     *
     * Non-modal by design: the user may keep swiping, review the batch, or throw it away. It is never
     * a dialog, because losing focus to a modal on task open is exactly the interruption this app
     * avoids everywhere else.
     */
    val showRecoveryBanner: Boolean = false,
    /** How many queued swipes were restored from the database. */
    val recoveredPendingCount: Int = 0,
    /** How many of them delete a photo. */
    val recoveredDeleteCount: Int = 0,
    /** How many of them move a photo. */
    val recoveredMoveCount: Int = 0,
    /**
     * Photos sent back to the queue because their move destination disappeared.
     *
     * Reported separately because the user has to pick a new folder for them - and because a silent
     * re-queue would hide that the folder they deleted is gone.
     */
    val recoveredMissingMoveTargetCount: Int = 0
) {

    /**
     * True while the recovery strip has something to say.
     *
     * Collapses by itself as soon as the batch is gone (applied, reverted or discarded), which is
     * what makes "nothing pending any more" close the banner without an extra state write.
     */
    val isRecoveryBannerVisible: Boolean
        get() = showRecoveryBanner &&
            (pendingChanges.isNotEmpty() || recoveredMissingMoveTargetCount > 0)

    /** True when the photo in front of the user still wears the "NEW" badge. */
    val currentItemIsNewExternal: Boolean
        get() = currentItem?.let { it.id in newExternalPaths } == true

    /** Number of externally added photos the banner is offering (0 hides the banner). */
    val externalNewMediaCount: Int
        get() = pendingExternalNewMedia.size

    /** 1-based position of the card in front of the user, for the top progress bar. */
    val currentPositionOneBased: Int
        get() = if (allMediaItems.isEmpty()) 0 else currentIndex + 1

    /** Summary of the completed queue used by the completed panel's browse entries. */
    val completedReviewSummary: CompletedTaskReviewPolicy.ReviewSummary
        get() = CompletedTaskReviewPolicy.summarize(
            queuePaths = allMediaItems.map { it.id },
            statusByPath = itemStatusByPath
        )

    /** Position snapshot inside the active filtered subset, or null when viewing the full queue. */
    val filteredViewSnapshot: FilteredViewSnapshot?
        get() = if (isFilteredViewActive) {
            QueueFilteredViewPolicy.snapshot(filteredIndices, currentIndex)
        } else {
            null
        }

    /** Card peeking behind the current card; honors [filteredIndices] in filtered view mode. */
    val nextCardItem: MediaItem?
        get() = if (isFilteredViewActive) {
            filteredViewSnapshot?.nextQueueIndex()?.let { allMediaItems.getOrNull(it) }
        } else {
            allMediaItems.getOrNull(currentIndex + 1)
        }

    /** Whether a third card exists behind [nextCardItem]; honors [filteredIndices] in filtered view mode. */
    val hasThirdCardItem: Boolean
        get() = if (isFilteredViewActive) {
            filteredViewSnapshot?.hasThirdCard() == true
        } else {
            currentIndex + 2 < allMediaItems.size
        }
}

// Helper for pre-processing summary lists to avoid code duplication
private data class SummaryLists(
    val toDelete: List<PendingChange>,
    val toKeep: List<PendingChange>,
    val toConvert: List<PendingChange>,
    val groupedMoves: List<Pair<String, List<PendingChange>>>
)

@OptIn(FlowPreview::class)
@HiltViewModel
class SwiperViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val fileOperationsHelper: FileOperationsHelper,
    private val thumbnailPrewarmer: ThumbnailPrewarmer,
    private val coilPreloader: CoilPreloader,
    val imageLoader: ImageLoader, // Standard image loader
    @AppModule.GifImageLoader val gifImageLoader: ImageLoader, // GIF-specific image loader
    private val eventBus: FileModificationEventBus,
    private val appLifecycleEventBus: AppLifecycleEventBus,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    private val taskRepository: TaskRepository,
    private val mediaStoreChangeObserver: MediaStoreChangeObserver,
    private val trashRepository: TrashRepository,
    private val mediaMoveRepository: MediaMoveRepository,
    private val moveHistoryRepository: MoveHistoryRepository,
    private val mediaDeleteRepository: MediaDeleteRepository,
    val folderSearchManager: FolderSearchManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(SwiperUiState())
    val uiState: StateFlow<SwiperUiState> = _uiState.asStateFlow()

    private val _navigationEvent = MutableSharedFlow<NavigationEvent>()
    val navigationEvent: SharedFlow<NavigationEvent> = _navigationEvent.asSharedFlow()

    /**
     * Shared "manage target albums" state holder for the open project.
     *
     * Lazily built on the ViewModel's scope so it lives exactly as long as this screen and both
     * the top-bar menu and the quick bar's "remove" action go through the same persistence and
     * PENDING_MOVE protection rules.
     */
    val targetAlbumManager: TargetAlbumManager by lazy {
        TargetAlbumManager(
            context = context,
            taskRepository = taskRepository,
            mediaRepository = mediaRepository,
            preferencesRepository = preferencesRepository,
            folderUpdateEventBus = folderUpdateEventBus,
            folderSearchManager = folderSearchManager,
            scope = viewModelScope,
            inMemoryPendingMoveCounts = {
                _uiState.value.pendingChanges
                    .mapNotNull { it.action as? SwiperAction.Move }
                    .groupingBy { it.targetFolderPath }
                    .eachCount()
            },
            onAlbumsChanged = { removedPath ->
                if (removedPath != null) {
                    dropInMemoryMovesTo(removedPath)
                }
                refreshProjectTargetAlbums()
            }
        )
    }

    /**
     * Shared "manage organize albums" state holder for the open project.
     *
     * Deliberately a sibling of [targetAlbumManager], not a replacement: organize albums decide
     * what the task scans, target albums only decide where the quick move bar moves photos to.
     * Any scope mutation reloads the queue from the updated Room scope so added/removed albums take
     * effect immediately with the task's own sort order.
     */
    val sourceAlbumManager: SourceAlbumManager by lazy {
        SourceAlbumManager(
            context = context,
            taskRepository = taskRepository,
            mediaRepository = mediaRepository,
            folderUpdateEventBus = folderUpdateEventBus,
            folderSearchManager = folderSearchManager,
            scope = viewModelScope,
            pendingPathsProvider = { _uiState.value.pendingChanges.map { it.itemPath } },
            withStateWriteLock = { block -> withTaskStateLock { block() } },
            onScopeChanged = { change -> handleSourceAlbumScopeChanged(change) }
        )
    }

    private val newlyAddedTargetFolders = MutableStateFlow<Map<String, String>>(emptyMap())
    private val sessionHiddenTargetFolders = MutableStateFlow<Set<String>>(emptySet())
    /** Target albums persisted for the open project, in their stored order (task mode only). */
    private val taskTargetAlbums = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    /** Task id whose persisted target albums are currently mirrored in [taskTargetAlbums]. */
    private val targetFoldersTaskId = MutableStateFlow(0L)
    /** Bumped on every target-album mutation so the combine source re-resolves folder names. */
    private val targetFolderRefreshTick = AtomicLong(0L)

    /**
     * Fix 9: the last value of the standalone "hide skip button" switch.
     *
     * Kept separately because merged mode overrides the visible state; without it, turning merged
     * mode back off would leave the button hidden until the preference flow emitted again.
     */
    private var hideSkipButtonPreference: Boolean = false

    val invertSwipe: StateFlow<Boolean> = preferencesRepository.invertSwipeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val swipeSensitivity: StateFlow<SwipeSensitivity> = preferencesRepository.swipeSensitivityFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SwipeSensitivity.MEDIUM)

    val swipeDownAction: StateFlow<SwipeDownAction> = preferencesRepository.swipeDownActionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SwipeDownAction.NONE)

    val rememberProcessedMedia: StateFlow<Boolean> = preferencesRepository.rememberProcessedMediaFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val folderBarLayout: StateFlow<FolderBarLayout> =
        preferencesRepository.folderBarLayoutFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FolderBarLayout.HORIZONTAL)

    /** The user's custom bottom action bar arrangement (long-press drag in [SwiperScreen]). */
    val actionBarLayout: StateFlow<ActionBarConfig> =
        preferencesRepository.actionBarLayoutFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ActionBarLayout.DEFAULT_CONFIG)

    val folderNameLayout: StateFlow<FolderNameLayout> =
        preferencesRepository.folderNameLayoutFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FolderNameLayout.ABOVE)

    val skipPartialExpansion: StateFlow<Boolean> =
        preferencesRepository.skipPartialExpansionFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val addFolderFocusTarget: StateFlow<AddFolderFocusTarget> =
        preferencesRepository.addFolderFocusTargetFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AddFolderFocusTarget.SEARCH_PATH)

    val addFavoriteToTargetByDefault: StateFlow<Boolean> =
        preferencesRepository.addFavoriteToTargetByDefaultFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val hintOnExistingFolderName: StateFlow<Boolean> =
        preferencesRepository.hintOnExistingFolderNameFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val screenshotDeletesVideo: StateFlow<Boolean> =
        preferencesRepository.screenshotDeletesVideoFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val screenshotJpegQuality: StateFlow<String> =
        preferencesRepository.screenshotJpegQualityFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "90")

    /**
     * What a swiped-away photo should happen to; the batch apply branches on this.
     *
     * The initial value comes from [DeleteModeCodec] (the API-aware default), never from a hard-coded
     * `APP_TRASH`: the pipeline reads DataStore directly for the real decision, but the UI must not
     * show a mode the app would not actually use.
     */
    val deleteMode: StateFlow<DeleteMode> =
        preferencesRepository.deleteModeFlow
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                DeleteModeCodec.decode(null, Build.VERSION.SDK_INT)
            )

    /**
     * Plan C-1: how a move reaches the disk.
     *
     * Read live from DataStore inside the pipeline as well (a WhileSubscribed StateFlow has no
     * collector in a background apply and would report this initial value), so this property is only
     * for the UI.
     */
    val moveMode: StateFlow<MoveMode> =
        preferencesRepository.moveModeFlow
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                MoveModeCodec.defaultMode
            )


    private var bucketIds: List<String> = emptyList()
    private var _invertSwipe = false

    // ----- Phase 2: the organizing task this session belongs to -----
    private var currentTaskId: Long = 0L
    /** Stored status of the open task, mirrored so the swiper never demotes an archived task. */
    private var currentTaskStoredStatus: String = TaskStatus.ACTIVE
    /** Paths this task already decided on, mirrored from the database at load time. */
    private var taskDecidedPaths: Set<String> = emptySet()
    /**
     * Decision kind per media path (KEEP / DELETE / MOVE / SKIP), mirrored from the task.
     *
     * The jump sheet paints a pill per row and needs to tell "already kept" from "already deleted";
     * a bare path set cannot do that.
     */
    private var taskDecisionByPath: Map<String, String> = emptyMap()
    /** Target album of already decided moves, keyed by media path, for the "moved to ..." pill. */
    private var taskMoveTargetByPath: Map<String, String> = emptyMap()
    private var processedMediaIds = emptySet<String>()
    /**
     * The legacy, global "already organized" list - but only where it is allowed to speak.
     *
     * A task (taskId > 0) keeps its own per-photo state in Room, and that is the only truth for it.
     * Mixing the global list in used to resurrect progress the user had just reset: every photo sat
     * in task_media_state as undecided, yet the global list still remembered them, so re-entering
     * the task jumped straight to the old position instead of starting at the first photo.
     */
    private val legacyProcessedIds: Set<String>
        get() = ProgressSourcePolicy.legacyPathsForMode(
            taskId = currentTaskId,
            rememberProcessedMediaEnabled = _rememberProcessedMediaEnabled,
            legacyProcessedPaths = processedMediaIds
        )
    private var sessionProcessedMediaIds = mutableSetOf<String>()
    private var _rememberProcessedMediaEnabled = true
    private var _defaultVideoSpeed = 1.0f
    private var lastUsedTargetPath: String? = null
    private val unindexedFileCounter = AtomicInteger(0)
    private val _dialogSearchQuery = MutableStateFlow("")

    // ----- Phase 3: external MediaStore sync -----
    /** How photos added by other apps are treated while the task is open. */
    private var externalNewMediaStrategy: ExternalNewMediaStrategy = ExternalNewMediaStrategy.PROMPT_MANUAL
    /** Manual-mode photos the user already pulled into the queue during this session. */
    private val acceptedExternalPaths = mutableSetOf<String>()
    /** Guards against overlapping sync runs when several MediaStore ticks arrive at once. */
    private var syncInFlight = false
    /** Paths that must carry the "NEW" badge; mirrored from and written back to the task state. */
    private var restoredNewExternalPaths: Set<String> = emptySet()
    /**
     * Paths this app removed itself during the session (deleted, trashed, or moved to another album).
     *
     * MediaStore reports our own changes back to us a few hundred milliseconds later; without this
     * set the queue saw the photos "vanish" and told the user another app had removed them.
     */
    private val appRemovedPaths = mutableSetOf<String>()
    /** Anchor persisted with the task, used when a sync has to rebuild the queue from scratch. */
    private var restoredAnchorPath: String? = null

    // ----- Phase 5: deletion modes -----
    /** Batch frozen while a platform delete dialog is open; null when nothing is pending. */
    private var pendingDeleteBatch: PendingDeleteBatch? = null

    /**
     * Serialises every write to `task_media_states`.
     *
     * Plan A-1 made the order of those writes load-bearing: a swipe writes `PENDING_*`, settling the
     * batch *clears* the old path and then writes the final decision, and a discard clears by
     * decision. Each of those runs in its own coroutine, so without a lock a slow `saveState` could
     * land after the `clearStates` that was supposed to replace it - re-creating exactly the ghost row
     * the fix removes. The mutex is fair (FIFO), so the writes happen in the order the user asked.
     */
    private val taskStateMutex = Mutex()

    /** Serialises progress writes so stale snapshots cannot overwrite newer counters/status. */
    private val progressPersistMutex = Mutex()

    /** Cached video-to-image outputs generated during an apply pass whose delete dialog was cancelled. */
    private val sessionConvertedImages = mutableMapOf<String, MediaItem>()

    /** Tracks the active image prewarm job so rapid swiping cancels stale requests. */
    private var prewarmJob: kotlinx.coroutines.Job? = null

    /** Runs [block] under the task-state write lock. */
    private suspend fun <T> withTaskStateLock(block: suspend () -> T): T =
        taskStateMutex.withLock { block() }

    /**
     * Batch frozen while the Android 11+ media write-request dialog is open (plan A).
     *
     * Holds the already validated changes and the plan, because nothing may be written before the
     * user answers the platform dialog; a cancelled dialog leaves the queue exactly as it was.
     */
    private var pendingMoveWriteBatch: PendingMoveWriteBatch? = null

    private val _deleteRequest = MutableSharedFlow<androidx.activity.result.IntentSenderRequest>()

    /**
     * Emits the platform delete sender (`createTrashRequest` for the system bin,
     * `createDeleteRequest` for a permanent delete) the screen hands to its launcher.
     *
     * One flow rather than one per mode: a batch only ever raises **one** delete dialog, and the
     * screen answering it must not have to know which mode produced it.
     */
    val deleteRequest: SharedFlow<androidx.activity.result.IntentSenderRequest> =
        _deleteRequest.asSharedFlow()

    /** Backwards-compatible alias for the existing system-bin launcher in the screen. */
    val systemTrashRequest: SharedFlow<androidx.activity.result.IntentSenderRequest> = deleteRequest

    private val _moveWriteRequest = MutableSharedFlow<androidx.activity.result.IntentSenderRequest>()

    /**
     * Emits the `MediaStore.createWriteRequest` sender (plan A) the screen hands to its launcher.
     *
     * Deliberately the same `StartIntentSenderForResult` contract the system recycle bin uses, so one
     * batch shows at most one platform dialog per operation kind and the screen has a single, uniform
     * way of answering.
     */
    val moveWriteRequest: SharedFlow<androidx.activity.result.IntentSenderRequest> =
        _moveWriteRequest.asSharedFlow()

    companion object {
        private const val logTag ="SwiperViewModel_DEBUG"
        private const val jitlogTag ="SwiperViewModel_JIT"
    }

    init {
        loadSettings()
        observeTargetFolders()
        observeFileDeletions()
        observeAppLifecycle()
        observeDialogSearchQuery()
        observeMediaStoreChanges()
        // Pending changes are now persisted solely in Room (Plan A-1) to avoid Binder
        // TransactionTooLargeException when hundreds of changes are queued in SavedStateHandle.
    }

    override fun onCleared() {
        logJitSummary()
        super.onCleared()
    }

    private fun logJitSummary() {
        val count = unindexedFileCounter.get()
        if (count > 0) {
            Log.d(jitlogTag, "Session Summary: Queued $count un-indexed files for MediaStore pre-warming.")
        }
    }

    private fun observeAppLifecycle() {
        viewModelScope.launch {
            appLifecycleEventBus.appResumeEvent.collect {
                validateStateAndRefreshData()
            }
        }
    }

    /**
     * Follows the MediaStore so photos added or removed by the camera, a chat app or the
     * system gallery reach this queue without the user re-opening the task.
     *
     * Every tick is debounced inside the observer, and [syncWithExternalChanges] guards itself
     * against re-entry, so a burst of provider callbacks only costs one reconciliation.
     */
    private fun observeMediaStoreChanges() {
        viewModelScope.launch {
            mediaStoreChangeObserver.observe().collect {
                syncWithExternalChanges()
            }
        }
    }

    /**
     * Asks for a reconciliation pass without waiting for the provider callback.
     *
     * Used on ON_RESUME: coming back from the camera or a chat app is exactly the moment the
     * album changed, and MediaStore does not always notify us for the last write.
     */
    fun requestExternalSync() {
        mediaStoreChangeObserver.notifyChanged()
    }

    private fun observeDialogSearchQuery() {
        viewModelScope.launch {
            _dialogSearchQuery
                .debounce(200L)
                .distinctUntilChanged()
                .collect { query ->
                    folderSearchManager.updateSearchQuery(query)
                }
        }
    }

    private suspend fun validateStateAndRefreshData() {
        // No need to call invalidate here, as the BaseActivity -> MainViewModel flow handles it.
        var toastToShow: String? = null

        val currentFavorites = preferencesRepository.targetFavoriteFoldersFlow.first()
        if (currentFavorites.isNotEmpty()) {
            val existenceMap = mediaRepository.getFolderExistence(currentFavorites)
            val missingFavorites = currentFavorites.filter { existenceMap[it] == false }
            if (missingFavorites.isNotEmpty()) {
                missingFavorites.forEach { preferencesRepository.removeTargetFavoriteFolder(it) }
                toastToShow = context.resources.getQuantityString(
                    R.plurals.target_favorite_removed_toast,
                    missingFavorites.size,
                    missingFavorites.size
                )
            }
        }

        val sessionFolders = newlyAddedTargetFolders.value.keys
        if (sessionFolders.isNotEmpty()) {
            val existenceMap = mediaRepository.getFolderExistence(sessionFolders)
            val missingSessionFolders = sessionFolders.filter { existenceMap[it] == false }
            if (missingSessionFolders.isNotEmpty()) {
                newlyAddedTargetFolders.update { currentMap ->
                    currentMap.filterKeys { it !in missingSessionFolders }
                }
            }
        }

        val currentState = _uiState.value
        if (currentState.pendingChanges.isNotEmpty()) {
            val validChanges = fileOperationsHelper.filterExistingFiles(currentState.pendingChanges)
            if (validChanges.size != currentState.pendingChanges.size) {
                // Plan A-1: the vanished photos must not keep their `PENDING_*` rows either, or the
                // next recovery pass would resurrect them as cards whose file does not exist.
                val vanishedPaths = currentState.pendingChanges
                    .map { it.itemPath }
                    .toSet() - validChanges.map { it.itemPath }.toSet()
                _uiState.update { state ->
                    state.withPendingChanges(validChanges)
                }
                clearTaskDecisions(vanishedPaths)
                if (toastToShow == null) {
                    toastToShow = context.getString(R.string.refreshed_external_changes)
                }
            }
        }

        toastToShow?.let { showToast(it) }

        reloadTask()

        if (currentState.showForgetMediaSearchDialog) {
            showForgetMediaInFolderDialog()
        }
    }

    private fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    private fun loadSettings() {
        viewModelScope.launch {
            preferencesRepository.invertSwipeFlow.collect { isInverted -> _invertSwipe = isInverted }
        }
        viewModelScope.launch {
            preferencesRepository.rememberProcessedMediaFlow.collect { remember -> _rememberProcessedMediaEnabled = remember }
        }
        viewModelScope.launch {
            preferencesRepository.processedMediaPathsFlow.collect { paths ->
                processedMediaIds = if (_rememberProcessedMediaEnabled) paths else emptySet()
            }
        }
        viewModelScope.launch {
            preferencesRepository.defaultVideoSpeedFlow.collect { speed ->
                _defaultVideoSpeed = speed
                if (_uiState.value.currentItem?.isVideo == true) {
                    _uiState.update { it.copy(videoPlaybackSpeed = speed) }
                }
            }
        }
        viewModelScope.launch {
            preferencesRepository.useLegacyFolderIconsFlow.collect {
                _uiState.update { s -> s.copy(useLegacyFolderIcons = it) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.summaryViewModeFlow.collect { _uiState.update { s -> s.copy(summaryViewMode = it) } }
        }
        viewModelScope.launch {
            preferencesRepository.compactFolderViewFlow.collect { _uiState.update { s -> s.copy(compactFoldersView = it) } }
        }
        viewModelScope.launch {
            preferencesRepository.hideFilenameFlow.collect { _uiState.update { s -> s.copy(hideFilename = it) } }
        }
        viewModelScope.launch {
            preferencesRepository.defaultAlbumCreationPathFlow.collect { _uiState.update { s -> s.copy(defaultCreationPath = it) } }
        }
        viewModelScope.launch {
            preferencesRepository.themeFlow.collectLatest { theme ->
                _uiState.update { it.copy(currentTheme = theme) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.hideSkipButtonFlow.collectLatest { isHidden ->
                // Fix 9: merged mode wins over the dedicated switch, whichever one arrives last.
                hideSkipButtonPreference = isHidden
                _uiState.update {
                    it.copy(isSkipButtonHidden = !SkipMergePolicy.isSkipButtonVisible(isHidden, it.mergeKeepAndSkip))
                }
            }
        }
        viewModelScope.launch {
            // Fix 9: the merged mode also forces the skip button away, even if the older
            // "hide skip button" switch is off, so the two settings can never disagree. Turning it
            // back off restores whatever the dedicated switch said.
            preferencesRepository.mergeKeepAndSkipFlow.collectLatest { merged ->
                _uiState.update {
                    it.copy(
                        mergeKeepAndSkip = merged,
                        isSkipButtonHidden = !SkipMergePolicy.isSkipButtonVisible(hideSkipButtonPreference, merged)
                    )
                }
            }
        }
        viewModelScope.launch {
            preferencesRepository.useFullScreenSummarySheetFlow.collect { useFullScreen ->
                _uiState.update { it.copy(useFullScreenSummarySheet = useFullScreen) }
            }
        }
        viewModelScope.launch {
            val initialExpandedState = preferencesRepository.bottomBarExpandedFlow.first()
            _uiState.update { it.copy(isFolderBarExpanded = initialExpandedState) }
        }
        viewModelScope.launch {
            preferencesRepository.fullScreenSwipeFlow.collect { enabled ->
                _uiState.update { it.copy(fullScreenSwipe = enabled) }
            }
        }
        viewModelScope.launch {
            preferencesRepository.externalNewMediaStrategyFlow.collect { strategy ->
                externalNewMediaStrategy = strategy
            }
        }
    }

    private fun observeTargetFolders() {
        viewModelScope.launch {
            val projectTargetsFlow = combine(taskTargetAlbums, targetFoldersTaskId) { albums, ownerTaskId ->
                albums to ownerTaskId
            }
            combine(
                preferencesRepository.targetFavoriteFoldersFlow,
                newlyAddedTargetFolders,
                sessionHiddenTargetFolders,
                // Fix 3: folders the user removed by hand stay gone across sessions.
                preferencesRepository.hiddenQuickBarFoldersFlow,
                projectTargetsFlow
            ) { favorites, newlyAdded, sessionHidden, persistedHidden, projectTargets ->
                TargetFolderInputs(
                    favorites = favorites,
                    newlyAdded = newlyAdded,
                    sessionHidden = sessionHidden,
                    persistedHidden = persistedHidden,
                    taskAlbums = projectTargets.first,
                    ownerTaskId = projectTargets.second
                )
            }
                .map { inputs -> inputs to targetFolderRefreshTick.get() }
                .distinctUntilChanged()
                .collectLatest { (inputs, _) ->
                    _uiState.update { it.copy(targetFavorites = inputs.favorites) }

                    val hidden = inputs.sessionHidden + inputs.persistedHidden
                    // In task mode the project's own target albums are the quick bar: a global
                    // favorite is only a seed at initialization, so removing a target album from
                    // the project really removes its chip.
                    val favoritePaths = if (inputs.ownerTaskId > 0L) emptySet() else inputs.favorites
                    val orderedPaths = TaskTargetAlbumPolicy.quickBarPaths(
                        taskTargetPaths = inputs.taskAlbums.map { it.first },
                        favoritePaths = favoritePaths,
                        sessionAddedPaths = inputs.newlyAdded.keys,
                        hiddenPaths = hidden
                    )
                    val knownNames = inputs.taskAlbums.toMap() + inputs.newlyAdded
                    val pathsNeedingLookup = orderedPaths.filterNot { it in knownNames }.toSet()
                    val resolved = if (pathsNeedingLookup.isNotEmpty()) {
                        mediaRepository.getFoldersFromPaths(pathsNeedingLookup)
                    } else {
                        emptyList()
                    }

                    val allDetailsMap = resolved.toMap() + knownNames
                    val finalTargetFolders = orderedPaths.map { path ->
                        path to (allDetailsMap[path] ?: TaskTargetAlbumPolicy.displayName(path))
                    }
                    _uiState.update {
                        it.copy(
                            targetFolders = finalTargetFolders,
                            folderIdToNameMap = it.folderIdToNameMap + allDetailsMap
                        )
                    }
                }
        }
    }

    private data class TargetFolderInputs(
        val favorites: Set<String>,
        val newlyAdded: Map<String, String>,
        val sessionHidden: Set<String>,
        val persistedHidden: Set<String>,
        val taskAlbums: List<Pair<String, String>>,
        val ownerTaskId: Long
    )

    /** Reloads the project's target albums from Room into [taskTargetAlbums]. */
    private suspend fun refreshTaskTargetAlbums(taskId: Long) {
        if (taskId <= 0L) {
            targetFoldersTaskId.value = 0L
            taskTargetAlbums.value = emptyList()
            targetFolderRefreshTick.incrementAndGet()
            return
        }
        val rows = taskRepository.getTargetAlbums(taskId)
        taskTargetAlbums.value = rows.map { it.path to it.name }
        targetFoldersTaskId.value = taskId
        targetFolderRefreshTick.incrementAndGet()
    }

    /**
     * Reconciles the stored target albums with what is on disk when the task is (re)opened.
     *
     * A target folder removed by another app is dropped from the project's list; its queued
     * `PENDING_MOVE` rows are removed in the same transaction, so the recovery pass sends those
     * photos back to the queue instead of offering a move into a folder that no longer exists.
     */
    private suspend fun reconcileTaskTargetAlbums(taskId: Long) {
        if (taskId <= 0L) return
        val rows = taskRepository.getTargetAlbums(taskId)
        if (rows.isEmpty()) {
            targetFoldersTaskId.value = taskId
            taskTargetAlbums.value = emptyList()
            targetFolderRefreshTick.incrementAndGet()
            return
        }
        val existence = mediaRepository.getFolderExistence(rows.map { it.path }.toSet())
        val missing = rows.filter { existence[it.path] == false }
        missing.forEach { row ->
            taskRepository.removeTargetAlbum(taskId, row.path)
            Log.d(logTag, "Removed missing target album ${row.path} from task $taskId.")
        }
        val remaining = rows.filterNot { existence[it.path] == false }.map { row ->
            val currentName = mediaRepository.getFolderNames(setOf(row.path))[row.path]
            if (!currentName.isNullOrBlank() && currentName != row.name) {
                row.copy(name = currentName)
            } else {
                row
            }
        }
        taskTargetAlbums.value = remaining.map { it.path to it.name }
        targetFoldersTaskId.value = taskId
        targetFolderRefreshTick.incrementAndGet()
    }

    private fun observeFileDeletions() {
        viewModelScope.launch {
            eventBus.events.collect { event ->
                if (event is FileModificationEvent.FilesDeleted) {
                    val deletedIds = event.paths.toSet()
                    _uiState.update { currentState ->
                        val newMediaList = currentState.allMediaItems.filterNot { it.id in deletedIds }
                        val newPendingChanges = PendingChangePolicy.removeByPaths(
                            currentState.pendingChanges,
                            deletedIds,
                            PendingChange::itemPath
                        )
                        val summary = processSummaryLists(newPendingChanges, currentState.folderIdToNameMap)

                        var newCurrentIndex = currentState.currentIndex
                        var newCurrentItem = currentState.currentItem
                        var newIsSortingComplete = currentState.isSortingComplete

                        if (currentState.currentItem?.id in deletedIds) {
                            prewarmNextImages()
                            // Current item was deleted, need to find the next one
                            val allProcessedIds = sessionProcessedMediaIds +
                                    legacyProcessedIds +
                                    newPendingChanges.map { it.item.id }.toSet() +
                                    currentState.sessionSkippedMediaIds

                            // search from the *new* list at the *old* index
                            val searchStartIndex = currentState.currentIndex.coerceAtMost(if (newMediaList.isEmpty()) 0 else newMediaList.lastIndex)

                            val nextIndexInList = newMediaList
                                .drop(searchStartIndex)
                                .indexOfFirst { it.id !in allProcessedIds }

                            if (nextIndexInList != -1) {
                                newCurrentIndex = searchStartIndex + nextIndexInList
                                newCurrentItem = newMediaList.getOrNull(newCurrentIndex)
                                newIsSortingComplete = newCurrentItem == null
                            } else {
                                newCurrentItem = null
                                newIsSortingComplete = true
                            }
                        } else if (currentState.currentItem != null) {
                            // Current item was not deleted. Adjust index if needed.
                            // Count how many items *before* the current one were deleted.
                            val deletedBeforeCount = currentState.allMediaItems
                                .take(currentState.currentIndex)
                                .count { it.id in deletedIds }
                            newCurrentIndex = currentState.currentIndex - deletedBeforeCount
                        }

                        currentState.copy(
                            allMediaItems = newMediaList,
                            pendingChanges = newPendingChanges,
                            currentItem = newCurrentItem,
                            currentIndex = newCurrentIndex,
                            isSortingComplete = newIsSortingComplete,
                            toDelete = summary.toDelete,
                            toKeep = summary.toKeep,
                            toConvert = summary.toConvert,
                            groupedMoves = summary.groupedMoves
                        )
                    }
                    // Plan A-1: a photo that vanished must not leave a `PENDING_*` row behind, or the
                    // next recovery pass would rebuild a card whose file does not exist.
                    clearTaskDecisions(deletedIds)
                    refreshQueueItemStatuses()
                }
            }
        }
    }

    /**
     * Opens the read-only photo browser for an already completed task.
     *
     * This is the fix for "a finished task can no longer be opened without resetting it": the
     * completed panel offers kept / processed / all / skipped entries. Each one presets the jump
     * sheet's status filter, lands on the first matching photo and marks the session as reviewing,
     * so the user can look through every photo without any swipe mutating the task or its progress.
     */
    fun startCompletedReview(mode: CompletedTaskReviewPolicy.ReviewMode) {
        val state = _uiState.value
        if (state.allMediaItems.isEmpty()) return
        val filters = CompletedTaskReviewPolicy.filterFor(mode)
        val firstMatchIndex = state.allMediaItems.indexOfFirst { item ->
            val status = state.itemStatusByPath[item.id]
            filters.isEmpty() || filters.any { it.matches(status) }
        }
        val targetIndex = if (firstMatchIndex == -1) 0 else firstMatchIndex
        _uiState.update {
            it.copy(
                isReviewingCompleted = true,
                currentIndex = targetIndex,
                currentItem = it.allMediaItems.getOrNull(targetIndex),
                isSortingComplete = false,
                isTaskCompleted = true,
                queueJumpQuery = "",
                queueJumpSelectedDate = null,
                queueJumpDateRange = null,
                queueJumpOnlyExternalNew = false,
                queueJumpStatusFilters = filters,
                isFilteredViewActive = false,
                activeFilterSpec = null,
                isFilteredViewExhausted = false,
                filteredIndices = emptyList(),
                showQueueJumpSheet = true,
                showSummarySheet = false,
                error = null,
                videoPlaybackPosition = 0L,
                videoPlaybackSpeed = _defaultVideoSpeed,
                isVideoMuted = true,
                isCurrentItemPendingConversion = false
            ).withDerivedConversionFlag()
        }
    }

    /** Leaves the read-only completed-task browser and returns to the completion panel. */
    fun exitCompletedReview() {
        if (!_uiState.value.isReviewingCompleted) return
        _uiState.update {
            it.copy(
                isReviewingCompleted = false,
                isSortingComplete = true,
                currentItem = null,
                isTaskCompleted = true,
                showQueueJumpSheet = false,
                queueJumpQuery = "",
                queueJumpSelectedDate = null,
                queueJumpDateRange = null,
                queueJumpStatusFilters = emptySet(),
                queueJumpOnlyExternalNew = false,
                isFilteredViewActive = false,
                activeFilterSpec = null,
                isFilteredViewExhausted = false,
                filteredIndices = emptyList(),
                showSummarySheet = false
            )
        }
        // External changes were ignored while reviewing (read-only); reconcile once back on the
        // completion panel so new or vanished photos are picked up now.
        requestExternalSync()
    }

    /**
     * Jumps to the next/previous photo while reviewing a completed task.
     *
     * Read-only navigation: never writes the task's anchor or progress, and never touches the
     * pending batch (which is empty in review mode).
     */
    fun stepCompletedReview(delta: Int) {
        val state = _uiState.value
        if (!state.isReviewingCompleted || state.allMediaItems.isEmpty()) return
        val next = if (state.isFilteredViewActive && state.activeFilterSpec != null) {
            QueueFilteredViewPolicy.stepIndex(
                matchingIndices = state.filteredIndices,
                currentIndex = state.currentIndex,
                delta = delta
            )
        } else {
            val filters = state.queueJumpStatusFilters
            // Step within the slice the user picked (kept / processed / all): an empty filter set is
            // "all photos", any non-empty set walks only the photos whose status maps into it.
            val step = if (delta >= 0) 1 else -1
            var cursor = state.currentIndex + step
            var found = -1
            while (cursor in state.allMediaItems.indices) {
                val item = state.allMediaItems[cursor]
                val status = state.itemStatusByPath[item.id]
                if (filters.isEmpty() || filters.any { it.matches(status) }) {
                    found = cursor
                    break
                }
                cursor += step
            }
            found
        }
        if (next == -1 || next == state.currentIndex) return
        _uiState.update {
            it.copy(
                currentIndex = next,
                currentItem = it.allMediaItems.getOrNull(next),
                isSortingComplete = false,
                isFilteredViewExhausted = false,
                videoPlaybackPosition = 0L,
                videoPlaybackSpeed = _defaultVideoSpeed,
                isVideoMuted = true,
                isCurrentItemPendingConversion = false
            ).withDerivedConversionFlag()
        }
    }

    /**
     * Loads (or reloads) the organizing task [taskId] and builds the swiper queue from it.
     *
     * Repeated calls for the same task are ignored while a queue is already present, which
     * keeps rotation and recomposition cheap.
     */
    fun initializeTask(taskId: Long) {
        if (this.currentTaskId == taskId && !_uiState.value.isLoading && _uiState.value.allMediaItems.isNotEmpty()) return
        this.currentTaskId = taskId
        loadTaskMedia()
    }

    /** Re-reads the current task from disk; used by retry, reset and external-change refreshes. */
    private fun reloadTask() {
        loadTaskMedia()
    }

    /** Retry hook for the error state: forces a fresh load of the current task. */
    fun retryLoad() {
        loadTaskMedia()
    }

    /**
     * Reconciles the open queue with the album as it looks right now.
     *
     * This is the single place external edits are applied: photos deleted by another app are
     * dropped without moving the pointer off the photo the user is looking at, and photos added
     * by another app are either appended to the tail ([ExternalNewMediaStrategy.AUTO_APPEND]) or
     * offered through the banner ([ExternalNewMediaStrategy.PROMPT_MANUAL]).
     *
     * The pure decision logic lives in [TaskQueueSyncEngine]; this method only feeds it the
     * current state and applies the result back.
     */
    private suspend fun syncWithExternalChanges() {
        val state = _uiState.value
        // Nothing to reconcile yet, or the reconciliation is already running.
        if (syncInFlight || state.isLoading || bucketIds.isEmpty()) return
        // The read-only review of a finished task must not be interrupted by a background sync
        // flipping it back onto the completion panel; the queue is reloaded when review exits.
        if (state.isReviewingCompleted) return
        syncInFlight = true
        try {
            val latest = mutableListOf<MediaItem>()
            // forceRefresh: something outside the app touched MediaStore, so the cached album snapshot
            // is exactly the thing that must not be trusted here.
            mediaRepository.getMediaFromBuckets(bucketIds, state.sortOrder, forceRefresh = true)
                .collect { latest.addAll(it) }
            val latestOrdered = latest.distinctBy { it.id }
            if (latestOrdered.isEmpty() && state.allMediaItems.isEmpty()) return

            val known = taskDecidedPaths +
                state.sessionSkippedMediaIds +
                sessionProcessedMediaIds +
                state.pendingChanges.map { it.item.id } +
                legacyProcessedIds

            val result = TaskQueueSyncEngine.sync(
                QueueSyncInput(
                    currentQueue = state.allMediaItems,
                    currentIndex = state.currentIndex,
                    anchorMediaPath = restoredAnchorPath ?: state.currentItem?.id,
                    pendingChangePaths = state.pendingChanges.map { it.item.id },
                    knownMediaPaths = known,
                    latestMedia = latestOrdered,
                    strategy = externalNewMediaStrategy,
                    acceptedExternalPaths = acceptedExternalPaths
                )
            )

            val nothingToDo = !result.hasQueueChanges &&
                result.pendingExternalNewMedia.size == state.pendingExternalNewMedia.size
            if (nothingToDo) return

            // Keep the "NEW" flags of photos that are still around and mark fresh appends.
            val keptFlags = TaskQueueSyncEngine.retainNewExternalFlags(
                persistedPaths = restoredNewExternalPaths + state.newExternalPaths,
                queuePaths = result.queue.map { it.id }
            )
            val newFlags = TaskQueueSyncEngine.newExternalPathsToPersist(keptFlags, result.appendedPaths)
            restoredNewExternalPaths = newFlags

            val allNowDecided = result.queue.isNotEmpty() && result.queue.all { it.id in known }
            val trulyCompleted = (result.isQueueEmpty || allNowDecided) && state.pendingChanges.isEmpty()
            _uiState.update { current ->
                val base = current.copy(
                    allMediaItems = result.queue,
                    currentIndex = result.currentIndex,
                    currentItem = result.currentItem,
                    totalCount = result.queue.size,
                    pendingExternalNewMedia = result.pendingExternalNewMedia,
                    newExternalPaths = newFlags,
                    isSortingComplete = result.isQueueEmpty || allNowDecided,
                    isTaskCompleted = trulyCompleted
                )
                val spec = current.activeFilterSpec
                if (current.isFilteredViewActive && spec != null) {
                    val newStatuses = computeItemStatusByPath(
                        pendingChanges = base.pendingChanges,
                        skippedPaths = base.sessionSkippedMediaIds,
                        folderIdToNameMap = base.folderIdToNameMap
                    )
                    val newFiltered = QueueFilteredViewPolicy.matchingIndices(
                        queue = result.queue,
                        spec = spec,
                        statusByPath = newStatuses,
                        newExternalPaths = newFlags
                    )
                    if (result.isQueueEmpty || (allNowDecided && base.pendingChanges.isEmpty())) {
                        base.copy(
                            itemStatusByPath = newStatuses,
                            isFilteredViewActive = false,
                            activeFilterSpec = null,
                            isFilteredViewExhausted = false,
                            filteredIndices = emptyList()
                        )
                    } else {
                        val reconciled = QueueFilteredViewPolicy.reconcileCurrentIndex(
                            queue = result.queue,
                            matchingIndices = newFiltered,
                            currentItemPath = current.currentItem?.id,
                            fallbackIndex = current.currentIndex
                        )
                        base.copy(
                            itemStatusByPath = newStatuses,
                            filteredIndices = newFiltered,
                            currentIndex = if (reconciled != -1) reconciled else current.currentIndex.coerceIn(0, maxOf(0, result.queue.lastIndex)),
                            currentItem = if (reconciled != -1) result.queue.getOrNull(reconciled) else null,
                            isFilteredViewExhausted = reconciled == -1,
                            isSortingComplete = false,
                            isTaskCompleted = false
                        )
                    }
                } else {
                    base
                }
            }
            prewarmNextImages()

            if (result.removedPaths.isNotEmpty()) {
                // Split "we did this" from "someone else did this". Without the split, every photo
                // the app had just trashed or moved came back as a scary external-removal toast
                // when MediaStore reported our own change a few hundred milliseconds later.
                val locallyDecidedPaths = state.pendingChanges
                    .filter { change ->
                        when (change.action) {
                            is SwiperAction.Delete, is SwiperAction.Move,
                            is SwiperAction.ScreenshotAndDelete -> true
                            else -> false
                        }
                    }
                    .map { it.item.id } + taskDecisionByPath
                    .filterValues { it == MediaDecision.DELETE || it == MediaDecision.MOVE }
                    .keys
                val trashedPaths = try {
                    trashRepository.getTrashedOriginalPaths()
                } catch (e: Exception) {
                    Log.w(logTag, "Could not read trashed paths while filtering removals.", e)
                    emptySet()
                }
                val trulyExternalRemoved = ExternalRemovalFilter.filterTrulyExternal(
                    vanishedPaths = result.removedPaths,
                    appRemovedPaths = appRemovedPaths,
                    locallyDecidedPaths = locallyDecidedPaths,
                    trashedPaths = trashedPaths
                )
                val silentlyDropped = ExternalRemovalFilter.filterSilentlyDropped(
                    vanishedPaths = result.removedPaths,
                    appRemovedPaths = appRemovedPaths,
                    locallyDecidedPaths = locallyDecidedPaths,
                    trashedPaths = trashedPaths
                )

                if (trulyExternalRemoved.isNotEmpty()) {
                    showToast(
                        context.resources.getQuantityString(
                            R.plurals.external_removed_toast,
                            trulyExternalRemoved.size,
                            trulyExternalRemoved.size
                        )
                    )
                } else {
                    Log.d(
                        logTag,
                        "Suppressed the external-removal toast for ${silentlyDropped.size} " +
                            "paths this app removed itself."
                    )
                }
                // Decisions on photos that no longer exist can never be applied, so drop them from
                // the pending batch as well and let the summary lists + status pills catch up.
                val removedSet = result.removedPaths.toSet()
                val survivingChanges = state.pendingChanges.filterNot { it.item.id in removedSet }
                if (survivingChanges.size != state.pendingChanges.size) {
                    _uiState.update { current ->
                        current.withPendingChanges(survivingChanges)
                    }
                    refreshQueueItemStatuses()
                }
                clearTaskDecisions(removedSet)
            }
            if (result.appendedPaths.isNotEmpty()) {
                persistNewExternalFlags(result.appendedPaths)
                showToast(
                    context.resources.getQuantityString(
                        R.plurals.external_new_media_appended_toast,
                        result.appendedPaths.size,
                        result.appendedPaths.size
                    )
                )
            }
            if (result.hasQueueChanges) {
                persistTaskProgress(completed = result.isQueueEmpty)
            }
        } catch (e: Exception) {
            Log.e(logTag, "External MediaStore sync failed.", e)
        } finally {
            syncInFlight = false
        }
    }

    /**
     * Pulls the photos the banner offered into the end of the queue.
     *
     * Only used with [ExternalNewMediaStrategy.PROMPT_MANUAL]: the user asked for these specific
     * photos, so they are appended immediately and marked as new.
     */
    fun acceptPendingExternalNewMedia() {
        val state = _uiState.value
        val pending = state.pendingExternalNewMedia
        if (pending.isEmpty()) return
        acceptedExternalPaths.addAll(pending.map { it.id })
        _uiState.update { it.copy(pendingExternalNewMedia = emptyList()) }
        viewModelScope.launch {
            syncWithExternalChanges()
            if (pending.isNotEmpty()) {
                showToast(context.getString(R.string.external_new_media_accepted_toast, pending.size))
            }
        }
    }

    /** Hides the banner without pulling the photos in; they stay staged until the next sync. */
    fun dismissPendingExternalNewMedia() {
        _uiState.update { it.copy(pendingExternalNewMedia = emptyList()) }
    }

    /**
     * Stores the "NEW" flag for [paths] so the badge survives leaving and re-entering the task.
     *
     * The flag is written on the existing task state row, or on a fresh pending row when the
     * photo never had one.
     */
    private fun persistNewExternalFlags(paths: Collection<String>) {
        val taskId = currentTaskId
        if (taskId <= 0L || paths.isEmpty()) return
        val knownPaths = taskDecidedPaths + _uiState.value.sessionSkippedMediaIds
        viewModelScope.launch {
            paths.forEach { path ->
                if (path in knownPaths) return@forEach
                taskRepository.saveState(
                    taskId = taskId,
                    mediaPath = path,
                    mediaId = 0L,
                    decision = MediaDecision.PENDING,
                    targetBucketPath = null,
                    isNewExternal = true
                )
            }
            Log.d(logTag, "Marked ${paths.size} externally added photos as new.")
        }
    }

    private fun loadTaskMedia() {
        val taskId = currentTaskId
        unindexedFileCounter.set(0)

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    allMediaItems = emptyList(),
                    currentIndex = 0,
                    currentItem = null,
                    isSortingComplete = false,
                    isTaskCompleted = false,
                    isReviewingCompleted = false,
                    showQueueJumpSheet = false,
                    queueJumpStatusFilters = emptySet(),
                    queueJumpQuery = "",
                    queueJumpSelectedDate = null,
                    queueJumpDateRange = null,
                    queueJumpOnlyExternalNew = false,
                    isFilteredViewActive = false,
                    activeFilterSpec = null,
                    isFilteredViewExhausted = false,
                    filteredIndices = emptyList()
                )
            }

            val unindexedToPrewarm = linkedSetOf<String>()
            try {
                // Fix 7: read the stored preference directly. `folderBarLayout` is a WhileSubscribed
                // StateFlow, so `.first()` here only ever returned its HORIZONTAL initial value and
                // the VERTICAL setting looked ignored.
                val initialLayout = preferencesRepository.folderBarLayoutFlow.first()
                val lastExpandedState = preferencesRepository.bottomBarExpandedFlow.first()
                _uiState.update { it.copy(isFolderBarExpanded = initialLayout == FolderBarLayout.VERTICAL || lastExpandedState) }

                val latestProcessedPaths = if (_rememberProcessedMediaEnabled) {
                    preferencesRepository.processedMediaPathsFlow.first()
                } else {
                    emptySet()
                }
                processedMediaIds = latestProcessedPaths

                // ----- Resolve the task: albums, order, anchor and already made decisions -----
                val task: OrganizationTaskEntity? = if (taskId > 0L) taskRepository.getTask(taskId) else null
                currentTaskStoredStatus = task?.status ?: TaskStatus.ACTIVE
                val sortOrder = task?.sortOrderValue ?: MediaSortOrder.DATE_MODIFIED_DESC
                val anchorPath = task?.anchorMediaPath
                restoredAnchorPath = anchorPath
                val states = if (taskId > 0L) taskRepository.getStates(taskId) else emptyList()
                taskDecidedPaths = states
                    .filter { MediaDecision.isFinal(it.decision) }
                    .map { it.mediaPath }
                    .toSet()
                // Kept separately from the path set: the jump sheet needs the decision kind and the
                // move target to paint "kept" / "deleted" / "moved to ..." pills.
                taskDecisionByPath = states
                    .filter { MediaDecision.isFinal(it.decision) }
                    .associate { it.mediaPath to it.decision }
                taskMoveTargetByPath = states
                    .filter { it.decision == MediaDecision.MOVE }
                    .mapNotNull { state -> state.targetBucketPath?.let { state.mediaPath to it } }
                    .toMap()
                // Plan A-1: a swipe that was never applied is *not* a final decision. Before this
                // split existed, those rows were written as DELETE / MOVE and filtered the photos out
                // of the queue here - a process kill then lost every unapplied swipe for good.
                val storedPendingStates = states.filter { MediaDecision.isPendingExecution(it.decision) }
                // Pending swipes also have to paint a pill on the jump sheet even before they are
                // rebuilt into the batch below (an orphaned row or a failed move destination must not
                // read as "already deleted").
                taskDecisionByPath = taskDecisionByPath +
                    storedPendingStates.associate { it.mediaPath to it.decision }
                taskMoveTargetByPath = taskMoveTargetByPath +
                    storedPendingStates
                        .filter { it.decision == MediaDecision.PENDING_MOVE }
                        .mapNotNull { state -> state.targetBucketPath?.let { state.mediaPath to it } }
                // Skipped-but-not-final photos are loaded back into the "review later" bucket, so the
                // "review skipped" action and the completion panel keep working after a restart.
                val restoredSkips = states
                    .filter { it.decision == MediaDecision.SKIP }
                    .map { it.mediaPath }
                    .toSet()
                // A task stores its album list as JSON; a task-less session falls back to the route argument.
                val resolvedBuckets = task
                    ?.let { TaskBucketPathsCodec.decode(it.bucketPathsJson) }
                    ?.takeIf { it.isNotEmpty() }
                    ?: bucketIds
                bucketIds = resolvedBuckets

                // Seed/load this project's target albums (Room) so the quick bar reflects only
                // this project's destinations, and prune any album that disappeared from disk.
                reconcileTaskTargetAlbums(taskId)

                _uiState.update {
                    it.copy(
                        taskId = taskId,
                        taskTitle = task?.title.orEmpty(),
                        sortOrder = sortOrder,
                        processedCount = task?.processedCount ?: 0,
                        totalCount = task?.totalCount ?: 0,
                        isTaskCompleted = task?.status == TaskStatus.COMPLETED,
                        isReviewingCompleted = false,
                        sessionSkippedMediaIds = restoredSkips,
                        // The "NEW" badge survives a relaunch: the flag lives on the task state row.
                        newExternalPaths = states
                            .filter { it.isNewExternal }
                            .map { it.mediaPath }
                            .toSet()
                    )
                }
                if (taskId > 0L) {
                    restoredNewExternalPaths = states.filter { it.isNewExternal }.map { it.mediaPath }.toSet()
                }

                // ----- Plan A-1: rebuild the unapplied batch from Room -----
                // Runs *before* the queue is streamed, so `committedPaths()` already knows about the
                // restored swipes and does not offer the same photo a second time.
                if (storedPendingStates.isNotEmpty()) {
                    restoreUnappliedBatch(storedPendingStates)
                } else if (_uiState.value.pendingChanges.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            showRecoveryBanner = false,
                            recoveredPendingCount = 0,
                            recoveredDeleteCount = 0,
                            recoveredMoveCount = 0,
                            recoveredMissingMoveTargetCount = 0
                        )
                    }
                }

                var initialItemFound = false
                var anchorSeen = anchorPath == null
                val allItems = mutableListOf<MediaItem>()

                fun committedPaths(): Set<String> =
                    taskDecidedPaths + _uiState.value.sessionSkippedMediaIds +
                        sessionProcessedMediaIds +
                        _uiState.value.pendingChanges.map { it.item.id } +
                        legacyProcessedIds

                // Same rule as committedPaths(), fed through the tested pure helper so the
                // "what is left to review" question has exactly one implementation.
                fun firstUnprocessedIndex(): Int = ProgressSourcePolicy.firstUnprocessedIndex(
                    mediaIds = allItems.map { it.id },
                    taskDecidedPaths = taskDecidedPaths,
                    sessionProcessedPaths = sessionProcessedMediaIds,
                    pendingPaths = _uiState.value.pendingChanges.map { it.item.id }.toSet(),
                    sessionSkippedPaths = _uiState.value.sessionSkippedMediaIds,
                    legacyProcessedPaths = legacyProcessedIds
                )

                fun showItem(index: Int) {
                    initialItemFound = true
                    // The repository already streams the album in order, so appending is enough; the
                    // old `sortedByMediaOrder` here re-sorted the whole queue on every reveal.
                    val snapshot = allItems.toList()
                    _uiState.update {
                        it.copy(
                            allMediaItems = snapshot,
                            isLoading = false,
                            currentIndex = index,
                            currentItem = snapshot.getOrNull(index),
                            totalCount = snapshot.size,
                            videoPlaybackPosition = 0L,
                            videoPlaybackSpeed = _defaultVideoSpeed,
                            isCurrentItemPendingConversion = false
                        ).withDerivedConversionFlag()
                    }
                    prewarmNextImages()
                }

                mediaRepository.getMediaFromBuckets(bucketIds, sortOrder)
                    .onCompletion {
                        if (!initialItemFound) {
                            val committed = committedPaths()
                            val queued = allItems.toList()
                            val fallbackIndex = firstUnprocessedIndex()
                            if (fallbackIndex != -1) {
                                showItem(fallbackIndex)
                            } else {
                                // Plan A-1: "every photo is committed" is only "finished" when
                                // nothing is waiting in the apply sheet. With a restored batch the
                                // queue is exhausted but the work is not done.
                                val finished = queued.isNotEmpty() &&
                                    queued.all { it.id in committed } &&
                                    _uiState.value.pendingChanges.isEmpty()
                                _uiState.update {
                                    it.copy(
                                        isLoading = false,
                                        isSortingComplete = true,
                                        currentItem = null,
                                        allMediaItems = queued,
                                        totalCount = queued.size,
                                        isTaskCompleted = finished,
                                        isReviewingCompleted = false
                                    )
                                }
                                if (finished && taskId > 0L) {
                                    persistTaskProgress(completed = true)
                                }
                            }
                        }
                    }
                    .collect { newBatch ->
                        val unindexedInBatch = newBatch.filter { it.uri.scheme == "file" }.map { it.id }
                        if (unindexedInBatch.isNotEmpty()) {
                            unindexedFileCounter.addAndGet(unindexedInBatch.size)
                            unindexedToPrewarm.addAll(unindexedInBatch)
                        }

                        // Batches arrive already ordered, so the queue is extended, never re-sorted.
                        // A 13'000 photo album used to be re-sorted (and re-emitted to Compose) on
                        // every one of its 660 batches; now the list only grows.
                        allItems.addAll(newBatch)

                        if (!initialItemFound) {
                            val committed = committedPaths()
                            if (!anchorSeen) {
                                anchorSeen = newBatch.any { it.id == anchorPath }
                            }

                            if (anchorSeen) {
                                val anchorIndex = if (anchorPath == null) -1 else allItems.indexOfFirst { it.id == anchorPath }
                                val candidateIndex = when {
                                    anchorIndex == -1 -> allItems.indexOfFirst { it.id !in committed }
                                    allItems[anchorIndex].id !in committed -> anchorIndex
                                    else -> {
                                        // The anchor was already dealt with: resume at the nearest
                                        // following unprocessed photo, wrapping to the start otherwise.
                                        val after = allItems.drop(anchorIndex + 1).indexOfFirst { it.id !in committed }
                                        if (after != -1) {
                                            anchorIndex + 1 + after
                                        } else {
                                            allItems.take(anchorIndex).indexOfFirst { it.id !in committed }
                                        }
                                    }
                                }
                                if (candidateIndex != -1) {
                                    showItem(candidateIndex)
                                }
                            }
                        } else {
                            // The visible card cannot move any more: its index is stable because the
                            // queue only ever grows at the tail.
                            _uiState.update {
                                it.copy(
                                    allMediaItems = allItems.toList(),
                                    totalCount = allItems.size
                                )
                            }
                        }
                    }

            } catch (e: Exception) {
                val errorMessage = context.getString(R.string.failed_load_media_prefix, e.message)
                _uiState.update { it.copy(isLoading = false, error = errorMessage) }
            }
            if (unindexedToPrewarm.isNotEmpty()) {
                val batchToWarm = unindexedToPrewarm.toList()
                viewModelScope.launch(Dispatchers.IO) {
                    Log.d(jitlogTag, "Queueing ${batchToWarm.size} unique un-indexed files for single background pre-warming.")
                    thumbnailPrewarmer.prewarm(batchToWarm)
                }
            }
            // The queue is known now: let the jump sheet paint a status pill for every row.
            refreshQueueItemStatuses()
        }
    }

    /**
     * Rebuilds the "queued but never applied" batch from the task's own state rows (plan A-1).
     *
     * This is the other half of the fix whose first half is `persistPendingDecision()`: a swipe now
     * stores `PENDING_DELETE` / `PENDING_MOVE`, and this method turns those rows back into real
     * `PendingChange` entries, so "swipe a few photos, clear the app from recents, open the task
     * again" lands on the summary sheet with the same batch instead of losing it.
     *
     * The decision logic is in [PendingRecoveryPolicy] (unit tested); this method only supplies the
     * two facts the policy cannot know - whether the photo still exists and whether a move
     * destination is still a directory - and then performs the cleanups the policy asked for.
     *
     * Failures are logged rather than thrown: a broken recovery must never stop the queue from
     * loading, or the user would be locked out of a task they can still work on.
     */
    private suspend fun restoreUnappliedBatch(storedPendingStates: List<TaskMediaStateEntity>) {
        val taskId = currentTaskId
        if (taskId <= 0L || storedPendingStates.isEmpty()) return

        try {
            // Resolve the photos straight from their paths. Deliberately *not* a full album stream:
            // this runs while `loadTaskMedia()` is about to stream the same albums, and
            // `getMediaItemsFromPaths` already answers the only question the policy asks (does the
            // file still exist), for a handful of paths instead of a 13'000 photo album.
            val availableItems = withContext(Dispatchers.IO) {
                mediaRepository.getMediaItemsFromPaths(storedPendingStates.map { it.mediaPath })
                    .associateBy { it.id }
            }

            val inMemoryChanges = _uiState.value.pendingChanges
            // Resolve every move destination once, off the main thread, before the pure policy runs:
            // the policy is synchronous on purpose (it is the unit-tested part), so the file system
            // questions are answered here.
            val moveTargets = storedPendingStates
                .filter { it.decision == MediaDecision.PENDING_MOVE }
                .mapNotNull { it.targetBucketPath }
                .toSet()
            val existingMoveTargets: Set<String> = if (moveTargets.isEmpty()) {
                emptySet()
            } else {
                withContext(Dispatchers.IO) {
                    moveTargets.filter { target ->
                        try {
                            File(target).isDirectory
                        } catch (e: SecurityException) {
                            // Reading the path is refused: treat it as gone rather than re-queue a
                            // move that would fail on apply.
                            Log.w(logTag, "Cannot stat the move target '$target'.", e)
                            false
                        }
                    }.toSet()
                }
            }

            val result = PendingRecoveryPolicy.recover(
                states = storedPendingStates.map { state ->
                    PendingRecoveryPolicy.StoredState(
                        mediaPath = state.mediaPath,
                        decision = state.decision,
                        targetBucketPath = state.targetBucketPath,
                        updatedAt = state.updatedAt
                    )
                },
                existing = inMemoryChanges.map { change ->
                    PendingRecoveryPolicy.ExistingChange(
                        mediaPath = change.itemPath,
                        kind = change.action.toRecoveryKind(),
                        targetFolderPath = (change.action as? SwiperAction.Move)?.targetFolderPath,
                        timestamp = change.timestamp
                    )
                },
                sourceExists = { path -> availableItems.containsKey(path) },
                moveTargetIsDirectory = { target -> target != null && target in existingMoveTargets },
                fallbackTimestampBase = System.currentTimeMillis()
            )

            // Rows whose photo or destination disappeared can never be applied: drop them so no
            // phantom entry stays in the database. This is also what keeps the jump sheet honest.
            if (result.pathsToClear.isNotEmpty()) {
                taskRepository.clearStates(taskId, result.pathsToClear)
                taskDecisionByPath = taskDecisionByPath - result.pathsToClear.toSet()
                taskMoveTargetByPath = taskMoveTargetByPath - result.pathsToClear.toSet()
                Log.d(
                    logTag,
                    "restoreUnappliedBatch: cleared ${result.orphanPaths.size} orphan row(s) and " +
                        "${result.missingMoveTargetPaths.size} row(s) with a missing move target."
                )
            }

            // Only the rows Room contributed are "restored"; entries still held in `SavedStateHandle`
            // were already in the batch and must not be announced as recovered a second time.
            val restoredCandidates = result.recovered.filterNot { it.fromMemory }
            if (restoredCandidates.isEmpty()) {
                // The batch survived in memory. Nothing was lost, so no strip - but a vanished move
                // destination still deserves the explanation.
                if (result.missingMoveTargetCount > 0) {
                    _uiState.update {
                        it.copy(
                            showRecoveryBanner = true,
                            recoveredPendingCount = 0,
                            recoveredDeleteCount = 0,
                            recoveredMoveCount = 0,
                            recoveredMissingMoveTargetCount = result.missingMoveTargetCount
                        )
                    }
                }
                return
            }

            val recoveredChanges = restoredCandidates.mapNotNull { candidate ->
                // `getMediaItemsFromPaths` only returns files that still exist, and the policy already
                // filtered on `sourceExists`, so this is a "cannot happen" guard, not a real branch.
                val item = availableItems[candidate.mediaPath] ?: return@mapNotNull null
                // A PENDING_DELETE row does not record whether the swipe was a plain delete or a
                // "screenshot then delete": the frame timestamp lives only in the UI action. Degrading
                // to a plain delete is the only reconstruction that keeps the destructive half of the
                // user's decision, which is what the row was written for.
                val action = when (candidate.kind) {
                    PendingRecoveryPolicy.Kind.KEEP -> SwiperAction.Keep(item)
                    PendingRecoveryPolicy.Kind.DELETE -> SwiperAction.Delete(item)
                    PendingRecoveryPolicy.Kind.MOVE ->
                        SwiperAction.Move(item, candidate.targetFolderPath.orEmpty())
                    PendingRecoveryPolicy.Kind.CONVERT -> SwiperAction.Screenshot(item)
                    PendingRecoveryPolicy.Kind.CONVERT_AND_DELETE -> SwiperAction.Delete(item)
                }
                PendingChange(item = item, action = action, timestamp = candidate.timestamp)
            }

            if (recoveredChanges.isEmpty()) return

            _uiState.update { currentState ->
                currentState.withPendingChanges(
                    // `upsertAll` keeps one change per photo, so a photo already in the batch from
                    // memory can never end up in two summary sections.
                    PendingChangePolicy.upsertAll(
                        existing = currentState.pendingChanges,
                        incoming = recoveredChanges,
                        pathOf = PendingChange::itemPath
                    )
                ).copy(
                    showRecoveryBanner = true,
                    recoveredPendingCount = recoveredChanges.size,
                    recoveredDeleteCount = restoredCandidates.count {
                        it.kind == PendingRecoveryPolicy.Kind.DELETE ||
                            it.kind == PendingRecoveryPolicy.Kind.CONVERT_AND_DELETE
                    },
                    recoveredMoveCount = restoredCandidates.count {
                        it.kind == PendingRecoveryPolicy.Kind.MOVE
                    },
                    recoveredMissingMoveTargetCount = result.missingMoveTargetCount,
                    // A restored batch means there is work left. The summary sheet is where the user
                    // confirms it, but opening it unasked would hide the queue behind a sheet.
                    isTaskCompleted = false,
                    isReviewingCompleted = false
                )
            }
            Log.d(
                logTag,
                "restoreUnappliedBatch: restored ${recoveredChanges.size} unapplied change(s) " +
                    "(${result.pendingDeleteCount} delete, ${result.pendingMoveCount} move), " +
                    "${result.missingSourceCount} photo(s) gone, " +
                    "${result.missingMoveTargetCount} move target(s) gone."
            )
        } catch (e: Exception) {
            Log.e(logTag, "restoreUnappliedBatch failed; the queue loads without the restored batch.", e)
        }
    }

    /** The [PendingRecoveryPolicy.Kind] of one queued action. */
    private fun SwiperAction.toRecoveryKind(): PendingRecoveryPolicy.Kind = when (this) {
        is SwiperAction.Keep -> PendingRecoveryPolicy.Kind.KEEP
        is SwiperAction.Delete -> PendingRecoveryPolicy.Kind.DELETE
        is SwiperAction.Move -> PendingRecoveryPolicy.Kind.MOVE
        is SwiperAction.Screenshot -> PendingRecoveryPolicy.Kind.CONVERT
        is SwiperAction.ScreenshotAndDelete -> PendingRecoveryPolicy.Kind.CONVERT_AND_DELETE
    }

    private fun processSummaryLists(changes: List<PendingChange>, folderIdToNameMap: Map<String, String>): SummaryLists {
        val toDelete = changes.filter { it.action is SwiperAction.Delete || it.action is SwiperAction.ScreenshotAndDelete }
        val toKeep = changes.filter { it.action is SwiperAction.Keep }
        val toConvert = changes.filter {
            it.action is SwiperAction.Screenshot || it.action is SwiperAction.ScreenshotAndDelete
        }

        val movedChanges = changes.filter { it.action is SwiperAction.Move }
        val groupedMoves = movedChanges
            .groupBy { (it.action as SwiperAction.Move).targetFolderPath }
            .toList()
            .sortedBy { (folderId, _) -> folderIdToNameMap[folderId]?.lowercase() ?: folderId }

        return SummaryLists(toDelete, toKeep, toConvert, groupedMoves)
    }

    /**
     * Swaps the whole pending queue for [changes] and refreshes every derived list in one step.
     *
     * The summary sheet renders pre-grouped lists, so every write to `pendingChanges` has to move
     * them together; letting the two drift apart is what used to leave a photo visible in both the
     * "delete" and "keep" sections.
     */
    private fun SwiperUiState.withPendingChanges(changes: List<PendingChange>): SwiperUiState {
        val summary = processSummaryLists(changes, folderIdToNameMap)
        return copy(
            pendingChanges = changes,
            toDelete = summary.toDelete,
            toKeep = summary.toKeep,
            toConvert = summary.toConvert,
            groupedMoves = summary.groupedMoves
        ).withDerivedConversionFlag()
    }

    /**
     * True for actions that wait for a video-frame conversion (`Screenshot` / `ScreenshotAndDelete`).
     */
    private fun PendingChange.isConversionAction(): Boolean =
        action is SwiperAction.Screenshot || action is SwiperAction.ScreenshotAndDelete

    /**
     * Re-derives [SwiperUiState.isCurrentItemPendingConversion] from the pending queue.
     *
     * The flag drives whether the swipe-up / take-frame button of a video is enabled, so it must
     * follow the queue rather than a one-off write: changing a queued row's action in the summary
     * sheet, restoring the queue from `SavedStateHandle` or settling a single row can all change
     * the answer while the video is in front of the user.
     */
    private fun SwiperUiState.withDerivedConversionFlag(): SwiperUiState =
        copy(
            isCurrentItemPendingConversion = PendingConversionPolicy.isCurrentItemPendingConversion(
                currentPath = currentItem?.id,
                pending = pendingChanges,
                pathOf = PendingChange::itemPath,
                isConversion = { change -> change.isConversionAction() }
            )
        )

    /**
     * Recomputes [SwiperUiState.itemStatusByPath], the per-photo state the jump sheet paints.
     *
     * Three independent sources are merged by priority: the pending queue (highest - it describes
     * what is about to happen), the decisions the task already stores, and the photos skipped in
     * this session. Photos absent from the result are simply unprocessed.
     */
    private fun computeItemStatusByPath(
        pendingChanges: List<PendingChange>,
        skippedPaths: Set<String>,
        folderIdToNameMap: Map<String, String>
    ): Map<String, QueueItemStatus> = QueueItemStatus.buildStatusMap(
        pending = pendingChanges.map { change ->
            // A screenshot conversion leaves the original video in place, so for the queue it
            // counts as a keep: that is exactly what the user will end up with.
            val kind = when (change.action) {
                is SwiperAction.Keep, is SwiperAction.Screenshot -> PendingStatusKind.KEEP
                is SwiperAction.Delete, is SwiperAction.ScreenshotAndDelete -> PendingStatusKind.DELETE
                is SwiperAction.Move -> PendingStatusKind.MOVE
            }
            val targetName = (change.action as? SwiperAction.Move)?.let { action ->
                folderIdToNameMap[action.targetFolderPath] ?: File(action.targetFolderPath).name
            }.orEmpty()
            PendingStatus(change.item.id, kind, targetName)
        },
        decisions = taskDecisionByPath,
        skippedPaths = skippedPaths,
        moveTargets = taskMoveTargetByPath.mapValues { (_, target) ->
            folderIdToNameMap[target] ?: File(target).name
        }
    )

    private fun refreshQueueItemStatuses() {
        _uiState.update { state ->
            val statuses = computeItemStatusByPath(
                pendingChanges = state.pendingChanges,
                skippedPaths = state.sessionSkippedMediaIds,
                folderIdToNameMap = state.folderIdToNameMap
            )
            val spec = state.activeFilterSpec
            if (state.isFilteredViewActive && spec != null) {
                val newFiltered = QueueFilteredViewPolicy.matchingIndices(
                    queue = state.allMediaItems,
                    spec = spec,
                    statusByPath = statuses,
                    newExternalPaths = state.newExternalPaths
                )
                state.copy(
                    itemStatusByPath = statuses,
                    filteredIndices = newFiltered
                )
            } else {
                state.copy(itemStatusByPath = statuses)
            }
        }
    }

    /** Human readable album name of a queued move, for the status pill. */
    private fun PendingChange.targetFolderName(): String {
        val action = action
        if (action !is SwiperAction.Move) return ""
        return _uiState.value.folderIdToNameMap[action.targetFolderPath]
            ?: File(action.targetFolderPath).name
    }

    /** Folder names for photos the task already moved, keyed by media path. */
    private fun SwiperUiState.taskMoveTargetNames(): Map<String, String> {
        if (taskMoveTargetByPath.isEmpty()) return emptyMap()
        return taskMoveTargetByPath.mapValues { (_, target) ->
            folderIdToNameMap[target] ?: File(target).name
        }
    }

    private fun processAndAdvance(change: PendingChange? = null, skipCurrent: Boolean = false) {
        // A completed task opened for review is read-only: swiping, keeping, deleting or moving a
        // photo must never rewrite the task's decisions or progress. Closing the review and
        // resetting the task explicitly are the only ways to change it.
        if (_uiState.value.isReviewingCompleted) return
        change?.let { coilPreloader.preload(listOf(it.item)) }
        prewarmNextImages()
        // Captured before the queue advances: this is the photo that "skip" sets aside.
        val skippedItem = if (skipCurrent) _uiState.value.currentItem else null

        viewModelScope.launch {
            _uiState.update { currentState ->
                val itemToProcess = currentState.currentItem ?: return@update currentState

                // Step 1: Determine new lists of changes and skips.
                // The upsert drops any earlier entry for the same photo, so an item can never sit in
                // both "to keep" and "to delete" at once - that duplication produced two identical
                // LazyColumn keys and crashed the summary sheet.
                val newPendingChanges = if (change != null) {
                    PendingChangePolicy.upsert(currentState.pendingChanges, change, PendingChange::itemPath)
                } else {
                    currentState.pendingChanges
                }
                val newSkippedIds = if (skipCurrent) {
                    currentState.sessionSkippedMediaIds + itemToProcess.id
                } else {
                    currentState.sessionSkippedMediaIds
                }

                // Step 2: Recompute status map synchronously so filtered view stays consistent
                val newStatusByPath = computeItemStatusByPath(
                    pendingChanges = newPendingChanges,
                    skippedPaths = newSkippedIds,
                    folderIdToNameMap = currentState.folderIdToNameMap
                )
                val allProcessedIds = sessionProcessedMediaIds +
                        legacyProcessedIds +
                        newPendingChanges.map { it.item.id }.toSet() +
                        newSkippedIds
                val realCommittedIds = taskDecidedPaths + allProcessedIds

                val activeSpec = if (currentState.isFilteredViewActive) currentState.activeFilterSpec else null

                val nextItem: MediaItem?
                val nextIndex: Int
                val isSortingComplete: Boolean
                val isTaskCompleted: Boolean
                val showSummarySheet: Boolean
                val isFilteredViewActiveNext: Boolean
                val activeFilterSpecNext: QueueFilteredViewSpec?
                val isFilteredViewExhaustedNext: Boolean
                val newFilteredIndices: List<Int>

                if (activeSpec != null) {
                    val recomputedFiltered = QueueFilteredViewPolicy.matchingIndices(
                        queue = currentState.allMediaItems,
                        spec = activeSpec,
                        statusByPath = newStatusByPath,
                        newExternalPaths = currentState.newExternalPaths
                    )
                    val nextFilteredIndex = QueueFilteredViewPolicy.nextIndexAfterAction(
                        queue = currentState.allMediaItems,
                        matchingIndices = recomputedFiltered,
                        actedIndex = currentState.currentIndex,
                        spec = activeSpec,
                        handledIds = realCommittedIds
                    )
                    if (nextFilteredIndex != -1) {
                        nextIndex = nextFilteredIndex
                        nextItem = currentState.allMediaItems.getOrNull(nextFilteredIndex)
                        isSortingComplete = false
                        isTaskCompleted = false
                        showSummarySheet = false
                        isFilteredViewActiveNext = true
                        activeFilterSpecNext = activeSpec
                        isFilteredViewExhaustedNext = false
                        newFilteredIndices = recomputedFiltered
                    } else {
                        val realAllCommitted = QueueFilteredViewPolicy.isFullQueueCompleted(
                            fullQueuePaths = currentState.allMediaItems.map { it.id },
                            committedPaths = realCommittedIds,
                            pendingCount = 0
                        )
                        if (realAllCommitted && newPendingChanges.isEmpty()) {
                            // Full task is genuinely finished: transition to completion state.
                            nextIndex = currentState.currentIndex
                            nextItem = null
                            isSortingComplete = true
                            isTaskCompleted = true
                            showSummarySheet = false
                            isFilteredViewActiveNext = false
                            activeFilterSpecNext = null
                            isFilteredViewExhaustedNext = false
                            newFilteredIndices = emptyList()
                        } else if (realAllCommitted) {
                            // Full queue has no untouched items left; only pending changes remain.
                            nextIndex = currentState.currentIndex
                            nextItem = null
                            isSortingComplete = true
                            isTaskCompleted = false
                            showSummarySheet = true
                            isFilteredViewActiveNext = false
                            activeFilterSpecNext = null
                            isFilteredViewExhaustedNext = false
                            newFilteredIndices = emptyList()
                        } else {
                            // Only the filtered subset is exhausted; real task is still ACTIVE.
                            nextIndex = currentState.currentIndex
                            nextItem = null
                            isSortingComplete = false
                            isTaskCompleted = false
                            showSummarySheet = false
                            isFilteredViewActiveNext = true
                            activeFilterSpecNext = activeSpec
                            isFilteredViewExhaustedNext = true
                            newFilteredIndices = recomputedFiltered
                        }
                    }
                } else {
                    val nextIndexInList = currentState.allMediaItems
                        .drop(currentState.currentIndex + 1)
                        .indexOfFirst { it.id !in realCommittedIds }

                    if (nextIndexInList != -1) {
                        val actualIndex = currentState.currentIndex + 1 + nextIndexInList
                        nextIndex = actualIndex
                        nextItem = currentState.allMediaItems.getOrNull(actualIndex)
                        isSortingComplete = nextItem == null
                    } else {
                        nextIndex = currentState.currentIndex // Keep index, but item becomes null
                        nextItem = null
                        isSortingComplete = true
                    }
                    isTaskCompleted = isSortingComplete && newPendingChanges.isEmpty()
                    showSummarySheet = isSortingComplete && newPendingChanges.isNotEmpty()
                    isFilteredViewActiveNext = false
                    activeFilterSpecNext = null
                    isFilteredViewExhaustedNext = false
                    newFilteredIndices = emptyList()
                }

                // Step 3: Recalculate summary lists
                val summary = processSummaryLists(newPendingChanges, currentState.folderIdToNameMap)

                // Step 4: Return the new, fully-formed state
                currentState.copy(
                    pendingChanges = newPendingChanges,
                    sessionSkippedMediaIds = newSkippedIds,
                    itemStatusByPath = newStatusByPath,
                    currentIndex = nextIndex,
                    currentItem = nextItem,
                    isSortingComplete = isSortingComplete,
                    showSummarySheet = showSummarySheet,
                    videoPlaybackPosition = 0L,
                    videoPlaybackSpeed = _defaultVideoSpeed,
                    isVideoMuted = true,
                    isTaskCompleted = isTaskCompleted,
                    isFilteredViewActive = isFilteredViewActiveNext,
                    activeFilterSpec = activeFilterSpecNext,
                    isFilteredViewExhausted = isFilteredViewExhaustedNext,
                    filteredIndices = newFilteredIndices,
                    toDelete = summary.toDelete,
                    toKeep = summary.toKeep,
                    toConvert = summary.toConvert,
                    groupedMoves = summary.groupedMoves
                ).withDerivedConversionFlag()
            }

            // ----- Phase 2: remember the decision and the resume anchor right away -----
            if (change != null) {
                // Plan A-1: a swipe only *queues* the operation. Nothing has touched the disk yet, so
                // the row has to say "pending" - writing DELETE / MOVE here is what made an
                // unapplied swipe look finished after a process kill.
                persistDecision(change, executed = false)
            } else if (skippedItem != null) {
                // A photo set aside for later review is remembered as SKIP, but never as done: it
                // shows up again through "review skipped items", also after the app was closed.
                persistSkip(skippedItem)
            }
            // Reaching the end of the queue means the task is done, even when the snapshot count is
            // larger than what is left to review (e.g. legacy "remember sorted media" filtering).
            // A non-empty pending list still has to be applied, so only then is it really finished.
            val state = _uiState.value
            persistTaskProgress(completed = state.isSortingComplete && state.pendingChanges.isEmpty())
            // The status pills follow the swipe that just happened (queued, skipped or decided).
            refreshQueueItemStatuses()
        }
    }

    /**
     * Writes the decision of one swiped item to the task.
     *
     * @param executed `false` for a swipe that only *queues* an operation (plan A-1), `true` once the
     *   batch was really applied. The distinction is the whole point of the fix: an unexecuted delete
     *   must be stored as [MediaDecision.PENDING_DELETE], never as [MediaDecision.DELETE], because
     *   the latter is indistinguishable from "the file is gone" when the task is reopened.
     */
    private fun persistDecision(change: PendingChange, executed: Boolean = true) {
        val taskId = currentTaskId
        if (taskId <= 0L) return
        val action = change.action
        val item = change.item
        // The mapping itself lives in [SwipePersistencePolicy] so every branch is unit tested; this
        // method only adds the target album and keeps the in-memory mirrors in step.
        val decision = SwipePersistencePolicy.decisionFor(
            action = when (action) {
                is SwiperAction.Keep -> SwipePersistencePolicy.Action.KEEP
                is SwiperAction.Delete -> SwipePersistencePolicy.Action.DELETE
                is SwiperAction.Move -> SwipePersistencePolicy.Action.MOVE
                is SwiperAction.Screenshot -> SwipePersistencePolicy.Action.SCREENSHOT
                is SwiperAction.ScreenshotAndDelete -> SwipePersistencePolicy.Action.SCREENSHOT_AND_DELETE
            },
            executed = executed
        )
        val target: String? = (action as? SwiperAction.Move)?.targetFolderPath

        viewModelScope.launch {
            withTaskStateLock {
                taskRepository.saveState(
                    taskId = taskId,
                    mediaPath = item.id,
                    mediaId = 0L,
                    decision = decision,
                    targetBucketPath = target
                )
            }
            // Keep the local mirror in step so the queue does not offer the same photo twice.
            if (MediaDecision.isFinal(decision)) {
                taskDecidedPaths = taskDecidedPaths + item.id
                taskDecisionByPath = taskDecisionByPath + (item.id to decision)
                if (target != null) {
                    taskMoveTargetByPath = taskMoveTargetByPath + (item.id to target)
                } else {
                    taskMoveTargetByPath = taskMoveTargetByPath - item.id
                }
            } else if (MediaDecision.isPendingExecution(decision)) {
                // Queued, not done: the jump sheet has to say "pending delete", and the photo must
                // stay out of `taskDecidedPaths` so the progress bar and the task status stay honest.
                taskDecisionByPath = taskDecisionByPath + (item.id to decision)
                if (target != null) {
                    taskMoveTargetByPath = taskMoveTargetByPath + (item.id to target)
                } else {
                    taskMoveTargetByPath = taskMoveTargetByPath - item.id
                }
            } else {
                taskDecisionByPath = taskDecisionByPath - item.id
                taskMoveTargetByPath = taskMoveTargetByPath - item.id
            }
            refreshQueueItemStatuses()
        }
    }

    /**
     * Remembers that [item] was set aside for later review.
     *
     * A skip is deliberately not a final decision: the photo stays in the queue's review bucket,
     * is not counted in the progress bar and comes back through "review skipped items" even after
     * the app was closed and the task reopened.
     */
    private fun persistSkip(item: MediaItem) {
        val taskId = currentTaskId
        if (taskId <= 0L) return
        viewModelScope.launch {
            withTaskStateLock {
                taskRepository.saveState(
                    taskId = taskId,
                    mediaPath = item.id,
                    mediaId = 0L,
                    decision = MediaDecision.SKIP,
                    targetBucketPath = null
                )
            }
        }
    }

    /**
     * Forgets task decisions for [mediaPaths] (undo, discard and reset paths).
     *
     * Decisions are written as soon as the user swipes, so every way of taking a swipe back has to
     * remove them again; otherwise the photo would stay hidden from the queue on the next visit even
     * though the user cancelled it.
     */
    private fun clearTaskDecisions(mediaPaths: Collection<String>) {
        val taskId = currentTaskId
        if (taskId <= 0L || mediaPaths.isEmpty()) return
        val paths = mediaPaths.toSet()
        taskDecidedPaths = taskDecidedPaths - paths
        taskDecisionByPath = taskDecisionByPath - paths
        taskMoveTargetByPath = taskMoveTargetByPath - paths
        viewModelScope.launch {
            // One statement instead of one round trip per photo: discarding a 3'000 photo batch used
            // to fire 3'000 deletes, and a kill in the middle left some rows behind.
            withTaskStateLock { taskRepository.clearStates(taskId, paths) }
            persistTaskProgress()
        }
        refreshQueueItemStatuses()
    }

    /**
     * Drops every unapplied swipe row of the task, in the database **and** in memory.
     *
     * This is what "discard" means (the summary sheet's cancel, the recovery banner's discard, the
     * exit dialog and the queue's reset): the user keeps whatever they already applied, but nothing
     * stays queued. The database half is unconditional - it deletes by *decision*, so a row the
     * in-memory batch had already forgotten can never come back on the next launch.
     *
     * Suspending so the caller can await the cleanup before it navigates away or writes the task
     * status; a fire-and-forget launch here would let the status be recomputed against rows that are
     * still in the table.
     *
     * @param requeuePhotos when true the queue is re-positioned on the first photo that has to be
     *   organized again.
     */
    private suspend fun discardAllPendingChanges(requeuePhotos: Boolean) {
        val taskId = currentTaskId
        val state = _uiState.value
        val inMemoryPaths = state.pendingChanges.map { it.itemPath }
        val inMemoryPathSet = inMemoryPaths.toSet()

        // Every photo of the batch goes back to "not decided": a discarded keep must return to the
        // queue just like a discarded delete, otherwise "discard all" would silently keep photos the
        // user just decided not to keep after all.
        taskDecidedPaths = taskDecidedPaths - inMemoryPathSet
        taskDecisionByPath = taskDecisionByPath
            .filterValues { !MediaDecision.isPendingExecution(it) } - inMemoryPathSet
        taskMoveTargetByPath = taskMoveTargetByPath - inMemoryPathSet

        _uiState.update { currentState ->
            val emptyChanges = emptyList<PendingChange>()
            val summary = processSummaryLists(emptyChanges, currentState.folderIdToNameMap)

            val nextState = currentState.copy(
                pendingChanges = emptyChanges,
                showSummarySheet = false,
                isCurrentItemPendingConversion = false,
                // Nothing is waiting any more, so the strip has nothing left to say.
                showRecoveryBanner = false,
                recoveredPendingCount = 0,
                recoveredDeleteCount = 0,
                recoveredMoveCount = 0,
                recoveredMissingMoveTargetCount = 0,
                error = null,
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves
            )
            if (!requeuePhotos) return@update nextState

            val refreshedStatuses = computeItemStatusByPath(
                pendingChanges = emptyChanges,
                skippedPaths = emptySet(),
                folderIdToNameMap = currentState.folderIdToNameMap
            )
            val spec = currentState.activeFilterSpec
            if (currentState.isFilteredViewActive && spec != null) {
                val newFiltered = QueueFilteredViewPolicy.matchingIndices(
                    queue = currentState.allMediaItems,
                    spec = spec,
                    statusByPath = refreshedStatuses,
                    newExternalPaths = currentState.newExternalPaths
                )
                val targetIndex = QueueFilteredViewPolicy.reconcileCurrentIndex(
                    queue = currentState.allMediaItems,
                    matchingIndices = newFiltered,
                    currentItemPath = currentState.currentItem?.id,
                    fallbackIndex = 0
                )
                nextState.copy(
                    sessionSkippedMediaIds = emptySet(),
                    itemStatusByPath = refreshedStatuses,
                    filteredIndices = newFiltered,
                    currentItem = if (targetIndex != -1) currentState.allMediaItems.getOrNull(targetIndex) else null,
                    currentIndex = if (targetIndex != -1) targetIndex else currentState.currentIndex,
                    isSortingComplete = false,
                    isTaskCompleted = false,
                    isFilteredViewExhausted = targetIndex == -1,
                    isReviewingCompleted = false,
                    videoPlaybackPosition = 0L,
                    videoPlaybackSpeed = _defaultVideoSpeed,
                    isVideoMuted = true
                )
            } else {
                // Only `sessionProcessedMediaIds` and the legacy set may keep a photo out of the queue
                // here: everything that was merely *queued* has to be offered again.
                val stillSettled = sessionProcessedMediaIds + legacyProcessedIds
                val firstUnprocessedIndex = currentState.allMediaItems
                    .indexOfFirst { it.id !in stillSettled && it.id !in taskDecidedPaths }

                if (firstUnprocessedIndex != -1) {
                    nextState.copy(
                        sessionSkippedMediaIds = emptySet(),
                        itemStatusByPath = refreshedStatuses,
                        currentItem = currentState.allMediaItems[firstUnprocessedIndex],
                        currentIndex = firstUnprocessedIndex,
                        isSortingComplete = false,
                        isReviewingCompleted = false,
                        videoPlaybackPosition = 0L,
                        videoPlaybackSpeed = _defaultVideoSpeed,
                        isVideoMuted = true
                    )
                } else {
                    nextState.copy(
                        sessionSkippedMediaIds = emptySet(),
                        itemStatusByPath = refreshedStatuses,
                        currentItem = null,
                        isSortingComplete = true
                    )
                }
            }
        }

        if (taskId > 0L) {
            withContext(NonCancellable) {
                withTaskStateLock {
                    // Defence in depth: by decision first, then whatever the batch still named, in
                    // case an older build left a row with a stale value.
                    taskRepository.clearStatesWithDecisions(taskId, MediaDecision.PENDING_EXECUTION_DECISIONS)
                    if (inMemoryPaths.isNotEmpty()) {
                        taskRepository.clearStates(taskId, inMemoryPaths)
                    }
                }
            }
        }
        refreshQueueItemStatuses()
        persistTaskProgress()
    }

    /**
     * Persists [anchorMediaPath], the processed counter and the task status.
     *
     * Called after every decision, so the to-do list always shows a truthful progress bar and the
     * swiper can resume exactly where the user stopped.
     */
    private fun persistTaskProgress(completed: Boolean = false) {
        val taskId = currentTaskId
        if (taskId <= 0L) return
        // Read-only review of a finished task must never rewrite counters or flip its status
        // back to ACTIVE because a jump cleared `isSortingComplete`.
        if (_uiState.value.isReviewingCompleted) return
        val state = _uiState.value
        val anchor = if (state.isFilteredViewActive) {
            restoredAnchorPath ?: state.allMediaItems.firstOrNull()?.id
        } else {
            state.currentItem?.id ?: state.allMediaItems.lastOrNull()?.id
        }
        val total = state.allMediaItems.size.takeIf { it > 0 } ?: state.totalCount
        val settled = taskDecidedPaths + legacyProcessedIds
        val processed = if (state.allMediaItems.isNotEmpty()) {
            state.allMediaItems.count { it.id in settled }
        } else {
            settled.size
        }.coerceIn(0, maxOf(total, 0))
        val pendingInMemory = state.pendingChanges.size
        val pendingMirrored = taskDecisionByPath.values.count { MediaDecision.isPendingExecution(it) }

        viewModelScope.launch {
            progressPersistMutex.withLock {
                if (_uiState.value.isReviewingCompleted) return@withLock
                val latestState = _uiState.value
                val pendingInRoom = try {
                    taskRepository.countStatesWithDecisions(taskId, MediaDecision.PENDING_EXECUTION_DECISIONS)
                } catch (e: Exception) {
                    Log.w(logTag, "Could not count the unapplied rows of task $taskId.", e)
                    pendingMirrored
                }
                val latestSettled = taskDecidedPaths + legacyProcessedIds
                val latestProcessed = if (latestState.allMediaItems.isNotEmpty()) {
                    latestState.allMediaItems.count { it.id in latestSettled }
                } else {
                    latestSettled.size
                }.coerceIn(0, maxOf(total, 0))
                val resolvedStatus = TaskCompletionPolicy.resolveStatus(
                    isQueueExhausted = latestState.isSortingComplete,
                    pendingChangeCount = maxOf(pendingInMemory, latestState.pendingChanges.size),
                    storedPendingCount = maxOf(pendingInRoom, pendingMirrored),
                    processed = latestProcessed,
                    total = total,
                    forceCompleted = completed && latestState.pendingChanges.isEmpty()
                )
                val status = if (currentTaskStoredStatus == TaskStatus.ARCHIVED) {
                    TaskStatus.ARCHIVED
                } else {
                    resolvedStatus
                }
                val reportedProcessed = TaskCompletionPolicy.reportedProcessed(latestProcessed, total, status)

                withContext(NonCancellable) {
                    taskRepository.updateProgress(
                        taskId = taskId,
                        anchorMediaPath = anchor,
                        processedCount = reportedProcessed,
                        totalCount = total,
                        status = status
                    )
                }
                if (!_uiState.value.isReviewingCompleted) {
                    _uiState.update {
                        it.copy(
                            processedCount = reportedProcessed,
                            totalCount = total,
                            isTaskCompleted = status == TaskStatus.COMPLETED
                        )
                    }
                }
            }
        }
    }

    /** Opens or closes the sort-order menu in the swiper top bar. */
    fun toggleSortOrderMenu() {
        _uiState.update { it.copy(showSortOrderMenu = !it.showSortOrderMenu) }
    }

    fun dismissSortOrderMenu() {
        _uiState.update { it.copy(showSortOrderMenu = false) }
    }

    /**
     * Re-orders the queue with [order], keeps the item being viewed in front of the user and
     * stores the choice on the task so a relaunch uses the same order.
     */
    fun changeSortOrder(order: MediaSortOrder) {
        val state = _uiState.value
        if (state.sortOrder == order) {
            dismissSortOrderMenu()
            return
        }
        val currentId = state.currentItem?.id
        val reordered = state.allMediaItems.sortedByMediaOrder(order)
        val newIndex = if (currentId == null) {
            state.currentIndex.coerceIn(0, maxOf(0, reordered.lastIndex))
        } else {
            reordered.indexOfFirst { it.id == currentId }.takeIf { it != -1 }
                ?: state.currentIndex.coerceIn(0, maxOf(0, reordered.lastIndex))
        }

        _uiState.update { state ->
            val spec = state.activeFilterSpec
            if (state.isFilteredViewActive && spec != null) {
                val newFiltered = QueueFilteredViewPolicy.matchingIndices(
                    queue = reordered,
                    spec = spec,
                    statusByPath = state.itemStatusByPath,
                    newExternalPaths = state.newExternalPaths
                )
                val reconciled = QueueFilteredViewPolicy.reconcileCurrentIndex(
                    queue = reordered,
                    matchingIndices = newFiltered,
                    currentItemPath = currentId,
                    fallbackIndex = newIndex
                )
                state.copy(
                    sortOrder = order,
                    allMediaItems = reordered,
                    filteredIndices = newFiltered,
                    currentIndex = if (reconciled != -1) reconciled else newIndex,
                    currentItem = if (reconciled != -1) reordered.getOrNull(reconciled) else null,
                    isFilteredViewExhausted = reconciled == -1,
                    showSortOrderMenu = false
                )
            } else {
                state.copy(
                    sortOrder = order,
                    allMediaItems = reordered,
                    currentIndex = newIndex,
                    currentItem = reordered.getOrNull(newIndex),
                    showSortOrderMenu = false
                )
            }
        }
        prewarmNextImages()

        val taskId = currentTaskId
        if (taskId > 0L) {
            viewModelScope.launch { taskRepository.changeSortOrder(taskId, order) }
        }
    }

    /**
     * Moves the swiper straight to [targetIndex] without touching anything else.
     *
     * Used by the phase 4 jump sheet: the user searches the queue or drags the progress slider and
     * lands on a photo that may be far behind or ahead. Only the pointer moves - the pending batch,
     * the skip basket and the processed counters are left exactly as they were, so a jump can never
     * cost the user a decision. The new position is written to the task right away, which is what
     * makes "close the app, open the task again" land on the jumped-to photo.
     */
    fun jumpToIndex(targetIndex: Int) {
        val state = _uiState.value
        val queue = state.allMediaItems
        if (queue.isEmpty()) return
        val bounded = targetIndex.coerceIn(0, queue.lastIndex)
        val target = queue[bounded]
        if (state.currentItem?.id == target.id && !state.isSortingComplete) return

        _uiState.update {
            val stayInFiltered = it.isFilteredViewActive && bounded in it.filteredIndices
            it.copy(
                currentIndex = bounded,
                currentItem = target,
                isSortingComplete = false,
                isFilteredViewExhausted = if (stayInFiltered) false else it.isFilteredViewExhausted,
                error = null,
                videoPlaybackPosition = 0L,
                videoPlaybackSpeed = _defaultVideoSpeed,
                isVideoMuted = true,
                isCurrentItemPendingConversion = false
            ).withDerivedConversionFlag()
        }
        // The card is about to show a photo far from the pre-warmed window, so pull both
        // neighbours in before the composable asks for them.
        prewarmNextImages()
        preloadJumpTarget(target)

        val taskId = currentTaskId
        if (taskId > 0L && !state.isReviewingCompleted) {
            restoredAnchorPath = target.id
            viewModelScope.launch { taskRepository.updateAnchor(taskId, target.id) }
        }
    }

    /** Jumps to the photo stored at [mediaPath]; unknown paths are ignored. */
    fun jumpToMediaPath(mediaPath: String) {
        val index = QueueSearchHelper.indexOfPath(_uiState.value.allMediaItems, mediaPath)
        if (index != -1) jumpToIndex(index)
    }

    /** Jumps to the first photo of [dateLabel] (`yyyy-MM-dd`), if that day is still in the queue. */
    fun jumpToDate(dateLabel: String) {
        val bucket = QueueSearchHelper.extractDateBuckets(_uiState.value.allMediaItems)
            .firstOrNull { it.dateLabel == dateLabel }
        if (bucket != null) jumpToIndex(bucket.firstIndex)
    }

    /** Pulls the photo the user is about to land on into Coil so the card does not flash. */
    private fun preloadJumpTarget(item: MediaItem) {
        if (item.isVideo) return
        viewModelScope.launch {
            imageLoader.enqueue(ImageRequest.Builder(context).data(item.uri).build())
        }
    }

    /** Opens the phase 4 jump/search sheet, pre-filled with the active filter if filtering. */
    fun showQueueJump() {
        _uiState.update { state ->
            val spec = state.activeFilterSpec
            if (state.isFilteredViewActive && spec != null) {
                state.copy(
                    showQueueJumpSheet = true,
                    queueJumpQuery = spec.query,
                    queueJumpDateRange = spec.dateRange,
                    queueJumpSelectedDate = spec.dateRange?.takeIf { it.isSingleDay }?.startDate,
                    queueJumpStatusFilters = spec.statusFilters,
                    queueJumpOnlyExternalNew = spec.onlyExternalNew
                )
            } else {
                state.copy(showQueueJumpSheet = true)
            }
        }
    }

    /** Closes the jump/search sheet; keeps [activeFilterSpec] untouched if filtered view is on. */
    fun dismissQueueJump() {
        val state = _uiState.value
        val reviewing = state.isReviewingCompleted
        val activeSpec = state.activeFilterSpec
        _uiState.update {
            if (it.isFilteredViewActive && activeSpec != null) {
                it.copy(
                    showQueueJumpSheet = false,
                    queueJumpQuery = activeSpec.query,
                    queueJumpDateRange = activeSpec.dateRange,
                    queueJumpSelectedDate = activeSpec.dateRange?.takeIf { range -> range.isSingleDay }?.startDate,
                    queueJumpStatusFilters = activeSpec.statusFilters,
                    queueJumpOnlyExternalNew = activeSpec.onlyExternalNew
                )
            } else {
                it.copy(
                    showQueueJumpSheet = false,
                    queueJumpQuery = "",
                    queueJumpSelectedDate = null,
                    queueJumpDateRange = null,
                    // While browsing a completed task the chosen slice (kept / processed / all) is
                    // the review mode itself; keep it so reopening the sheet shows the same slice.
                    queueJumpStatusFilters = if (reviewing) it.queueJumpStatusFilters else emptySet(),
                    queueJumpOnlyExternalNew = false
                )
            }
        }
    }

    /**
     * Enters (or updates) "view only filtered results" mode using the current jump-sheet filters.
     *
     * Closes the sheet and positions the main view on the matching subset without altering the
     * task's full queue, processed counter, or completion status.
     */
    fun enterFilteredView() {
        val state = _uiState.value
        val spec = QueueFilteredViewPolicy.specFromFilters(
            query = state.queueJumpQuery,
            selectedDate = state.queueJumpSelectedDate,
            dateRange = state.queueJumpDateRange,
            statusFilters = state.queueJumpStatusFilters,
            onlyExternalNew = state.queueJumpOnlyExternalNew
        )
        if (spec == null) {
            exitFilteredView()
            _uiState.update { it.copy(showQueueJumpSheet = false) }
            return
        }
        val statuses = computeItemStatusByPath(
            pendingChanges = state.pendingChanges,
            skippedPaths = state.sessionSkippedMediaIds,
            folderIdToNameMap = state.folderIdToNameMap
        )
        val matching = QueueFilteredViewPolicy.matchingIndices(
            queue = state.allMediaItems,
            spec = spec,
            statusByPath = statuses,
            newExternalPaths = state.newExternalPaths
        )
        val targetIndex = QueueFilteredViewPolicy.entryIndex(matching, state.currentIndex)
        _uiState.update { current ->
            current.copy(
                showQueueJumpSheet = false,
                isFilteredViewActive = true,
                activeFilterSpec = spec,
                filteredIndices = matching,
                itemStatusByPath = statuses,
                isFilteredViewExhausted = targetIndex == -1,
                currentIndex = if (targetIndex != -1) targetIndex else current.currentIndex,
                currentItem = if (targetIndex != -1) current.allMediaItems.getOrNull(targetIndex) else null,
                isSortingComplete = false,
                showSummarySheet = false,
                error = null,
                videoPlaybackPosition = 0L,
                videoPlaybackSpeed = _defaultVideoSpeed,
                isVideoMuted = true,
                queueJumpQuery = spec.query,
                queueJumpDateRange = spec.dateRange,
                queueJumpSelectedDate = spec.dateRange?.takeIf { it.isSingleDay }?.startDate,
                queueJumpStatusFilters = spec.statusFilters,
                queueJumpOnlyExternalNew = spec.onlyExternalNew,
                toastMessage = if (matching.isNotEmpty()) {
                    context.getString(R.string.queue_filter_view_only_entered_toast, matching.size)
                } else {
                    null
                }
            ).withDerivedConversionFlag()
        }
        prewarmNextImages()
    }

    /** Exits filtered view and restores navigation over the full queue without losing progress. */
    fun exitFilteredView() {
        _uiState.update { current ->
            if (!current.isFilteredViewActive) return@update current
            val cleared = current.copy(
                isFilteredViewActive = false,
                activeFilterSpec = null,
                isFilteredViewExhausted = false,
                filteredIndices = emptyList(),
                showQueueJumpSheet = false,
                queueJumpQuery = "",
                queueJumpSelectedDate = null,
                queueJumpDateRange = null,
                queueJumpStatusFilters = if (current.isReviewingCompleted) {
                    current.queueJumpStatusFilters
                } else {
                    emptySet()
                },
                queueJumpOnlyExternalNew = false
            )
            if (current.isReviewingCompleted) {
                val keepItem = current.currentItem
                if (keepItem != null && current.currentIndex in current.allMediaItems.indices) {
                    return@update cleared.copy(isSortingComplete = false)
                }
                val filters = current.queueJumpStatusFilters
                val fallback = current.allMediaItems.indexOfFirst { item ->
                    val status = current.itemStatusByPath[item.id]
                    filters.isEmpty() || filters.any { it.matches(status) }
                }.takeIf { it >= 0 } ?: 0
                return@update cleared.copy(
                    currentIndex = fallback,
                    currentItem = current.allMediaItems.getOrNull(fallback),
                    isSortingComplete = false
                ).withDerivedConversionFlag()
            }

            // Active organizing: keep the visible photo if there is one; otherwise jump to the
            // first unprocessed photo in the full queue.
            if (current.currentItem != null && current.currentIndex in current.allMediaItems.indices) {
                return@update cleared.copy(isSortingComplete = false).withDerivedConversionFlag()
            }
            val firstUnprocessed = ProgressSourcePolicy.firstUnprocessedIndex(
                mediaIds = current.allMediaItems.map { it.id },
                taskDecidedPaths = taskDecidedPaths,
                sessionProcessedPaths = sessionProcessedMediaIds,
                pendingPaths = current.pendingChanges.map { it.item.id }.toSet(),
                sessionSkippedPaths = current.sessionSkippedMediaIds,
                legacyProcessedPaths = legacyProcessedIds
            )
            if (firstUnprocessed != -1) {
                cleared.copy(
                    currentIndex = firstUnprocessed,
                    currentItem = current.allMediaItems.getOrNull(firstUnprocessed),
                    isSortingComplete = false,
                    videoPlaybackPosition = 0L,
                    videoPlaybackSpeed = _defaultVideoSpeed,
                    isVideoMuted = true
                ).withDerivedConversionFlag()
            } else {
                val hasPending = current.pendingChanges.isNotEmpty()
                cleared.copy(
                    currentItem = null,
                    isSortingComplete = current.allMediaItems.isNotEmpty(),
                    isTaskCompleted = current.allMediaItems.isNotEmpty() && !hasPending,
                    showSummarySheet = false
                )
            }
        }
        prewarmNextImages()
    }

    fun updateQueueJumpQuery(query: String) {
        _uiState.update { it.copy(queueJumpQuery = query) }
    }

    /**
     * Applies a date chip: the result list narrows to that day *and* the card moves to the first
     * photo of that day, so one tap is both a filter and a jump. Tapping the active day clears the
     * filter again.
     */
    fun toggleQueueJumpDate(dateLabel: String?) {
        val state = _uiState.value
        val isActive = state.queueJumpSelectedDate == dateLabel
        val nextDate = if (isActive) null else dateLabel
        val nextRange = nextDate?.let { QueueDateRange.singleDay(it) }
        _uiState.update {
            it.copy(
                queueJumpSelectedDate = nextDate,
                queueJumpDateRange = nextRange
            )
        }
        if (!isActive && dateLabel != null) jumpToDate(dateLabel)
    }

    /**
     * Applies (or clears, with `null`) a full date range from the range picker.
     *
     * Unlike [toggleQueueJumpDate] this never moves the card and never closes the sheet: the user
     * is still browsing inside the picker-driven sheet and should see the narrowed result list
     * first, then decide which row to jump to. The legacy [SwiperUiState.queueJumpSelectedDate]
     * mirrors the range only when it collapses to a single day, and is cleared otherwise, so the
     * two fields can never disagree about what the date filter is.
     */
    fun setQueueJumpDateRange(dateRange: QueueDateRange?) {
        _uiState.update {
            it.copy(
                queueJumpDateRange = dateRange,
                queueJumpSelectedDate = dateRange?.takeIf { range -> range.isSingleDay }?.startDate
            )
        }
    }

    /** Adds or removes one status bucket from the sheet's multi-select status filter. */
    fun toggleQueueJumpStatusFilter(filter: QueueStatusFilter) {
        _uiState.update { state ->
            val next = if (filter in state.queueJumpStatusFilters) {
                state.queueJumpStatusFilters - filter
            } else {
                state.queueJumpStatusFilters + filter
            }
            state.copy(queueJumpStatusFilters = next)
        }
    }

    /** Clears the status filter so every status bucket is listed again. */
    fun clearQueueJumpStatusFilters() {
        _uiState.update { it.copy(queueJumpStatusFilters = emptySet()) }
    }

    /** Resets every transient filter of the sheet (query, date, status, only-new) in one tap. */
    fun clearAllQueueJumpFilters() {
        _uiState.update {
            it.copy(
                queueJumpQuery = "",
                queueJumpSelectedDate = null,
                queueJumpDateRange = null,
                queueJumpStatusFilters = emptySet(),
                queueJumpOnlyExternalNew = false
            )
        }
    }

    /** Turns the "only externally added photos" chip on or off. */
    fun toggleQueueJumpOnlyExternalNew() {
        _uiState.update { it.copy(queueJumpOnlyExternalNew = !it.queueJumpOnlyExternalNew) }
    }

    /** Jumps by the 1-based number typed into the sheet and closes it. */
    fun jumpToPositionOneBased(positionOneBased: Int) {
        val total = _uiState.value.allMediaItems.size
        jumpToIndex(QueueSearchHelper.clampTargetIndex(positionOneBased, total))
        dismissQueueJump()
    }

    /** Jumps to a search/history result row and closes the sheet in one gesture. */
    fun jumpToIndexAndDismiss(targetIndex: Int) {
        val state = _uiState.value
        val activeSpec = state.activeFilterSpec
        if (state.isFilteredViewActive && activeSpec != null && targetIndex !in state.filteredIndices) {
            // The user explicitly tapped a photo outside the active filtered view: leave filtered
            // view so the tapped photo actually opens instead of being trapped outside the filter.
            _uiState.update {
                it.copy(
                    isFilteredViewActive = false,
                    activeFilterSpec = null,
                    isFilteredViewExhausted = false,
                    filteredIndices = emptyList(),
                    showQueueJumpSheet = false,
                    queueJumpQuery = "",
                    queueJumpSelectedDate = null,
                    queueJumpDateRange = null,
                    queueJumpStatusFilters = if (it.isReviewingCompleted) it.queueJumpStatusFilters else emptySet(),
                    queueJumpOnlyExternalNew = false
                )
            }
            jumpToIndex(targetIndex)
            return
        }
        jumpToIndex(targetIndex)
        dismissQueueJump()
    }

    fun handleSwipeLeft() {
        if (_uiState.value.isReviewingCompleted) return
        val currentItem = _uiState.value.currentItem ?: return
        val change = PendingChange(currentItem, if (_invertSwipe) SwiperAction.Keep(currentItem) else SwiperAction.Delete(currentItem))
        processAndAdvance(change)
    }

    fun handleSwipeRight() {
        if (_uiState.value.isReviewingCompleted) return
        val currentItem = _uiState.value.currentItem ?: return
        val change = PendingChange(currentItem, if (_invertSwipe) SwiperAction.Delete(currentItem) else SwiperAction.Keep(currentItem))
        processAndAdvance(change)
    }

    fun handleSwipeDown() {
        val currentItem = _uiState.value.currentItem ?: return
        viewModelScope.launch {
            when(swipeDownAction.first()) {
                SwipeDownAction.NONE -> { /* Do nothing */ }
                SwipeDownAction.MOVE_TO_EDIT -> moveToEditFolder()
                SwipeDownAction.SKIP_ITEM -> handleSkip()
                SwipeDownAction.ADD_TARGET_FOLDER -> showAddTargetFolderDialog()
                SwipeDownAction.SHARE -> shareCurrentItem()
                SwipeDownAction.OPEN_WITH -> openCurrentItem()
                SwipeDownAction.TRACE_SOURCE -> traceCurrentItem()
            }
        }
    }

    /**
     * Fix 5: the explicit "keep" button.
     *
     * Swiping used to be the only way to decide a photo; the persistent bar now offers the same two
     * outcomes as buttons, so the decision is queued exactly like the gesture would queue it.
     */
    fun keepCurrentItem() {
        if (_uiState.value.isReviewingCompleted) return
        val currentItem = _uiState.value.currentItem ?: return
        processAndAdvance(PendingChange(currentItem, SwiperAction.Keep(currentItem)))
    }

    /** Fix 5: the explicit "delete" button, mirroring the left-swipe. */
    fun deleteCurrentItem() {
        if (_uiState.value.isReviewingCompleted) return
        val currentItem = _uiState.value.currentItem ?: return
        processAndAdvance(PendingChange(currentItem, SwiperAction.Delete(currentItem)))
    }

    /**
     * Fix 5: frame grab straight from the quick tool row.
     *
     * The player position is mirrored into the UI state while a video plays, so this uses the same
     * timestamp the long-press menu would pass, including when the video is paused.
     */
    fun captureCurrentVideoFrame() {
        val currentItem = _uiState.value.currentItem ?: return
        if (!currentItem.isVideo) return
        addScreenshotChange(_uiState.value.videoPlaybackPosition * 1000)
    }

    fun handleSkip() {
        if (_uiState.value.isReviewingCompleted) return
        val currentItem = _uiState.value.currentItem ?: return
        // Fix 9: with keep and skip merged there is no "later" bucket left, so a skip has to end
        // up as a real keep - appended to the changes and counted toward the task progress.
        if (SkipMergePolicy.skipActsAsKeep(_uiState.value.mergeKeepAndSkip)) {
            processAndAdvance(PendingChange(currentItem, SwiperAction.Keep(currentItem)))
            return
        }
        processAndAdvance(skipCurrent = true)
    }

    fun moveToFolder(folderPath: String) {
        if (_uiState.value.isReviewingCompleted) return
        val currentItem = _uiState.value.currentItem ?: return
        val change = PendingChange(currentItem, SwiperAction.Move(currentItem, folderPath))
        processAndAdvance(change)
    }

    fun addScreenshotChange(timestampMicros: Long) {
        if (_uiState.value.isReviewingCompleted) return
        viewModelScope.launch {
            val currentItem = _uiState.value.currentItem ?: return@launch
            if (!currentItem.isVideo || _uiState.value.isCurrentItemPendingConversion) return@launch

            val deleteAfter = screenshotDeletesVideo.first()
            val change = if (deleteAfter) {
                PendingChange(currentItem, SwiperAction.ScreenshotAndDelete(currentItem, timestampMicros))
            } else {
                PendingChange(currentItem, SwiperAction.Screenshot(currentItem, timestampMicros))
            }

            if (deleteAfter) {
                processAndAdvance(change)
            } else {
                // Just add the change without advancing
                _uiState.update { currentState ->
                    val newChanges = PendingChangePolicy.upsert(
                        currentState.pendingChanges,
                        change,
                        PendingChange::itemPath
                    )
                    currentState.withPendingChanges(newChanges).copy(
                        isCurrentItemPendingConversion = true,
                        toastMessage = context.getString(R.string.added_screenshot_toast)
                    ).also {
                        coilPreloader.preload(listOf(change.item))
                    }
                }
                refreshQueueItemStatuses()
            }
            dismissMediaItemMenu()
        }
    }

    fun moveToEditFolder() {
        val currentItem = _uiState.value.currentItem ?: return
        viewModelScope.launch {
            val parentPath = withContext(Dispatchers.IO) {
                try {
                    File(currentItem.id).parent
                } catch (e: Exception) {
                    Log.e(logTag, "Could not determine parent path for ${currentItem.id}", e)
                    null
                }
            }

            if (parentPath != null) {
                val localizedFolderName = context.getString(R.string.folder_name_to_edit)
                val toEditPath = File(parentPath, localizedFolderName).absolutePath
                val toEditName = localizedFolderName

                // Ensure the folder is known to the UI, even if it doesn't exist yet.
                // This prevents a flicker or missing folder name in the summary sheet.
                if (!_uiState.value.folderIdToNameMap.containsKey(toEditPath)) {
                    _uiState.update {
                        it.copy(folderIdToNameMap = it.folderIdToNameMap + (toEditPath to toEditName))
                    }
                }

                moveToFolder(toEditPath)
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.could_not_find_parent)) }
            }
            dismissMediaItemMenu()
        }
    }

    /**
     * Applies the whole pending batch and closes the summary sheet when it is done.
     *
     * Thin wrapper: the real work lives in [runApplyPipeline], which is shared with
     * [applySinglePendingChange] so a single-row apply cannot drift away from the batch rules
     * (missing-file handling, unindexed MediaStore sync, delete mode and system bin hand-off).
     */
    fun applyChanges() {
        if (_uiState.value.isApplyingChanges) return
        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingChanges = true) }

            val initialChanges = _uiState.value.pendingChanges
            if (initialChanges.isEmpty()) {
                Log.d(logTag, "applyChanges: No pending changes. Completing.")
                _uiState.update { it.copy(isApplyingChanges = false) }
                return@launch
            }
            Log.d(logTag, "applyChanges: Found ${initialChanges.size} initial pending changes.")
            runApplyPass {
                runApplyPipeline(initialChanges, isSingle = false)
            }
        }
    }

    /**
     * Applies exactly one row of the summary sheet and leaves every other pending change alone.
     *
     * Used by the per-item "apply now" action: the user reviews thirty queued changes, changes
     * their mind about one of them and wants that single photo dealt with immediately. The record
     * of the applied item is dropped from the queue, the progress counter is refreshed and the
     * sheet stays open as long as something is still pending; with an empty queue the jump sheet /
     * summary closes exactly like a batch apply would.
     */
    fun applySinglePendingChange(change: PendingChange) {
        if (_uiState.value.isApplyingChanges) return
        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingChanges = true) }
            Log.d(logTag, "applySinglePendingChange: applying ${change.item.displayName} alone.")
            runApplyPass {
                runApplyPipeline(listOf(change), isSingle = true)
            }
        }
    }

    /**
     * Runs one apply pass under [ApplyRunPolicy]'s guarantees.
     *
     * Whatever happens inside [pipeline] - a returned early, a throw, a cancellation - the pass
     * either hands the batch to a platform dialog (and stays "in flight" while that dialog is on
     * screen) or leaves `isApplyingChanges` cleared and the dangling dialog contexts dropped. The
     * old code only reset the flag on the happy paths, so one exception left the summary sheet's
     * apply button spinning forever and every revert refused.
     */
    private suspend fun runApplyPass(pipeline: suspend () -> Unit) {
        try {
            ApplyRunPolicy.run(
                isAwaitingPlatformDialog = { pendingMoveWriteBatch != null || pendingDeleteBatch != null },
                onFailure = { t ->
                    Log.e(logTag, "Apply pipeline failed; clearing the in-flight state.", t)
                    pendingMoveWriteBatch = null
                    pendingDeleteBatch = null
                    _uiState.update {
                        it.copy(
                            isApplyingChanges = false,
                            showSummarySheet = it.pendingChanges.isNotEmpty(),
                            error = context.getString(R.string.failed_apply_changes),
                            toastMessage = context.getString(R.string.failed_apply_changes)
                        )
                    }
                },
                onExit = {
                    _uiState.update { it.copy(isApplyingChanges = false) }
                },
                pipeline = pipeline
            )
        } catch (e: CancellationException) {
            // A cancelled pass is not waiting for a dialog any more (e.g. the screen left
            // composition while the request was being emitted). Drop the hand-off context so the
            // apply button can never stay locked, then keep the cancellation contract intact.
            pendingMoveWriteBatch = null
            pendingDeleteBatch = null
            _uiState.update { it.copy(isApplyingChanges = false) }
            throw e
        }
    }

    /**
     * Swaps the queued decision of [change] for [newAction], or removes the queued change entirely
     * when [newAction] is null.
     *
     * The upside of a queue that holds at most one change per photo (see [PendingChangePolicy]) is
     * that this is a straight replace: the old action is dropped, the new one takes its place and
     * the persisted task decision follows, so the summary sheet, the status pills in the jump sheet
     * and the task's own progress always agree.
     */
    fun updatePendingChangeAction(change: PendingChange, newAction: SwiperAction?) {
        val state = _uiState.value
        if (state.isApplyingChanges) return

        if (newAction == null) {
            removePendingChange(change, showToastFor = R.string.summary_change_removed_toast)
            return
        }
        if (change.action == newAction) return

        val updated = PendingChange(change.item, newAction, change.timestamp)
        _uiState.update { currentState ->
            val changes = PendingChangePolicy.upsert(
                currentState.pendingChanges,
                updated,
                PendingChange::itemPath
            )
            val withSummary = currentState.withPendingChanges(changes)
            withSummary.copy(
                toastMessage = context.getString(
                    when (newAction) {
                        is SwiperAction.Keep -> R.string.summary_change_now_keep_toast
                        is SwiperAction.Delete -> R.string.summary_change_now_delete_toast
                        is SwiperAction.Move -> R.string.summary_change_now_move_toast
                        is SwiperAction.Screenshot, is SwiperAction.ScreenshotAndDelete ->
                            R.string.summary_change_now_convert_toast
                    },
                    change.item.displayName
                )
            )
        }
        if (currentTaskId > 0L) {
            // Still a queued change, never a final decision: changing "delete" to "move" in the
            // summary sheet must not write "the photo is gone" into the task.
            persistDecision(updated, executed = false)
        }
        refreshQueueItemStatuses()
    }

    /** Drops one queued change so the photo becomes "unprocessed" again (no file is touched). */
    fun removePendingChange(change: PendingChange, @StringRes showToastFor: Int? = null) {
        if (_uiState.value.isApplyingChanges) return
        _uiState.update { currentState ->
            val changes = PendingChangePolicy.removeByPath(currentState.pendingChanges, change.item.id, PendingChange::itemPath)
            val withSummary = currentState.withPendingChanges(changes)
            showToastFor?.let { withSummary.copy(toastMessage = context.getString(it)) } ?: withSummary
        }
        clearTaskDecisions(listOf(change.item.id))
        refreshQueueItemStatuses()
    }

    /** Closes the summary sheet and brings the queued photo in front of the user. */
    fun jumpToPendingChange(change: PendingChange) {
        val index = QueueSearchHelper.indexOfPath(_uiState.value.allMediaItems, change.item.id)
        if (index == -1) {
            _uiState.update {
                it.copy(
                    showSummarySheet = false,
                    toastMessage = context.getString(R.string.summary_jump_missing_toast, change.item.displayName)
                )
            }
            return
        }
        _uiState.update { it.copy(showSummarySheet = false, summaryActionMenuPath = null) }
        jumpToIndex(index)
    }

    /** Opens the per-item action menu of a summary row (only needed by the grid/compact layouts). */
    fun showSummaryActionMenu(path: String) {
        _uiState.update { it.copy(summaryActionMenuPath = path) }
    }

    fun dismissSummaryActionMenu() {
        _uiState.update { it.copy(summaryActionMenuPath = null) }
    }

    /**
     * Shared apply pipeline for a batch of pending changes.
     *
     * [changes] are the changes to apply; anything else in the queue is left untouched, which is
     * what makes a single-row apply possible without a second code path. [isSingle] only changes
     * the wording of the toast and whether a failed validation of the applied set leaves the rest
     * of the queue in place (it always does - single applies never lose other rows).
     */
    private suspend fun CoroutineScope.runApplyPipeline(changes: List<PendingChange>, isSingle: Boolean) {
        val validatedChanges = fileOperationsHelper.filterExistingFiles(changes)
        val missingCount = changes.size - validatedChanges.size

        if (missingCount > 0) {
            showToast(context.resources.getQuantityString(R.plurals.files_skipped_missing_toast, missingCount, missingCount))
            // The files that vanished are no longer applicable: drop them from the queue instead of
            // leaving rows behind that can never be applied.
            val missingPaths = changes.map { it.item.id }.toSet() - validatedChanges.map { it.item.id }.toSet()
            _uiState.update { currentState ->
                currentState.withPendingChanges(
                    PendingChangePolicy.removeByPaths(currentState.pendingChanges, missingPaths, PendingChange::itemPath)
                )
            }
            clearTaskDecisions(missingPaths)
            refreshQueueItemStatuses()
        }

        if (validatedChanges.isEmpty()) {
            Log.d(logTag, "runApplyPipeline: all changes were for non-existent files. Aborting.")
            _uiState.update { it.copy(isApplyingChanges = false, showSummarySheet = _uiState.value.pendingChanges.isNotEmpty()) }
            return
        }

        val finalChanges = synchronizeUnindexedChanges(validatedChanges)
        if (finalChanges == null) {
            _uiState.update { it.copy(isApplyingChanges = false, error = context.getString(R.string.failed_sync_media_store)) }
            return
        }

        val conversionActions = finalChanges.filter {
            it.action is SwiperAction.Screenshot || it.action is SwiperAction.ScreenshotAndDelete
        }
        // The exact set of paths that were asked to convert. `failedConversionPaths` is derived
        // from it by subtraction below - never guessed from the move outcomes, which is what used
        // to delete a video whose frame extraction had failed.
        val conversionActionPaths = conversionActions.map { it.item.id }.toSet()
        val conversionResults = mutableMapOf<String, MediaItem>()
        if (conversionActions.isNotEmpty()) {
            val quality = screenshotJpegQuality.first().toIntOrNull() ?: 90
            val conversionJobs = conversionActions.map { change ->
                async {
                    // Reuse an already-generated frame when retrying after a cancelled delete dialog
                    // so we never create duplicate JPEG copies of the same video.
                    val cached = sessionConvertedImages[change.item.id]
                    if (cached != null && withContext(Dispatchers.IO) { File(cached.id).exists() }) {
                        return@async change.item.id to cached
                    }
                    val timestamp = when (val action = change.action) {
                        is SwiperAction.Screenshot -> action.timestampMicros
                        is SwiperAction.ScreenshotAndDelete -> action.timestampMicros
                        else -> -1L
                    }
                    fileOperationsHelper.convertVideoToImage(change.item, timestamp, quality).getOrNull()?.let { newItem ->
                        sessionConvertedImages[change.item.id] = newItem
                        change.item.id to newItem
                    }
                }
            }
            conversionResults.putAll(conversionJobs.awaitAll().filterNotNull().toMap())
        }

        val succeededConversionPaths = conversionResults.keys.toSet()
        val failedConversionPaths = conversionActionPaths - succeededConversionPaths

        // The move / delete halves are computed by the tested [ApplyBatchPlanner]: a
        // `ScreenshotAndDelete` whose conversion failed is kept in `failedConversionPaths` and
        // never enters the delete half, so the original video is safe.
        val batchPlan = ApplyBatchPlanner.plan(
            finalChanges.groupBy { it.item.id }.map { (itemId, group) ->
                val moveAction = group.firstOrNull { it.action is SwiperAction.Move }?.action
                    as? SwiperAction.Move
                val kind = when {
                    group.any { it.action is SwiperAction.ScreenshotAndDelete } ->
                        ApplyBatchPlanner.Kind.SCREENSHOT_AND_DELETE
                    group.any { it.action is SwiperAction.Screenshot } ->
                        ApplyBatchPlanner.Kind.SCREENSHOT
                    group.any { it.action is SwiperAction.Delete } ->
                        ApplyBatchPlanner.Kind.DELETE
                    moveAction != null -> ApplyBatchPlanner.Kind.MOVE
                    else -> ApplyBatchPlanner.Kind.KEEP
                }
                ApplyBatchPlanner.RequestedChange(
                    itemPath = itemId,
                    kind = kind,
                    targetFolderPath = moveAction?.targetFolderPath,
                    convertedImagePath = conversionResults[itemId]?.id
                )
            }
        )

        val finalMoveMap: Map<String, String> = batchPlan.moveTargets
        // Every path in `deletePaths` belongs to one of the planned changes, so the queued
        // MediaItem is always available; no fallback item is invented for a deleted file.
        val itemsToDelete: List<MediaItem> = batchPlan.deletePaths.mapNotNull { path ->
            finalChanges.firstOrNull { it.item.id == path }?.item
        }

        // The delete mode comes from DataStore, read directly: a WhileSubscribed StateFlow has no
        // collector here and would silently report its initial value instead of the user's choice.
        // The API-aware default (SYSTEM_TRASH from Android 11 on) lives in DeleteModeCodec, so this
        // is the only place that has to know it.
        val requestedMode = preferencesRepository.deleteModeFlow.first()
        val effectiveMode = DeleteRequestPolicy.effectiveModeOn(requestedMode, Build.VERSION.SDK_INT)
        if (effectiveMode != requestedMode) {
            Log.d(logTag, "applyChanges: API ${Build.VERSION.SDK_INT} has no system trash, using the app bin.")
        }

        // Plan C-1: read the move mode the same way, for the same reason.
        val moveMode = preferencesRepository.moveModeFlow.first()

        val moveRequests = finalMoveMap.map { (sourcePath, targetFolder) ->
            MediaMoveRepository.MoveItem(
                item = validatedChanges.firstOrNull { it.item.id == sourcePath }?.item
                    ?: fallbackMediaItem(sourcePath),
                targetFolderPath = targetFolder
            )
        }

        // Plan A: decide which moves can keep their MediaStore row. Resolving the rows costs one
        // query per item, so it only happens when a move is actually queued.
        val prepared = if (moveRequests.isEmpty()) {
            MediaMoveRepository.PreparedMoves(emptyList(), emptyList(), emptyList(), emptyMap(), emptyList())
        } else {
            mediaMoveRepository.prepareMoves(
                moves = moveRequests,
                atomic = moveMode == MoveMode.MEDIA_STORE_ATOMIC
            )
        }

        // The delete half is planned the same way a move is: one path resolution, then a split into
        // "the platform can delete this with one dialog" and "only the file system can". The delete
        // request is what makes a cloud-synced album stop restoring the photo, and the split is what
        // keeps one unindexed file from failing the whole batch.
        val deletePlan = if (itemsToDelete.isEmpty()) {
            MediaDeleteRepository.DeletePlan(
                kind = DeleteRequestPolicy.RequestKind.NONE,
                requestPaths = emptyList(),
                directFilePaths = emptyList(),
                requestUris = emptyList(),
                requestRowIds = emptyList()
            )
        } else {
            mediaDeleteRepository.prepareDelete(
                items = itemsToDelete,
                deleteMode = effectiveMode,
                sdkInt = Build.VERSION.SDK_INT
            )
        }

        val pipelineInput = ApplyPipelinePolicy.Input(
            moveMode = moveMode,
            deleteMode = effectiveMode,
            sdkInt = Build.VERSION.SDK_INT,
            atomicMoveCount = prepared.atomicMoves.size,
            degradedMoveCount = prepared.degradedMoves.size,
            noOpMoveCount = prepared.noOps.size,
            deleteCount = itemsToDelete.size,
            // Only the indexed half can raise a dialog; a batch of purely unindexed files has
            // nothing for the platform to confirm, so no dialog must be shown for it.
            requestableDeleteCount = deletePlan.requestPaths.size,
            keepCount = finalChanges.count { it.action is SwiperAction.Keep },
            conversionCount = conversionActionPaths.size
        )

        val plan = BatchPlan(
            validatedChanges = validatedChanges,
            moveRequests = moveRequests,
            itemsToDelete = itemsToDelete,
            preparedMoves = prepared,
            deletePlan = deletePlan,
            effectiveDeleteMode = effectiveMode,
            isSingle = isSingle,
            failedConversionPaths = failedConversionPaths
        )

        advancePipeline(plan, pipelineInput)
    }

    /**
     * Walks one batch through the platform dialogs in the order [ApplyPipelinePolicy] prescribes.
     *
     * Each branch either hands the batch back to the screen and returns (a dialog is now on screen),
     * or reaches the execution step and returns. Called again from every dialog callback, so the
     * sequencing lives in exactly one place.
     */
    private suspend fun CoroutineScope.advancePipeline(
        plan: BatchPlan,
        input: ApplyPipelinePolicy.Input
    ) {
        when (ApplyPipelinePolicy.firstStep(input)) {
            ApplyPipelinePolicy.Step.REQUEST_MOVE_WRITE -> {
                // One `createWriteRequest` for the whole batch. Nothing has been written yet: a
                // cancelled dialog leaves the queue and both albums exactly as they are.
                val sender = mediaMoveRepository.createWriteRequest(plan.preparedMoves.atomicUris)
                if (sender == null) {
                    // The platform refused to build the request (no grantable URIs). Falling back to
                    // the file path here would be the silent degradation the fix forbids, so the
                    // batch stops and the user is told.
                    Log.e(
                        logTag,
                        "advancePipeline: createWriteRequest failed for " +
                            "${plan.preparedMoves.atomicUris.size} URIs."
                    )
                    _uiState.update {
                        it.copy(
                            isApplyingChanges = false,
                            showSummarySheet = it.pendingChanges.isNotEmpty(),
                            toastMessage = context.getString(R.string.move_write_request_failed_toast)
                        )
                    }
                    return
                }
                pendingMoveWriteBatch = PendingMoveWriteBatch(plan = plan)
                Log.d(
                    logTag,
                    "advancePipeline: requesting move write access for " +
                        "${plan.preparedMoves.atomicUris.size} row(s) " +
                        "(${plan.preparedMoves.degradedMoves.size} degraded)."
                )
                _moveWriteRequest.emit(
                    androidx.activity.result.IntentSenderRequest.Builder(sender).build()
                )
                // Hand-off complete: onMoveWriteConfirmed/Cancelled continues this batch.
                return
            }

            ApplyPipelinePolicy.Step.REQUEST_DELETE -> {
                if (!requestPlatformDelete(plan, input, moveOutcomes = null, movesAlreadyApplied = false)) {
                    // The platform refused to *build* the request (no grantable URIs, a provider that
                    // does not implement the API). This is not a user cancellation, so the batch is
                    // not silently re-run at the file level either - for PERMANENT that would be the
                    // exact cloud-restore trigger this change removes. The user is told and the queue
                    // keeps everything.
                    Log.e(logTag, "advancePipeline: could not build the platform delete request.")
                    _uiState.update {
                        it.copy(
                            isApplyingChanges = false,
                            showSummarySheet = it.pendingChanges.isNotEmpty(),
                            toastMessage = context.getString(R.string.delete_request_failed_toast)
                        )
                    }
                }
                return
            }

            ApplyPipelinePolicy.Step.EXECUTE -> {
                executeAndSettle(
                    plan = plan,
                    applyMoves = true,
                    moveOutcomes = null,
                    platformDeleteGranted = false,
                    movesAlreadyApplied = false
                )
                return
            }

            ApplyPipelinePolicy.Step.NOTHING_TO_DO -> {
                Log.d(logTag, "advancePipeline: nothing to move and nothing to delete.")
                _uiState.update { it.copy(isApplyingChanges = false) }
                return
            }
        }
    }

    /** A placeholder item for a path the queue no longer holds (e.g. a converted screenshot). */
    private fun fallbackMediaItem(path: String): MediaItem {
        val parent = File(path).parent.orEmpty()
        return MediaItem(
            id = path,
            uri = Uri.fromFile(File(path)),
            displayName = File(path).name,
            mimeType = "application/octet-stream",
            dateAdded = 0L,
            dateModified = 0L,
            size = runCatching { File(path).length() }.getOrDefault(0L),
            bucketId = parent,
            bucketName = File(parent).name.orEmpty(),
            isVideo = false,
            width = 0,
            height = 0
        )
    }

    /**
     * Everything one apply pass decided, carried across the platform dialogs.
     *
     * [deletePlan] is planned **once**, before any dialog, and travels with the batch: re-resolving
     * the rows after a dialog would be a second lookup that can disagree with the first (the provider
     * may have already removed a row), and the plan is also what tells the execute step which paths
     * the platform already deleted and which still need file-level work.
     */
    private data class BatchPlan(
        val validatedChanges: List<PendingChange>,
        val moveRequests: List<MediaMoveRepository.MoveItem>,
        val itemsToDelete: List<MediaItem>,
        val preparedMoves: MediaMoveRepository.PreparedMoves,
        val deletePlan: MediaDeleteRepository.DeletePlan,
        val effectiveDeleteMode: DeleteMode,
        val isSingle: Boolean,
        /**
         * Exact paths whose video-to-image conversion failed in this pass.
         *
         * Recorded when the frame extractions finish (`conversionActionPaths - conversionResults`)
         * and carried across the platform dialogs so settlement uses the real answer instead of
         * the old guess that misread the move outcomes. A failed `ScreenshotAndDelete` is never
         * in [itemsToDelete] and stays queued for a retry.
         */
        val failedConversionPaths: Set<String> = emptySet()
    ) {
        /** The queued items of the paths the platform request covers. */
        val platformDeleteItems: List<MediaItem>
            get() = itemsToDeleteIn(deletePlan.requestPaths)

        /** The queued items no platform request can cover. */
        val directFileDeleteItems: List<MediaItem>
            get() = itemsToDeleteIn(deletePlan.directFilePaths)

        private fun itemsToDeleteIn(paths: List<String>): List<MediaItem> {
            if (paths.isEmpty()) return emptyList()
            val wanted = paths.toSet()
            return itemsToDelete.filter { it.id in wanted }
        }
    }

    /**
     * Batch held back while the Android 11+ media write-request dialog is open (plan A).
     *
     * It carries the already validated changes and the computed plan, because none of it may be
     * applied before the user answers the platform dialog.
     */
    private data class PendingMoveWriteBatch(
        val plan: BatchPlan
    )

    /** Set when the user confirms the Android media write-request dialog (plan A). */
    fun onMoveWriteConfirmed() {
        val batch = pendingMoveWriteBatch ?: return
        pendingMoveWriteBatch = null
        viewModelScope.launch {
            Log.d(
                logTag,
                "onMoveWriteConfirmed: executing ${batch.plan.preparedMoves.atomicMoves.size} atomic move(s)."
            )
            // Moves run first, then the delete half continues through its own dialog if it needs one.
            runApplyPass {
                executeAndSettle(
                    plan = batch.plan,
                    applyMoves = true,
                    moveOutcomes = null,
                    platformDeleteGranted = false,
                    movesAlreadyApplied = false
                )
            }
        }
    }

    /**
     * Set when the user dismisses the media write-request dialog.
     *
     * Nothing is moved and nothing is deleted: the queue keeps every item so the user can retry. This
     * is deliberately **not** a fallback to `renameTo` - a file-level move is what makes a
     * cloud-synced album pull a duplicate back, which is the very bug being fixed.
     */
    fun onMoveWriteCancelled() {
        if (pendingMoveWriteBatch == null) return
        pendingMoveWriteBatch = null
        Log.d(logTag, "onMoveWriteCancelled: keeping the pending changes, no file-level fallback.")
        _uiState.update {
            it.copy(
                isApplyingChanges = false,
                showSummarySheet = it.pendingChanges.isNotEmpty(),
                toastMessage = context.getString(R.string.move_write_cancelled_toast)
            )
        }
    }

    /**
     * Raises **one** platform delete dialog for the delete half of [plan].
     *
     * `SYSTEM_TRASH` builds a `createTrashRequest` (the photo stays recoverable from the gallery's own
     * bin), `PERMANENT` a `createDeleteRequest` (the platform removes row and file atomically). Both
     * are cloud-safe for the same reason: MediaProvider performs the deletion itself, so the sync
     * engine sees a real deletion instead of a file that mysteriously vanished.
     *
     * Only [MediaDeleteRepository.DeletePlan.requestPaths] go into the request. A file with no
     * MediaStore row has no URI to grant, and mixing it in makes the platform reject the whole batch
     * ("All requested items must be Media items"), which used to be able to take down every delete in
     * the batch. Those items are deleted at the file level after the grant instead.
     *
     * @param moveOutcomes the moves that already ran, or `null` when they still have to run after the
     *   dialog. Passing them along is what makes a mixed batch order-safe: the write grant comes
     *   first, the moves execute, then the delete dialog, and no state is lost in between.
     * @param movesAlreadyApplied `true` when the caller already ran the moves for the batch, so the
     *   grant callback must not run them a second time.
     * @return `false` when the request could not be built, so the caller can tell the user instead of
     *   silently degrading.
     */
    private suspend fun requestPlatformDelete(
        plan: BatchPlan,
        input: ApplyPipelinePolicy.Input,
        moveOutcomes: List<MediaMoveRepository.MoveOutcome>?,
        movesAlreadyApplied: Boolean
    ): Boolean {
        if (!plan.deletePlan.needsSystemRequest) return false
        if (input.sdkInt < ApplyPipelinePolicy.ANDROID_11) return false

        val uris = plan.deletePlan.requestUris
        val sender = when (plan.deletePlan.kind) {
            DeleteRequestPolicy.RequestKind.PERMANENT_DELETE ->
                mediaDeleteRepository.createDeleteRequest(uris)

            DeleteRequestPolicy.RequestKind.SYSTEM_TRASH ->
                mediaDeleteRepository.createTrashRequest(uris)

            DeleteRequestPolicy.RequestKind.NONE -> null
        }
        if (sender == null) {
            Log.w(
                logTag,
                "requestPlatformDelete: the platform refused a ${plan.deletePlan.kind} request " +
                    "for ${uris.size} URI(s)."
            )
            return false
        }

        pendingDeleteBatch = PendingDeleteBatch(
            plan = plan,
            moveOutcomes = moveOutcomes,
            movesAlreadyApplied = movesAlreadyApplied,
            requestKind = plan.deletePlan.kind,
            requestPathCount = plan.deletePlan.requestPaths.size
        )
        Log.d(
            logTag,
            "requestPlatformDelete: asking for ${plan.deletePlan.kind} over ${uris.size} item(s) " +
                "(${plan.deletePlan.directFilePaths.size} file-level)."
        )
        val request = androidx.activity.result.IntentSenderRequest.Builder(sender).build()
        _deleteRequest.emit(request)
        return true
    }

    /**
     * Moves, deletes and settles one batch.
     *
     * @param applyMoves `true` when this call has to execute the moves; `false` when they already ran
     *   before a platform dialog (a mixed batch whose write request came back granted).
     * @param moveOutcomes the moves that already ran, when [applyMoves] is `false`.
     * @param platformDeleteGranted when true the indexed half of the delete already happened inside
     *   the platform dialog: those paths must **not** be deleted or scanned again here.
     * @param movesAlreadyApplied `true` when the moves ran in an earlier step of this same batch (a
     *   mixed batch that granted its writes first and then raised the delete dialog). Scanning and
     *   bookkeeping belong to the invocation that actually moved the bytes, so this suppresses the
     *   duplicate work rather than repeating it.
     */
    private suspend fun CoroutineScope.executeAndSettle(
        plan: BatchPlan,
        applyMoves: Boolean,
        moveOutcomes: List<MediaMoveRepository.MoveOutcome>?,
        platformDeleteGranted: Boolean,
        movesAlreadyApplied: Boolean
    ) {
        val movesJustRan = applyMoves && !movesAlreadyApplied && plan.moveRequests.isNotEmpty()
        val appliedOutcomes = when {
            !applyMoves -> moveOutcomes.orEmpty()
            movesAlreadyApplied -> moveOutcomes.orEmpty()
            movesJustRan -> {
                Log.d(logTag, "executeAndSettle: executing move for ${plan.moveRequests.size} files.")
                mediaMoveRepository.executeMoves(plan.preparedMoves).outcomes
            }
            else -> emptyList()
        }

        if (movesJustRan) {
            // Scanning, row repair and the "we did this ourselves" bookkeeping all belong to the
            // invocation that actually moved the bytes. A mixed batch that hands its delete half to
            // the trash dialog comes back here a second time, and re-running them would be exactly
            // the duplicate scan this change set out to remove.
            //
            // A same-folder no-op outcome is excluded on purpose: the file never moved, so it is
            // neither "removed by us" nor something to re-scan or point at a new path.
            // Failed or unverified moves are strictly excluded as well so they never disappear.
            val noOpPaths = plan.preparedMoves.noOps.map { it.sourcePath }.toSet()
            val succeededMovePaths = appliedOutcomes
                .filter { it.successful && it.resultingItem != null && it.sourcePath !in noOpPaths }
                .map { it.sourcePath }
                .toSet()
            if (succeededMovePaths.isNotEmpty()) {
                appRemovedPaths.addAll(succeededMovePaths)
                // A move affects both the source and target album caches; invalidate so ghosts
                // cannot linger when reopening the album or task.
                mediaRepository.invalidateMediaCache(null)
            }
            // Record verified moves into move_history under a shared batchId.
            // Excluded: failed moves, unverified moves, and same-folder no-ops.
            val batchTaskId = currentTaskId.takeIf { it > 0L }
            val batchTaskName = _uiState.value.taskTitle.takeIf { it.isNotBlank() }
            withContext(NonCancellable) {
                runCatching {
                    moveHistoryRepository.recordVerifiedMoves(
                        outcomes = appliedOutcomes,
                        noOpPaths = noOpPaths,
                        taskId = batchTaskId,
                        taskName = batchTaskName
                    )
                }.onFailure { e ->
                    Log.e(logTag, "Failed to record move history", e)
                }
            }
            scanAndRepairMovedRows(plan, appliedOutcomes)
        }
        var deleteOutcomes: List<MediaMoveRepository.MoveOutcome> = emptyList()
        // Set when a platform delete request could not be built: the batch is kept queued and the
        // user is told with `delete_request_failed_toast` instead of a generic "applied" summary.
        var deleteRequestFailureToast: Int? = null

        if (plan.itemsToDelete.isNotEmpty()) {
            if (platformDeleteGranted) {
                // MediaProvider deleted the indexed half itself, inside the dialog: row *and* bytes.
                // Deleting or scanning those paths again here would be exactly the double write this
                // change removes (and a second `ContentResolver.delete` on a row that is already gone
                // either throws or silently reports 0 - which would look like a failed delete).
                val platformOutcomes = verifyPlatformDeleted(plan.platformDeleteItems)

                // Items without a MediaStore row never reached the request; they take the file path.
                val directOutcomes = deleteDirectFiles(plan.directFileDeleteItems)

                deleteOutcomes = (platformOutcomes + directOutcomes).map { outcome ->
                    MediaMoveRepository.MoveOutcome(
                        sourcePath = outcome.path,
                        successful = outcome.successful,
                        resultingItem = null,
                        failureReason = outcome.failureReason
                    )
                }
            } else {
                // Mixed batch: the moves are already applied, and the delete half may still need its
                // own confirmation. The policy decides that, so a batch that needs no delete dialog
                // does not raise one; if it does, the batch is handed off and the moves that already
                // ran travel along in `moveOutcomes`, so nothing about them is lost or re-run.
                val afterMoveInput = ApplyPipelinePolicy.Input(
                    moveMode = MoveMode.MEDIA_STORE_ATOMIC,
                    deleteMode = plan.effectiveDeleteMode,
                    sdkInt = Build.VERSION.SDK_INT,
                    atomicMoveCount = 0,
                    degradedMoveCount = 0,
                    deleteCount = plan.itemsToDelete.size,
                    requestableDeleteCount = plan.deletePlan.requestPaths.size
                )
                val needsOwnRequest =
                    ApplyPipelinePolicy.stepAfterMoveGrant(afterMoveInput) ==
                        ApplyPipelinePolicy.Step.REQUEST_DELETE

                // A request is only raised when this call has not already been through it. When the
                // moves ran in this very invocation, they are passed along so the callback does not
                // execute them a second time.
                if (needsOwnRequest && requestPlatformDelete(
                        plan = plan,
                        input = afterMoveInput,
                        moveOutcomes = appliedOutcomes,
                        movesAlreadyApplied = movesJustRan
                    )
                ) {
                    Log.d(
                        logTag,
                        "executeAndSettle: handing the delete half to the " +
                            "${plan.deletePlan.kind} dialog."
                    )
                    return
                }

                if (needsOwnRequest) {
                    // The batch is indexed and its delete mode carries a platform dialog (SYSTEM_TRASH
                    // or PERMANENT on Android 11+), yet the request builder refused to produce one
                    // (see `requestPlatformDelete`). That is *not* "no request needed": silently
                    // falling through to the in-app bin / file delete would be exactly the
                    // degradation those cloud-safe modes forbid. Keep **every** delete of the batch
                    // queued - including items that might have been handled at the file level - and
                    // tell the user so the refusal is visible while the sheet is open.
                    Log.e(
                        logTag,
                        "executeAndSettle: could not build the ${plan.deletePlan.kind} request for " +
                            "${plan.itemsToDelete.size} item(s); keeping them queued."
                    )
                    deleteOutcomes = perItemDeleteOutcomes(plan.itemsToDelete, allSucceeded = false)
                    deleteRequestFailureToast = R.string.delete_request_failed_toast
                } else {
                    // The plan needs no system request at all: APP_TRASH (silent in-app bin), or
                    // every delete item is unindexed so the platform has nothing to confirm and
                    // only the verified file-level delete applies.
                    Log.d(
                        logTag,
                        "executeAndSettle: executing delete for ${plan.itemsToDelete.size} files " +
                            "in mode ${plan.effectiveDeleteMode}."
                    )
                    deleteOutcomes = executeDeletes(plan)
                }
            }

            // `filter { it.successful }` ensures partial failures still mark the items that *were*
            // deleted as self-removed and evict them from the album cache, preventing false
            // "removed by another app" toasts and ghost thumbnails.
            val succeededDeletePaths = deleteOutcomes
                .filter { it.successful }
                .map { it.sourcePath }
                .toSet()
            if (succeededDeletePaths.isNotEmpty()) {
                appRemovedPaths.addAll(succeededDeletePaths)
                mediaRepository.invalidateMediaCache(succeededDeletePaths)
            }
        }

        settleBatch(
            validatedChanges = plan.validatedChanges,
            moveOutcomes = appliedOutcomes,
            deleteOutcomes = deleteOutcomes,
            isSingle = plan.isSingle,
            failedConversionPaths = plan.failedConversionPaths,
            noOpMovePaths = plan.preparedMoves.noOps.map { it.sourcePath }.toSet(),
            overrideToastMessage = deleteRequestFailureToast
        )
    }

    /**
     * Confirms, item by item, that the platform request really removed the photo.
     *
     * `RESULT_OK` is not proof on its own: the provider may still be finishing, and a ROM is free to
     * report a partial success. The answer that matters is the file system - a path that no longer
     * exists is a settled delete, a path that is still there stays queued and is reported.
     */
    private suspend fun verifyPlatformDeleted(
        items: List<MediaItem>
    ): List<MediaDeleteRepository.DeleteOutcome> {
        if (items.isEmpty()) return emptyList()
        return mediaDeleteRepository.verifyGone(items.map { it.id })
    }

    /** Deletes the items no platform request could cover, and verifies each one. */
    private suspend fun deleteDirectFiles(
        items: List<MediaItem>
    ): List<MediaDeleteRepository.DeleteOutcome> {
        if (items.isEmpty()) return emptyList()
        Log.d(
            logTag,
            "deleteDirectFiles: ${items.size} item(s) have no MediaStore row, deleting at the file level."
        )
        return mediaDeleteRepository.deleteUnindexedFiles(items.map { it.id })
    }

    /**
     * Refreshes MediaStore for the items that really moved, **once per batch**.
     *
     * Two things happen here and nowhere else:
     *  - the photos that took the file path get one de-duplicated `scanPaths([old, new])` request for
     *    the whole batch - the per-item scan inside `moveMediaToFolder` plus the second batch scan was
     *    the "double scan" this change removes, and it could re-index the old path with a fresh `_ID`;
     *  - the old row of such a photo is pointed at its new relative path best-effort instead of being
     *    deleted by `_ID`, which on Android 11+ would take the file with it (see `TrashRepository`).
     *
     * Atomic moves are deliberately excluded from the scan: their row was moved by
     * `ContentResolver.update`, so a scan would only invite a second provider write.
     */
    private suspend fun CoroutineScope.scanAndRepairMovedRows(
        plan: BatchPlan,
        appliedOutcomes: List<MediaMoveRepository.MoveOutcome>
    ) {
        // Same-folder moves produced an outcome with nothing to scan or repair: the file and its
        // row are exactly where they were.
        val noOpPaths = plan.preparedMoves.noOps.map { it.sourcePath }.toSet()

        // Use the actual execution flag (`outcome.usedFileLevelMove`) rather than guessing from
        // the initial plan, and attempt stale-row repair *before* firing MediaScanner so the two
        // never race against each other.
        val fileMovedOutcomes = appliedOutcomes.filter {
            it.successful &&
                it.resultingItem != null &&
                it.usedFileLevelMove &&
                it.sourcePath !in noOpPaths
        }
        val needsScanOutcomes = mutableListOf<MediaMoveRepository.MoveOutcome>()
        fileMovedOutcomes.forEach { outcome ->
            val repaired = mediaMoveRepository.tryUpdateStaleRow(
                oldPath = outcome.sourcePath,
                newPath = outcome.resultingItem!!.id,
                isVideo = plan.validatedChanges
                    .firstOrNull { it.item.id == outcome.sourcePath }
                    ?.item
                    ?.isVideo == true
            )
            if (!repaired) {
                needsScanOutcomes += outcome
            }
        }

        val pathsToScan = ApplyPipelinePolicy.scanPathsForFileMoves(
            needsScanOutcomes.map { outcome ->
                ApplyPipelinePolicy.FileMovedItem(
                    sourcePath = outcome.sourcePath,
                    resultingPath = outcome.resultingItem?.id ?: outcome.sourcePath,
                    succeeded = outcome.successful,
                    usedFileLevelMove = true
                )
            }
        )
        if (pathsToScan.isNotEmpty()) {
            Log.d(logTag, "Batch scan once for ${pathsToScan.size} path(s) after file-level moves.")
            fileOperationsHelper.scanPaths(pathsToScan)
        }
    }

    /**
     * Runs the delete half **when no platform request is involved**, and reports one outcome per item.
     *
     * This is the path for `APP_TRASH` (the silent in-app bin), for `PERMANENT` on API 29 (no
     * `createDeleteRequest`), and for the case where a delete request could not be built at all. Both
     * platform-backed modes return here with an empty list when a request *was* raised - the request
     * callback finishes those batches, and running a second file-level delete for the same items would
     * be the silent degradation these fixes exist to remove.
     */
    private suspend fun executeDeletes(plan: BatchPlan): List<MediaMoveRepository.MoveOutcome> {
        val items = plan.itemsToDelete
        return when (plan.effectiveDeleteMode) {
            DeleteMode.APP_TRASH -> {
                // Zero dialogs: the file goes into the hidden bin and the gallery forgets it.
                val result = trashRepository.moveToAppTrash(items)
                if (!result.allSucceeded) {
                    Log.w(logTag, "App trash moved ${result.succeeded} of ${result.total} items.")
                }
                perItemTrashOutcomes(items)
            }

            DeleteMode.PERMANENT -> {
                if (Build.VERSION.SDK_INT >= ApplyPipelinePolicy.ANDROID_11 &&
                    plan.deletePlan.requestPaths.isNotEmpty()
                ) {
                    // On Android 11+ a permanent delete *must* go through `createDeleteRequest`, and
                    // that request was either already raised (this call would not be reached) or could
                    // not be built. Falling back to `ContentResolver.delete`/`File.delete()` here is
                    // exactly the silent-delete that makes a cloud album restore the photo, so the
                    // items stay queued and are reported as failed.
                    Log.e(
                        logTag,
                        "executeDeletes: refusing to permanently delete " +
                            "${items.size} item(s) without a platform grant."
                    )
                    perItemDeleteOutcomes(items, allSucceeded = false)
                } else if (Build.VERSION.SDK_INT >= ApplyPipelinePolicy.ANDROID_11) {
                    // Every item is unindexed: there is no MediaStore row, so `createDeleteRequest`
                    // has nothing to confirm and the verified file-level delete of the remainder is
                    // the only applicable path. This is what keeps a pure `file://` permanent batch
                    // from silently failing on Android 11+.
                    deleteDirectFiles(plan.directFileDeleteItems).map { outcome ->
                        MediaMoveRepository.MoveOutcome(
                            sourcePath = outcome.path,
                            successful = outcome.successful,
                            resultingItem = null,
                            failureReason = outcome.failureReason
                        )
                    }
                } else {
                    // API 29: no request API exists, so split indexed vs unindexed strictly so
                    // `requestPaths` and `requestUris` stay 1:1 aligned.
                    val indexedOutcomes = if (plan.deletePlan.requestPaths.isNotEmpty()) {
                        mediaDeleteRepository.deleteIndexedWithoutRequest(
                            requestPaths = plan.deletePlan.requestPaths,
                            requestUris = plan.deletePlan.requestUris
                        )
                    } else {
                        emptyList()
                    }
                    val unindexedOutcomes = if (plan.directFileDeleteItems.isNotEmpty()) {
                        deleteDirectFiles(plan.directFileDeleteItems)
                    } else {
                        emptyList()
                    }
                    val byPath = (indexedOutcomes + unindexedOutcomes).associateBy { it.path }
                    items.map { item ->
                        val outcome = byPath[item.id]
                        MediaMoveRepository.MoveOutcome(
                            sourcePath = item.id,
                            successful = outcome?.successful == true,
                            resultingItem = null,
                            failureReason = outcome?.failureReason
                        )
                    }
                }
            }

            // `SYSTEM_TRASH` only lands here below Android 11 (no system bin exists). The request was
            // never raised, so the in-app bin is the mode's documented API 29 fallback.
            DeleteMode.SYSTEM_TRASH -> {
                Log.d(logTag, "executeDeletes: no system bin on API ${Build.VERSION.SDK_INT}, using the app bin.")
                val result = trashRepository.moveToAppTrash(items)
                if (!result.allSucceeded) {
                    Log.w(logTag, "App trash moved ${result.succeeded} of ${result.total} items.")
                }
                perItemTrashOutcomes(items)
            }
        }
    }

    /**
     * Turns a batch-level app-bin verdict into per-item outcomes.
     *
     * The trash repository reports counts, not paths, so a partial failure is resolved by asking the
     * file system which items are really gone. That is what lets a partial batch settle its successful
     * items instead of freezing the whole queue.
     */
    private fun perItemTrashOutcomes(items: List<MediaItem>): List<MediaMoveRepository.MoveOutcome> =
        items.map { item ->
            val gone = runCatching { !File(item.id).exists() }.getOrDefault(false)
            MediaMoveRepository.MoveOutcome(
                sourcePath = item.id,
                successful = gone,
                resultingItem = null,
                failureReason = if (gone) null else "delete failed"
            )
        }

    /**
     * Turns a batch-level delete verdict into per-item outcomes.
     *
     * A verdict of `true` means the batch reported success, and is only trusted together with the
     * file-system check: an item that was reported deleted but is still on disk must stay queued, so
     * the queue never claims to have removed something the user can still see in the album.
     */
    private fun perItemDeleteOutcomes(
        items: List<MediaItem>,
        allSucceeded: Boolean
    ): List<MediaMoveRepository.MoveOutcome> = items.map { item ->
        val gone = runCatching { !File(item.id).exists() }.getOrDefault(allSucceeded)
        MediaMoveRepository.MoveOutcome(
            sourcePath = item.id,
            successful = gone,
            resultingItem = null,
            failureReason = if (gone) null else "delete failed"
        )
    }

    /**
     * Batch held back while a platform delete dialog is on screen.
     *
     * It carries the whole plan plus the moves that already ran, because none of it may be applied
     * twice: after a mixed batch has its atomic moves granted and executed, this dialog only has to
     * finish the delete half.
     */
    private data class PendingDeleteBatch(
        val plan: BatchPlan,
        /** Moves already executed before this dialog, or `null` when they still have to run after it. */
        val moveOutcomes: List<MediaMoveRepository.MoveOutcome>?,
        /** `true` when the caller of this dialog already ran the moves itself. */
        val movesAlreadyApplied: Boolean,
        /** Which request builder produced this dialog (for logging and the toast wording). */
        val requestKind: DeleteRequestPolicy.RequestKind,
        /** How many items the request covered, so the direct-file remainder can be named. */
        val requestPathCount: Int
    ) {
        val validatedChanges: List<PendingChange> get() = plan.validatedChanges
        val itemsToDelete: List<MediaItem> get() = plan.itemsToDelete
        val isSingle: Boolean get() = plan.isSingle
    }

    /**
     * Set when the user confirms a platform delete dialog (`createTrashRequest` or
     * `createDeleteRequest`).
     *
     * The platform has already removed the indexed items: their row **and** their bytes are gone. That
     * is why this must not delete them again nor scan them again - a second `ContentResolver.delete`
     * on a removed row either throws or reports 0, and a scan of a path that the provider just
     * deleted is what invites a second provider write. Only the verification (did the bytes really
     * go?) and the unindexed remainder are handled here.
     */
    fun onDeleteRequestConfirmed() {
        val batch = pendingDeleteBatch ?: return
        pendingDeleteBatch = null
        viewModelScope.launch {
            Log.d(
                logTag,
                "onDeleteRequestConfirmed: finishing ${batch.validatedChanges.size} change(s) " +
                    "after a ${batch.requestKind} grant over ${batch.requestPathCount} item(s)."
            )

            runApplyPass {
                executeAndSettle(
                    plan = batch.plan,
                    applyMoves = !batch.movesAlreadyApplied && batch.moveOutcomes == null,
                    moveOutcomes = batch.moveOutcomes,
                    platformDeleteGranted = true,
                    movesAlreadyApplied = batch.movesAlreadyApplied
                )
            }
        }
    }

    /**
     * Set when the user dismisses a platform delete dialog. Nothing is deleted and nothing degrades.
     *
     * In particular this never re-runs the batch as `File.delete()` or as an `APP_TRASH` move: a
     * file-level delete is precisely what a cloud-synced album reads as "local data lost" and repairs
     * by downloading the photo again. Every **delete** stays in the queue so the user can retry.
     *
     * A mixed batch, however, has already executed its **moves** by the time this dialog appears
     * (the pipeline grants the write request, runs the moves, and only then asks about the deletes).
     * Those files really left their album, so they must settle here - leaving them queued would list
     * photos the user can no longer find, and re-applying the batch would try to move a file that is
     * not there any more.
     */
    fun onDeleteRequestCancelled() {
        val batch = pendingDeleteBatch ?: return
        pendingDeleteBatch = null
        Log.d(
            logTag,
            "onDeleteRequestCancelled: keeping ${batch.validatedChanges.size} pending change(s), " +
                "no file-level fallback."
        )
        val isPermanent = batch.requestKind == DeleteRequestPolicy.RequestKind.PERMANENT_DELETE
        val cancelToastRes = if (isPermanent) {
            R.string.permanent_delete_cancelled_toast
        } else {
            R.string.system_trash_cancelled_toast
        }

        val executedMoves = batch.moveOutcomes.orEmpty().filter { it.successful }
        if (executedMoves.isEmpty()) {
            _uiState.update {
                it.copy(
                    isApplyingChanges = false,
                    showSummarySheet = it.pendingChanges.isNotEmpty(),
                    toastMessage = context.getString(cancelToastRes)
                )
            }
            return
        }

        // The moves of this batch already happened; settle exactly those and keep every delete queued.
        viewModelScope.launch {
            Log.d(
                logTag,
                "onDeleteRequestCancelled: settling ${executedMoves.size} move(s) that already ran."
            )
            runApplyPass {
                settleBatch(
                    validatedChanges = batch.validatedChanges,
                    moveOutcomes = executedMoves,
                    deleteOutcomes = batch.itemsToDelete.map { item ->
                        MediaMoveRepository.MoveOutcome(
                            sourcePath = item.id,
                            successful = false,
                            resultingItem = null,
                            failureReason = "delete cancelled"
                        )
                    },
                    isSingle = batch.isSingle,
                    noOpMovePaths = batch.plan.preparedMoves.noOps.map { it.sourcePath }.toSet(),
                    overrideToastMessage = cancelToastRes,
                    failedConversionPaths = batch.plan.failedConversionPaths
                )
            }
        }
    }

    /** Backwards-compatible alias kept for the screen's existing system-bin launcher callback. */
    fun onSystemTrashConfirmed() = onDeleteRequestConfirmed()

    /** Backwards-compatible alias kept for the screen's existing system-bin launcher callback. */
    fun onSystemTrashCancelled() = onDeleteRequestCancelled()


    private suspend fun synchronizeUnindexedChanges(changes: List<PendingChange>): List<PendingChange>? {
        val unindexedChanges = changes.filter { it.item.uri.scheme == "file" }
        if (unindexedChanges.isEmpty()) {
            return changes // No un-indexed items, return original list
        }

        val pathsToScan = unindexedChanges.map { it.item.id }
        Log.d(logTag, "synchronizeUnindexedChanges: Found ${pathsToScan.size} items with file:// URIs. Scanning.")

        val scanSuccess = mediaRepository.scanPathsAndWait(pathsToScan)
        if (!scanSuccess) {
            Log.e(logTag, "synchronizeUnindexedChanges: scanPathsAndWait FAILED.")
            return null
        }

        Log.d(logTag, "synchronizeUnindexedChanges: Scan successful. Fetching refreshed items.")
        val refreshedItemsMap = mediaRepository.getMediaItemsFromPaths(pathsToScan).associateBy { it.id }

        // Create a new list, updating with refreshed items where available
        return changes.map { originalChange ->
            refreshedItemsMap[originalChange.item.id]?.let { refreshedItem ->
                originalChange.copy(item = refreshedItem) // Update with new MediaItem
            } ?: originalChange // Keep original if it failed to index
        }
    }


    /**
     * Settles one applied batch **per item**.
     *
     * The previous version took a single boolean for the whole batch: one failed photo left every row
     * in the queue (including the ones already moved) and skipped every album-count update, so the
     * summary sheet listed photos that were no longer there and re-applying tried to move files that
     * had already left their album.
     *
     * Now [MoveBatchAccounting] splits the batch into settled and failed items:
     *  - a settled item leaves the queue, its folders are re-counted and its task decision is written;
     *  - a failed item stays queued, so the user can see exactly what is left and retry it;
     *  - the toast reports "x applied, y failed" instead of a blanket error.
     */
    private suspend fun settleBatch(
        validatedChanges: List<PendingChange>,
        moveOutcomes: List<MediaMoveRepository.MoveOutcome>,
        deleteOutcomes: List<MediaMoveRepository.MoveOutcome>,
        isSingle: Boolean = false,
        /**
         * Toast to show instead of the generic "x applied" summary.
         *
         * Used by the cancel paths: a batch whose moves succeeded but whose delete dialog was
         * dismissed must say "nothing was deleted, your selection is still pending" - the default
         * "3 applied" would claim a completion the user did not grant.
         */
        @StringRes overrideToastMessage: Int? = null,
        /**
         * Paths whose move was a same-folder no-op. They are excluded from the album counters: the
         * item never left its folder, so subtracting and re-adding it would be noise at best.
         */
        noOpMovePaths: Set<String> = emptySet(),
        /**
         * Exact conversion failures recorded by the apply pass.
         *
         * `null` means "not reported" (kept for the cancel paths, which settle before any conversion
         * would matter); a set - even an empty one - is the authoritative answer used instead of
         * guessing from the move outcomes.
         */
        failedConversionPaths: Set<String>? = null
    ) {
        val moveResults: Map<String, MediaItem> = moveOutcomes
            .filter { it.successful && it.resultingItem != null }
            .associate { it.sourcePath to it.resultingItem!! }
        val moveFailures = moveOutcomes.filterNot { it.successful }.map { it.sourcePath }.toSet()
        val deleteFailures = deleteOutcomes.filterNot { it.successful }.map { it.sourcePath }.toSet()
        val reservedForDeletion = deleteOutcomes.map { it.sourcePath }.toSet()

        // Conversion verdicts: the real answer when the pipeline supplied one, otherwise the
        // conservative fallback for callers that only know the move/delete outcomes. A conversion
        // whose item was *not* reserved for deletion never failed (pure `Screenshot` settles even
        // when nothing was moved), so only conversion items whose delete half failed can be
        // considered failed here.
        val conversionItems = validatedChanges.filter {
            it.action is SwiperAction.Screenshot || it.action is SwiperAction.ScreenshotAndDelete
        }
        val effectiveFailedConversions: Set<String> = failedConversionPaths
            ?: conversionItems
                .filter { change ->
                    change.item.id !in moveResults.keys &&
                        change.item.id in moveFailures &&
                        change.item.id in reservedForDeletion
                }
                .map { it.item.id }
                .toSet()

        // The per-item rule lives in [BatchSettlementPolicy] so it is unit tested instead of being
        // buried in this method: a keep never touches the disk, a move only settles when it produced a
        // new item, a delete settles unless its half failed.
        val settlement = BatchSettlementPolicy.split(
            changes = validatedChanges.map { change ->
                BatchSettlementPolicy.Change(
                    itemPath = change.item.id,
                    kind = when (change.action) {
                        is SwiperAction.Keep -> BatchSettlementPolicy.Kind.KEEP
                        is SwiperAction.Move -> BatchSettlementPolicy.Kind.MOVE
                        is SwiperAction.Delete -> BatchSettlementPolicy.Kind.DELETE
                        is SwiperAction.Screenshot -> BatchSettlementPolicy.Kind.CONVERT
                        is SwiperAction.ScreenshotAndDelete -> BatchSettlementPolicy.Kind.CONVERT_AND_DELETE
                    }
                )
            },
            outcome = BatchSettlementPolicy.Outcome(
                movedPaths = moveResults.keys,
                failedMovePaths = moveFailures,
                failedDeletePaths = deleteFailures,
                failedConversionPaths = effectiveFailedConversions
            )
        )
        val settledPathsByKey = settlement.settledPaths
        val settledChanges = validatedChanges.filter { it.item.id in settledPathsByKey }
        val failedChanges = validatedChanges.filter { it.item.id in settlement.failedPaths }
        val failedMoveCount = failedChanges.count { it.action is SwiperAction.Move }
        val dominantMoveFailureCode = MoveVerificationPolicy.dominantFailureCode(
            moveOutcomes
                .filterNot { it.successful }
                .mapNotNull { outcome ->
                    outcome.verificationCode
                        ?: if (MoveVerificationPolicy.isProviderFailure(outcome.failureReason)) {
                            MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED
                        } else {
                            null
                        }
                }
        )
        val moveFailureReasonLabel = localizedMoveFailureReason(dominantMoveFailureCode)

        if (settledChanges.isEmpty()) {
            Log.e(
                logTag,
                "settleBatch: every item failed (failedMoves=$failedMoveCount, code=$dominantMoveFailureCode), leaving the queue untouched."
            )
            // `error` is rendered behind the summary sheet, so it alone left the user staring at a
            // sheet that appeared to do nothing. The toast is what makes the failure visible while
            // the sheet is still open.
            val failureMessage = when {
                overrideToastMessage != null -> context.getString(overrideToastMessage)
                failedMoveCount > 0 -> context.getString(
                    R.string.move_failed_all_toast,
                    failedMoveCount,
                    moveFailureReasonLabel
                )
                else -> context.getString(R.string.failed_apply_changes)
            }
            _uiState.update {
                it.copy(
                    error = failureMessage,
                    toastMessage = failureMessage,
                    showSummarySheet = true,
                    isApplyingChanges = false
                )
            }
            return
        }

        val folderDeltas = mutableMapOf<String, FolderDelta>()

        // Only the settled items change the album counters - and only those whose file really
        // left or arrived. A "keep" touches nothing, and a same-folder no-op move leaves the
        // item in its album: subtracting and re-adding it would cancel out at best and, for a
        // photo that was already the last of its folder, could drop a folder that still exists.
        settledChanges.forEach { change ->
            if (change.action is SwiperAction.Keep) return@forEach
            if (change.action is SwiperAction.Screenshot) return@forEach
            if (change.item.id in noOpMovePaths) return@forEach
            val item = change.item
            File(item.id).parent?.let { folderPath ->
                val currentDelta = folderDeltas.getOrDefault(folderPath, FolderDelta(0, 0L))
                folderDeltas[folderPath] = currentDelta.copy(
                    itemCountChange = currentDelta.itemCountChange - 1,
                    sizeChange = currentDelta.sizeChange - item.size
                )
            }
        }
        settledChanges.forEach { change ->
            val newItem = moveResults[change.item.id] ?: return@forEach
            if (change.item.id in noOpMovePaths) return@forEach
            File(newItem.id).parent?.let { folderPath ->
                val currentDelta = folderDeltas.getOrDefault(folderPath, FolderDelta(0, 0L))
                folderDeltas[folderPath] = currentDelta.copy(
                    itemCountChange = currentDelta.itemCountChange + 1,
                    sizeChange = currentDelta.sizeChange + newItem.size
                )
            }
        }

        if (folderDeltas.isNotEmpty()) {
            folderUpdateEventBus.post(FolderUpdateEvent.FolderBatchUpdate(folderDeltas))
        }

        // Clear cached conversion artifacts for items that have now settled.
        settledChanges.forEach { sessionConvertedImages.remove(it.item.id) }

        // Set for in-session logic, MUST use original paths
        sessionProcessedMediaIds.addAll(settledChanges.map { it.item.id }.toSet())

        // Set for permanent storage, MUST use final paths for files that still exist
        val permanentPathsToStore = mutableSetOf<String>()
        settledChanges.forEach { change ->
            when (change.action) {
                is SwiperAction.Keep, is SwiperAction.Screenshot -> {
                    permanentPathsToStore.add(change.item.id)
                }
                is SwiperAction.Move, is SwiperAction.ScreenshotAndDelete -> {
                    moveResults[change.item.id]?.let { permanentPathsToStore.add(it.id) }
                }
                is SwiperAction.Delete -> { }
            }
        }
        if (ProgressSourcePolicy.shouldWriteLegacyStore(currentTaskId, _rememberProcessedMediaEnabled) &&
            permanentPathsToStore.isNotEmpty()
        ) {
            withContext(NonCancellable) { preferencesRepository.addProcessedMediaPaths(permanentPathsToStore) }
        }

        val settledPaths = settledChanges.map { it.item.id }.toSet()
        val remainingChanges = PendingChangePolicy.removeByPaths(
            _uiState.value.pendingChanges,
            settledPaths,
            PendingChange::itemPath
        )
        val summary = processSummaryLists(remainingChanges, _uiState.value.folderIdToNameMap)
        val feedback = SettlementFeedbackPolicy.feedback(
            settledCount = settledChanges.size,
            failedCount = failedChanges.size,
            isSingle = isSingle,
            overrideToast = overrideToastMessage != null
        )
        val feedbackToast = when (feedback) {
            SettlementFeedbackPolicy.Feedback.Override ->
                context.getString(overrideToastMessage ?: R.string.changes_applied_success)
            is SettlementFeedbackPolicy.Feedback.Partial ->
                if (failedMoveCount > 0) {
                    context.getString(
                        R.string.move_failed_partial_toast,
                        feedback.applied,
                        feedback.failed,
                        failedMoveCount,
                        moveFailureReasonLabel
                    )
                } else {
                    context.getString(R.string.changes_applied_partial, feedback.applied, feedback.failed)
                }
            SettlementFeedbackPolicy.Feedback.SingleApplied ->
                context.getString(R.string.summary_single_change_applied_toast)
            SettlementFeedbackPolicy.Feedback.AllFailed,
            SettlementFeedbackPolicy.Feedback.Applied ->
                context.getString(R.string.changes_applied_success)
        }

        // Settled changes are final: fold them into the task *before* resetting isApplyingChanges
        // so no race window exists where a new apply or revert sees half-persisted state.
        if (currentTaskId > 0L) {
            val settlementPlan = SettlementPersistencePolicy.plan(
                settledChanges.map { change ->
                    SettlementPersistencePolicy.SettledChange(
                        oldPath = change.item.id,
                        kind = when (change.action) {
                            is SwiperAction.Keep -> SettlementPersistencePolicy.Kind.KEEP
                            is SwiperAction.Delete -> SettlementPersistencePolicy.Kind.DELETE
                            is SwiperAction.Move -> SettlementPersistencePolicy.Kind.MOVE
                            is SwiperAction.Screenshot -> SettlementPersistencePolicy.Kind.CONVERT
                            is SwiperAction.ScreenshotAndDelete ->
                                SettlementPersistencePolicy.Kind.CONVERT_AND_DELETE
                        },
                        newPath = moveResults[change.item.id]?.id,
                        targetBucketPath = (change.action as? SwiperAction.Move)?.targetFolderPath
                    )
                }
            )
            val now = System.currentTimeMillis()
            val batchEntities = settlementPlan.writes.map { write ->
                TaskMediaStateEntity(
                    taskId = currentTaskId,
                    mediaPath = write.mediaPath,
                    mediaId = 0L,
                    decision = write.decision,
                    targetBucketPath = write.targetBucketPath,
                    isNewExternal = write.mediaPath in restoredNewExternalPaths,
                    updatedAt = now
                )
            }

            withContext(NonCancellable) {
                withTaskStateLock {
                    if (settlementPlan.pathsToClear.isNotEmpty()) {
                        taskRepository.clearStates(currentTaskId, settlementPlan.pathsToClear)
                    }
                    if (batchEntities.isNotEmpty()) {
                        taskRepository.saveStates(batchEntities)
                    }
                }
            }
            val touched = settlementPlan.touchedPaths
            taskDecidedPaths = taskDecidedPaths - touched
            taskDecisionByPath = taskDecisionByPath - touched
            taskMoveTargetByPath = taskMoveTargetByPath - touched

            settlementPlan.writes.forEach { write ->
                if (MediaDecision.isFinal(write.decision)) {
                    taskDecidedPaths = taskDecidedPaths + write.mediaPath
                    taskDecisionByPath = taskDecisionByPath + (write.mediaPath to write.decision)
                    write.targetBucketPath?.let { target ->
                        taskMoveTargetByPath = taskMoveTargetByPath + (write.mediaPath to target)
                    }
                }
            }
            persistTaskProgress()
        }

        _uiState.update {
            it.copy(
                pendingChanges = remainingChanges,
                showSummarySheet = remainingChanges.isNotEmpty(),
                isApplyingChanges = false,
                toastMessage = feedbackToast,
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves
            ).withDerivedConversionFlag()
        }
        refreshQueueItemStatuses()

        if (failedChanges.isNotEmpty()) {
            Log.w(
                logTag,
                "settleBatch: ${settledChanges.size} settled, ${failedChanges.size} kept in the queue (failedMoves=$failedMoveCount, code=$dominantMoveFailureCode)."
            )
        }
    }

    private fun localizedMoveFailureReason(code: MoveVerificationPolicy.ResultCode?): String =
        context.getString(
            when (code) {
                MoveVerificationPolicy.ResultCode.SOURCE_STILL_EXISTS ->
                    R.string.move_fail_reason_source_still_exists
                MoveVerificationPolicy.ResultCode.DEST_MISSING,
                MoveVerificationPolicy.ResultCode.DEST_NOT_A_FILE ->
                    R.string.move_fail_reason_dest_missing
                MoveVerificationPolicy.ResultCode.WRONG_TARGET_FOLDER,
                MoveVerificationPolicy.ResultCode.RELATIVE_PATH_MISMATCH ->
                    R.string.move_fail_reason_wrong_folder
                MoveVerificationPolicy.ResultCode.SIZE_MISMATCH ->
                    R.string.move_fail_reason_size_mismatch
                MoveVerificationPolicy.ResultCode.SOURCE_DELETE_FAILED ->
                    R.string.move_fail_reason_source_delete_failed
                MoveVerificationPolicy.ResultCode.PROVIDER_REJECTED ->
                    R.string.move_fail_reason_provider_rejected
                MoveVerificationPolicy.ResultCode.VERIFIED,
                null -> R.string.move_fail_reason_generic
            }
        )

    fun showAddTargetFolderDialog() {
        _uiState.update { it.copy(showAddTargetFolderDialog = true) }
        val currentTargetPaths = _uiState.value.targetFolders.map { it.first }.toSet()
        val initialPath = _uiState.value.defaultCreationPath

        folderSearchManager.prepareForSearch(
            initialPath = initialPath,
            coroutineScope = viewModelScope,
            excludedFolders = currentTargetPaths
        )
    }

    /**
     * Opens the shared target-album manager for the currently open task.
     *
     * The manager writes to Room directly; when the user removes an album the swiper's in-memory
     * queued moves pointing at it are dropped as well, and the quick bar reloads from the updated
     * project target list immediately.
     */
    fun openManageTargetAlbums() {
        val taskId = currentTaskId
        if (taskId <= 0L) return
        targetAlbumManager.open(taskId)
    }

    /** Opens the shared organize-album (source album) manager for the currently open task. */
    fun openManageSourceAlbums() {
        val taskId = currentTaskId
        if (taskId <= 0L) return
        sourceAlbumManager.open(taskId)
    }

    /**
     * Applies the consequences of an organize-album add/remove to the open swiper.
     *
     *  - A removal drops any in-memory pending changes and skipped markers that belonged to the
     *    removed album (the manager already cleared this task's Room rows in the same pass) and
     *    then reloads the queue from the shrunk scope.
     *  - An addition simply reloads the queue: the manager already persisted the album and rewrote
     *    the task's counters/status, so `loadTaskMedia()` picks up the new photos, lands on the
     *    first still-unprocessed one and promotes a completed task back to an active session.
     */
    private suspend fun handleSourceAlbumScopeChanged(change: SourceAlbumManager.ScopeChange) {
        if (change.taskId <= 0L || change.taskId != currentTaskId) return
        if (change.removedAlbumPath != null && change.removedPhotoPaths.isNotEmpty()) {
            val removed = change.removedPhotoPaths
            val state = _uiState.value
            val remainingPending = PendingChangePolicy.removeByPaths(
                state.pendingChanges,
                removed,
                PendingChange::itemPath
            )
            _uiState.update { current ->
                current.withPendingChanges(remainingPending).copy(
                    sessionSkippedMediaIds = current.sessionSkippedMediaIds - removed
                )
            }
            taskDecidedPaths = taskDecidedPaths - removed
            taskDecisionByPath = taskDecisionByPath - removed
            taskMoveTargetByPath = taskMoveTargetByPath - removed
            sessionProcessedMediaIds.removeAll(removed)
        }
        // The scope changed: rebuild the queue from Room + the remaining albums with the task's
        // own sort order. Reload is the single place that also handles a completed -> active task.
        loadTaskMedia()
    }

    /** Drops in-memory pending moves that point at [removedPath] after the manager removed it. */
    private suspend fun dropInMemoryMovesTo(removedPath: String) {
        val dropPaths = TaskTargetAlbumPolicy.inMemoryMovePathsToDrop(
            pendingMoves = _uiState.value.pendingChanges.mapNotNull { change ->
                val action = change.action as? SwiperAction.Move ?: return@mapNotNull null
                change.itemPath to action.targetFolderPath
            },
            removedTargetPath = removedPath
        ).toSet()
        if (dropPaths.isEmpty()) return
        val taskId = currentTaskId
        _uiState.update { currentState ->
            val remaining = PendingChangePolicy.removeByPaths(
                currentState.pendingChanges,
                dropPaths,
                PendingChange::itemPath
            )
            val withSummary = currentState.withPendingChanges(remaining)
            val refreshedStatuses = computeItemStatusByPath(
                pendingChanges = remaining,
                skippedPaths = currentState.sessionSkippedMediaIds,
                folderIdToNameMap = currentState.folderIdToNameMap
            )
            val activeSpec = currentState.activeFilterSpec
            if (currentState.isFilteredViewActive && activeSpec != null) {
                val newFiltered = QueueFilteredViewPolicy.matchingIndices(
                    queue = currentState.allMediaItems,
                    spec = activeSpec,
                    statusByPath = refreshedStatuses,
                    newExternalPaths = currentState.newExternalPaths
                )
                val firstDroppedInFilter = newFiltered.firstOrNull {
                    currentState.allMediaItems.getOrNull(it)?.id in dropPaths
                }
                if (firstDroppedInFilter != null &&
                    (currentState.isFilteredViewExhausted || currentState.currentItem == null)
                ) {
                    withSummary.copy(
                        itemStatusByPath = refreshedStatuses,
                        filteredIndices = newFiltered,
                        currentItem = currentState.allMediaItems[firstDroppedInFilter],
                        currentIndex = firstDroppedInFilter,
                        isFilteredViewExhausted = false,
                        isSortingComplete = false,
                        isTaskCompleted = false,
                        isReviewingCompleted = false,
                        videoPlaybackPosition = 0L,
                        videoPlaybackSpeed = _defaultVideoSpeed,
                        isVideoMuted = true
                    )
                } else {
                    withSummary.copy(
                        itemStatusByPath = refreshedStatuses,
                        filteredIndices = newFiltered
                    )
                }
            } else {
                // The dropped moves return their photos to the to-be-organized queue. If the card was
                // already past them (queue exhausted / no current item), bring the first one back in
                // front of the user instead of stranding them behind a "done" panel.
                val firstDroppedIndex = currentState.allMediaItems
                    .indexOfFirst { it.id in dropPaths }
                if (firstDroppedIndex != -1 &&
                    (currentState.isSortingComplete || currentState.currentItem == null)
                ) {
                    withSummary.copy(
                        itemStatusByPath = refreshedStatuses,
                        currentItem = currentState.allMediaItems[firstDroppedIndex],
                        currentIndex = firstDroppedIndex,
                        isSortingComplete = false,
                        isTaskCompleted = false,
                        isReviewingCompleted = false,
                        videoPlaybackPosition = 0L,
                        videoPlaybackSpeed = _defaultVideoSpeed,
                        isVideoMuted = true
                    )
                } else {
                    withSummary.copy(itemStatusByPath = refreshedStatuses)
                }
            }
        }
        taskDecisionByPath = taskDecisionByPath - dropPaths
        taskMoveTargetByPath = taskMoveTargetByPath - dropPaths
        if (taskId > 0L) {
            // Serialise with any still-running swipe write so a PENDING_MOVE row for one of the
            // dropped photos can never land after the deletion, and wait for it to finish before
            // the progress recount asks the database whether anything is still pending.
            withTaskStateLock {
                taskRepository.clearStates(taskId, dropPaths)
            }
        }
        refreshQueueItemStatuses()
        persistTaskProgress()
    }

    /** Re-reads the task's target albums after the manager added or removed one. */
    private fun refreshProjectTargetAlbums() {
        val taskId = currentTaskId
        viewModelScope.launch {
            refreshTaskTargetAlbums(taskId)
            refreshQueueItemStatuses()
        }
    }

    fun showForgetMediaInFolderDialog() {
        viewModelScope.launch {
            val foldersWithHistory = mediaRepository.getFoldersWithProcessedMedia()
            if (foldersWithHistory.isEmpty()) {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.no_sorted_history_toast)) }
                return@launch
            }
            folderSearchManager.prepareWithPreFilteredList(foldersWithHistory)
            _uiState.update { it.copy(showForgetMediaSearchDialog = true) }
        }
    }

    fun onPathSelected(path: String) {
        folderSearchManager.selectPath(path)
    }

    fun onSearchFocusChanged(isFocused: Boolean) {
        if (!isFocused) {
            folderSearchManager.revertSearchIfEmpty()
        }
    }

    fun dismissAddTargetFolderDialog() {
        folderSearchManager.reset()
        _uiState.update { it.copy(showAddTargetFolderDialog = false) }
    }

    fun dismissForgetMediaSearchDialog() {
        folderSearchManager.reset()
        _uiState.update { it.copy(showForgetMediaSearchDialog = false) }
    }

    fun forgetSortedMediaInFolder(folderPath: String) {
        viewModelScope.launch {
            // Remove from persistent storage
            preferencesRepository.removeProcessedMediaPathsInFolder(folderPath)
            preferencesRepository.removePermanentlySortedFolder(folderPath)

            // Also remove from session-specific history to handle partially-sorted folders
            val removedFromSession = sessionProcessedMediaIds.removeAll { path ->
                try {
                    File(path).parent == folderPath
                } catch (e: Exception) {
                    false
                }
            }
            if (removedFromSession) {
                Log.d(logTag, "Removed session-sorted media from '$folderPath'.")
            }

            _uiState.update { it.copy(toastMessage = context.getString(R.string.forget_success_toast, File(folderPath).name)) }
            // Re-initialize media to reflect the changes immediately
            reloadTask()
        }
    }


    fun confirmFolderSelection(newFolderName: String, addToFavorites: Boolean, alsoMove: Boolean) {
        val searchState = folderSearchManager.state.value

        if (newFolderName.isNotBlank()) {
            val parentPath = searchState.browsePath ?: searchState.searchQuery
            if (parentPath.isNotBlank()) {
                createAndAddTargetFolder(newFolderName, parentPath, addToFavorites, alsoMove)
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.select_parent_location_toast)) }
            }
        }
        else {
            val importPath = searchState.browsePath
            if (importPath != null) {
                importTargetFolder(importPath, addToFavorites, alsoMove)
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.select_folder_import_toast)) }
            }
        }
    }

    fun resetFolderSelectionToDefault() {
        val defaultPath = _uiState.value.defaultCreationPath
        folderSearchManager.selectPath(defaultPath)
    }

    private fun createAndAddTargetFolder(newFolderName: String, parentPath: String, addToFavorites: Boolean, alsoMove: Boolean) {
        viewModelScope.launch {
            mediaRepository.createNewFolder(newFolderName, parentPath).onSuccess { newFolderPath ->
                lastUsedTargetPath = parentPath
                val taskId = currentTaskId
                if (taskId > 0L) {
                    // Task mode: the project's Room-backed target list is the quick bar, so a
                    // folder created here becomes a project target album right away.
                    taskRepository.addTargetAlbum(taskId, newFolderPath, newFolderName)
                    refreshTaskTargetAlbums(taskId)
                } else {
                    newlyAddedTargetFolders.update { it + (newFolderPath to newFolderName) }
                    sessionHiddenTargetFolders.update { it - newFolderPath }
                    // Fix 3: creating the folder again is an explicit "I want it here" signal.
                    preferencesRepository.unhideQuickBarFolder(newFolderPath)
                }
                folderUpdateEventBus.post(FolderUpdateEvent.FolderAdded(newFolderPath, newFolderName))

                if (addToFavorites) {
                    preferencesRepository.addTargetFavoriteFolder(newFolderPath)
                }
                if (alsoMove) {
                    moveToFolder(newFolderPath)
                }
                dismissAddTargetFolderDialog()
            }.onFailure { exception ->
                val errorMessage = context.getString(R.string.error_prefix, exception.message)
                _uiState.update { it.copy(toastMessage = errorMessage) }
            }
        }
    }

    private fun importTargetFolder(path: String, addToFavorites: Boolean, alsoMove: Boolean) {
        viewModelScope.launch {
            lastUsedTargetPath = path
            val name = mediaRepository.getFolderNames(setOf(path))[path] ?: path.substringAfterLast('/')
            val taskId = currentTaskId
            if (taskId > 0L) {
                taskRepository.addTargetAlbum(taskId, path, name)
                refreshTaskTargetAlbums(taskId)
            } else {
                newlyAddedTargetFolders.update { it + (path to name) }
                sessionHiddenTargetFolders.update { it - path }
                // Fix 3: importing the folder again clears the persisted "removed by hand" mark.
                preferencesRepository.unhideQuickBarFolder(path)
            }
            folderUpdateEventBus.post(FolderUpdateEvent.FolderAdded(path, name))

            if (addToFavorites) {
                preferencesRepository.addTargetFavoriteFolder(path)
            }
            if (alsoMove) {
                moveToFolder(path)
            }
            dismissAddTargetFolderDialog()
        }
    }

    fun showFolderMenu(path: String, pressOffset: DpOffset) {
        _uiState.update { it.copy(folderMenuState = FolderMenuState.Visible(path, pressOffset)) }
    }

    fun dismissFolderMenu() {
        _uiState.update { it.copy(folderMenuState = FolderMenuState.Hidden) }
    }

    fun showRenameDialog(path: String) {
        dismissFolderMenu()
        _uiState.update { it.copy(showRenameDialogForPath = path) }
    }

    fun dismissRenameDialog() {
        _uiState.update { it.copy(showRenameDialogForPath = null) }
    }

    fun renameTargetFolder(oldPath: String, newName: String) {
        viewModelScope.launch {
            fileOperationsHelper.renameFolder(oldPath, newName).onSuccess { newPath ->
                preferencesRepository.updateFolderPath(oldPath, newPath)
                val taskId = currentTaskId
                if (taskId > 0L) {
                    // Keep the project's target-album list and its queued PENDING_MOVE rows in
                    // step with the renamed folder in one transaction.
                    taskRepository.renameTargetAlbum(taskId, oldPath, newPath, newName)
                    refreshTaskTargetAlbums(taskId)
                }
                if (newlyAddedTargetFolders.value.containsKey(oldPath)) {
                    newlyAddedTargetFolders.update { (it - oldPath) + (newPath to newName) }
                }
                _uiState.update { currentState ->
                    val currentChanges = currentState.pendingChanges
                    val updatedChanges = currentChanges.map { change ->
                        if (change.action is SwiperAction.Move && change.action.targetFolderPath == oldPath) {
                            change.copy(action = SwiperAction.Move(change.item, newPath))
                        } else {
                            change
                        }
                    }
                    val summary = processSummaryLists(updatedChanges, currentState.folderIdToNameMap)
                    currentState.copy(
                        pendingChanges = updatedChanges,
                        toastMessage = context.getString(R.string.folder_renamed_success),
                        showRenameDialogForPath = null,
                        toDelete = summary.toDelete,
                        toKeep = summary.toKeep,
                        toConvert = summary.toConvert,
                        groupedMoves = summary.groupedMoves
                    )
                }
            }.onFailure { error ->
                val errorMessage = context.getString(R.string.error_prefix, error.message)
                _uiState.update { it.copy(
                    toastMessage = errorMessage,
                    showRenameDialogForPath = null
                )}
            }
        }
    }


    fun showMediaItemMenu(offset: DpOffset) {
        _uiState.update { it.copy(showMediaItemMenu = true, mediaItemMenuOffset = offset) }
    }

    fun dismissMediaItemMenu() {
        _uiState.update { it.copy(showMediaItemMenu = false) }
    }

    fun shareCurrentItem() {
        val currentItem = _uiState.value.currentItem ?: return
        dismissMediaItemMenu()

        val shareUri = requireShareableUri(currentItem) ?: return

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeTypeFor(currentItem, shareUri)
            putExtra(Intent.EXTRA_STREAM, shareUri)
            // The URI has to travel in clipData as well: some receivers read only that, and
            // FLAG_GRANT_READ_URI_PERMISSION alone then leaves them with a URI they cannot open.
            clipData = ClipData.newRawUri(currentItem.displayName, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            val chooser = Intent.createChooser(shareIntent, context.getString(R.string.share)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (e: Exception) {
            Log.e(logTag, "No activity accepted the share intent", e)
            Toast.makeText(context, context.getString(R.string.no_app_to_share), Toast.LENGTH_LONG).show()
        }
    }

    fun openCurrentItem() {
        val currentItem = _uiState.value.currentItem ?: return
        dismissMediaItemMenu()

        val viewUri = requireShareableUri(currentItem) ?: return

        val openIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(viewUri, mimeTypeFor(currentItem, viewUri))
            clipData = ClipData.newRawUri(currentItem.displayName, viewUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(openIntent)
        } catch (e: Exception) {
            Log.e(logTag, "No activity accepted the open intent", e)
            Toast.makeText(context, context.getString(R.string.no_app_to_open), Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Hands the photo in front of the user straight to *ACG Image Tracer*.
     *
     * Deliberately not a share-sheet flow: the receiving app is named by package, so a tap on the
     * "trace" button lands in the tracer without the user picking it from a list every time - the
     * whole point of the two-app contract. Everything that can fail is answered with a spoken
     * reason instead of a crash:
     *
     * - videos are refused before any URI work happens;
     * - a photo without a shareable URI says so;
     * - an uninstalled tracer says so, and the ordinary share entry keeps working untouched.
     *
     * Starting the intent from the *Activity* context (which the ViewModel holds as the
     * application context, so `FLAG_ACTIVITY_NEW_TASK` is required) is what keeps the return stack
     * sane: the tracer opens on top and `back` returns to the swiper where the user left it.
     */
    fun traceCurrentItem() {
        val currentItem = _uiState.value.currentItem ?: return
        dismissMediaItemMenu()

        if (!AcgTraceIntentContract.isTraceableImage(currentItem.isVideo, currentItem.mimeType)) {
            showToast(context.getString(R.string.trace_images_only))
            return
        }

        // requireShareableUri already showed the reason (or a URI that cannot be built) itself, so
        // there is nothing to add here and a second toast would only repeat the first one.
        val shareUri = requireShareableUri(currentItem) ?: return
        val plan = AcgTraceIntentContract.planTrace(
            displayName = currentItem.displayName,
            streamUri = shareUri.toString(),
            mimeType = mimeTypeFor(currentItem, shareUri),
            isVideo = currentItem.isVideo
        )
        val spec = (plan as? AcgTraceIntentContract.Plan.Ready)?.spec ?: return

        // The button is only drawn for a resolvable target, but the tracer can be uninstalled
        // between the render and the tap - and `setPackage` would then throw instead of explaining.
        if (AcgTraceIntentContract.failureFor(plan, AcgTraceTargetResolver.isTracerAvailable(context, spec))
            == AcgTraceIntentContract.Failure.TARGET_NOT_INSTALLED
        ) {
            showToast(context.getString(R.string.trace_app_not_installed))
            return
        }

        try {
            val intent = AcgTraceIntentFactory.buildSendIntent(spec).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(logTag, "Could not start the trace intent", e)
            showToast(context.getString(R.string.trace_app_not_installed))
        }
    }

    /**
     * The URI another app can actually resolve for [item], or `null` after explaining why not.
     *
     * MediaStore hands the app the *generic* `content://media/external/file/<id>` row, which
     * galleries such as MIUI / HyperOS Gallery cannot find in their own table - they silently open
     * some other picture instead. [MediaShareUriResolver] rewrites that into the concrete
     * `images/media` or `video/media` collection, and everything that is not a MediaStore row
     * (`file://`, a SAF document) goes through FileProvider so the receiver still gets a grantable
     * handle.
     */
    private fun requireShareableUri(item: MediaItem): Uri? {
        MediaShareUriResolver.resolveConcreteUri(item.uri.toString(), item.isVideo)?.let { concrete ->
            return Uri.parse(concrete)
        }

        val path = MediaShareUriResolver.localFilePath(item.uri.toString())
            ?: item.id.takeIf { it.startsWith("/") }
        if (path == null) {
            Log.e(logTag, "Cannot derive a shareable URI from ${item.uri}")
            Toast.makeText(context, context.getString(R.string.error_creating_uri), Toast.LENGTH_LONG).show()
            return null
        }
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", File(path))
        } catch (e: Exception) {
            Log.e(logTag, "Error creating content URI for $path", e)
            Toast.makeText(context, context.getString(R.string.error_creating_uri), Toast.LENGTH_LONG).show()
            null
        }
    }

    /** Declared type first, resolver second, the image or video wildcard last - never null. */
    private fun mimeTypeFor(item: MediaItem, uri: Uri): String {
        val resolved = try {
            context.contentResolver.getType(uri)
        } catch (e: Exception) {
            Log.w(logTag, "Could not resolve the MIME type of $uri", e)
            null
        }
        return MediaShareUriResolver.normalizeMimeType(item.mimeType, resolved, item.isVideo)
    }

    fun toggleTargetFavorite(folderPath: String) {
        viewModelScope.launch {
            if (folderPath in _uiState.value.targetFavorites) {
                // Unfavorite action
                preferencesRepository.removeTargetFavoriteFolder(folderPath)
                val shouldRemoveFromBar = preferencesRepository.unfavoriteRemovesFromBarFlow.first()
                if (shouldRemoveFromBar) {
                    sessionHiddenTargetFolders.update { it + folderPath }
                    newlyAddedTargetFolders.update { it - folderPath }
                } else {
                    val folderName = _uiState.value.folderIdToNameMap[folderPath]
                    if (folderName != null) {
                        newlyAddedTargetFolders.update { it + (folderPath to folderName) }
                    }
                }
            } else {
                // Favorite action
                sessionHiddenTargetFolders.update { it - folderPath }
                preferencesRepository.addTargetFavoriteFolder(folderPath)
            }
            dismissFolderMenu()
        }
    }

    /**
     * Removes a folder from the quick bar for good.
     *
     * Fix 3: the old code only touched the in-memory [sessionHiddenTargetFolders] set, which both
     * `onNavigateUp()` and `confirmExit()` reset - so the folder popped back the next time the task
     * was opened. The removal is now written to the preferences: a favourite is un-favourited and
     * the path is stored as hidden, which survives a restart and is undone as soon as the user adds
     * or re-favourites the folder again.
     */
    fun removeTargetFolder(folderPath: String) {
        val taskId = currentTaskId
        if (taskId > 0L) {
            // Task mode: remove from the project's target list (with the PENDING_MOVE guard
            // shared with the manager dialog) instead of only hiding a global quick-bar chip.
            dismissFolderMenu()
            targetAlbumManager.requestRemovePath(taskId, folderPath)
            return
        }
        viewModelScope.launch {
            sessionHiddenTargetFolders.update { it + folderPath }
            newlyAddedTargetFolders.update { it - folderPath }
            if (folderPath in _uiState.value.targetFavorites) {
                preferencesRepository.removeTargetFavoriteFolder(folderPath)
            }
            preferencesRepository.hideQuickBarFolder(folderPath)
            dismissFolderMenu()
        }
    }

    fun onNavigateUp() {
        // While browsing a finished task's photos, back first returns to the completion panel;
        // leaving the screen itself is then a second back.
        if (_uiState.value.isReviewingCompleted) {
            exitCompletedReview()
            return
        }
        logJitSummary()
        if (_uiState.value.pendingChanges.isNotEmpty()) {
            _uiState.update { it.copy(showConfirmExitDialog = true) }
        } else {
            sessionHiddenTargetFolders.value = emptySet()
            viewModelScope.launch {
                _navigationEvent.emit(NavigationEvent.NavigateUp)
            }
        }
    }

    fun confirmExit() {
        // Leaving with changes that were never applied to the files must not keep them marked as
        // done in the task, otherwise the photos would silently vanish from the queue.
        //
        // Plan A-1: "discard" now also has to *undo* the pending rows these swipes wrote. Before the
        // fix those rows said DELETE / MOVE and were indistinguishable from a real decision, so the
        // exit path looked correct while quietly keeping the photos out of the queue. They now say
        // PENDING_DELETE / PENDING_MOVE, and leaving them behind would bring the batch back on the
        // next launch - the opposite of what "discard" means.
        val unapplied = _uiState.value.pendingChanges.map { it.item.id }
        val wasPending = unapplied.isNotEmpty()
        viewModelScope.launch {
            logJitSummary()
            sessionHiddenTargetFolders.value = emptySet()
            _uiState.update { it.copy(showConfirmExitDialog = false) }
            if (wasPending) {
                // Re-queues the first photo that is still waiting *and* recomputes the counters from
                // what is really left, so the task status written here is the truthful `ACTIVE`
                // instead of a leftover `COMPLETED`. The pointer move is invisible: the screen is
                // navigating away and the anchor is re-derived on re-entry.
                discardAllPendingChanges(requeuePhotos = true)
            }
            _navigationEvent.emit(NavigationEvent.NavigateUp)
        }
    }

    fun cancelExit() {
        _uiState.update { it.copy(showConfirmExitDialog = false) }
    }

    fun cancelExitAndShowSummary() {
        _uiState.update { it.copy(showConfirmExitDialog = false, showSummarySheet = true) }
    }

    fun toggleFolderBarExpansion() {
        viewModelScope.launch {
            val isCurrentlyExpanded = _uiState.value.isFolderBarExpanded
            val newExpandedState = !isCurrentlyExpanded
            preferencesRepository.setBottomBarExpanded(newExpandedState)
            _uiState.update { it.copy(isFolderBarExpanded = newExpandedState) }
        }
    }

    fun setFolderBarExpanded(isExpanded: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setBottomBarExpanded(isExpanded)
            _uiState.update { it.copy(isFolderBarExpanded = isExpanded) }
        }
    }

    /**
     * Persists a new button arrangement after a long-press drag.
     *
     * Deliberately silent: the drag itself already gives haptic feedback on every slot it crosses,
     * and a toast per finished gesture covered the very buttons the user was arranging. Reset - a
     * discrete, one-off action - keeps its toast.
     */
    fun setActionBarLayout(config: ActionBarConfig) {
        viewModelScope.launch {
            preferencesRepository.setActionBarLayout(config)
        }
    }

    /** Restores the shipped button order, from the top bar menu or the settings screen. */
    fun resetActionBarLayout() {
        viewModelScope.launch {
            preferencesRepository.resetActionBarLayout()
            showToast(context.getString(R.string.action_bar_layout_reset_toast))
        }
    }

    fun showSummarySheet() { _uiState.update { it.copy(showSummarySheet = true) } }

    fun dismissSummarySheet() { _uiState.update { it.copy(showSummarySheet = false) } }

    fun revertLastChange() {
        // Reverting mutates the pending queue the apply pass is reading; during an apply the
        // settlement would race with the removal and could resurrect a photo the batch just
        // moved or deleted. Same guard as `revertChange`.
        if (!ApplyRunPolicy.canMutateQueue(_uiState.value.isApplyingChanges)) return
        val lastChange = _uiState.value.pendingChanges.maxByOrNull { it.timestamp }
        if (lastChange != null) {
            revertChange(lastChange)
        }
    }

    fun revertChange(changeToRevert: PendingChange) {
        // See [revertLastChange]: no queue mutation while an apply pass is in flight.
        if (!ApplyRunPolicy.canMutateQueue(_uiState.value.isApplyingChanges)) return
        clearTaskDecisions(listOf(changeToRevert.item.id))
        _uiState.update { currentState ->
            // Remove by media path, not by timestamp: two changes queued within the same
            // millisecond used to make this drop both rows (or the wrong one).
            val updatedPendingChanges = PendingChangePolicy.removeByPath(
                currentState.pendingChanges,
                changeToRevert.item.id,
                PendingChange::itemPath
            )
            val summary = processSummaryLists(updatedPendingChanges, currentState.folderIdToNameMap)

            val originalItemToRestoreId = changeToRevert.item.id
            val restoredItemIndex = currentState.allMediaItems.indexOfFirst { it.id == originalItemToRestoreId }
            val currentSwiperIndex = currentState.currentIndex
            val shouldKeepSheetOpen = currentState.showSummarySheet && updatedPendingChanges.isNotEmpty()

            val updatedStatuses = computeItemStatusByPath(
                pendingChanges = updatedPendingChanges,
                skippedPaths = currentState.sessionSkippedMediaIds,
                folderIdToNameMap = currentState.folderIdToNameMap
            )
            val activeSpec = if (currentState.isFilteredViewActive) currentState.activeFilterSpec else null
            val updatedFilteredIndices = if (activeSpec != null) {
                QueueFilteredViewPolicy.matchingIndices(
                    queue = currentState.allMediaItems,
                    spec = activeSpec,
                    statusByPath = updatedStatuses,
                    newExternalPaths = currentState.newExternalPaths
                )
            } else {
                emptyList()
            }

            var finalState = currentState.copy(
                pendingChanges = updatedPendingChanges,
                itemStatusByPath = updatedStatuses,
                filteredIndices = updatedFilteredIndices,
                showSummarySheet = shouldKeepSheetOpen,
                toDelete = summary.toDelete,
                toKeep = summary.toKeep,
                toConvert = summary.toConvert,
                groupedMoves = summary.groupedMoves
            )

            // Case 1: The reverted item is the one currently being displayed (or was, if sorting is complete).
            if (currentState.isSortingComplete || currentState.currentItem?.id == originalItemToRestoreId) {
                val isScreenshotRevert = changeToRevert.action is SwiperAction.Screenshot
                if (isScreenshotRevert) {
                    finalState = finalState.copy(isCurrentItemPendingConversion = false)
                }
            }

            // Case 2: The reverted item is a previous item in the swiper list (or back inside filtered view).
            if (activeSpec != null) {
                if (restoredItemIndex != -1 &&
                    restoredItemIndex in updatedFilteredIndices &&
                    (restoredItemIndex < currentSwiperIndex || currentState.isFilteredViewExhausted || currentState.currentItem == null)
                ) {
                    finalState = finalState.copy(
                        currentItem = finalState.allMediaItems[restoredItemIndex],
                        currentIndex = restoredItemIndex,
                        isFilteredViewExhausted = false,
                        isSortingComplete = false,
                        error = null,
                        videoPlaybackPosition = 0L,
                        isVideoMuted = true,
                        isCurrentItemPendingConversion = false
                    )
                }
            } else if (restoredItemIndex != -1 && (restoredItemIndex < currentSwiperIndex || currentState.isSortingComplete)) {
                finalState = finalState.copy(
                    currentItem = finalState.allMediaItems[restoredItemIndex],
                    currentIndex = restoredItemIndex,
                    isSortingComplete = false,
                    error = null,
                    videoPlaybackPosition = 0L,
                    isVideoMuted = true,
                    isCurrentItemPendingConversion = false
                )
            }
            finalState.withDerivedConversionFlag()
        }
        // Fix 2: undoing a decision lowers the counter, so the list must be told immediately.
        persistTaskProgress()
        refreshQueueItemStatuses()
    }


    /**
     * "Discard all pending changes" from the summary sheet.
     *
     * Plan A-1: this is now the same operation as the recovery banner's "Discard" and the exit
     * dialog's confirm - one implementation, so the database cannot be left holding a `PENDING_*`
     * row that the in-memory batch already forgot. The photos go back to the queue and the task's
     * counters / status are recomputed from what is really left, which is what pulls a wrongly
     * `COMPLETED` task back to `ACTIVE`.
     */
    fun resetPendingChanges() {
        val skippedToClear = _uiState.value.sessionSkippedMediaIds
        _uiState.update { it.copy(sessionSkippedMediaIds = emptySet()) }
        sessionConvertedImages.clear()
        // Clears pending changes AND persisted SKIP rows so skipped photos don't resurrect on reopen.
        viewModelScope.launch {
            if (currentTaskId > 0L) {
                withContext(NonCancellable) {
                    withTaskStateLock {
                        taskRepository.clearStatesWithDecisions(currentTaskId, listOf(MediaDecision.SKIP))
                        if (skippedToClear.isNotEmpty()) {
                            taskRepository.clearStates(currentTaskId, skippedToClear)
                        }
                    }
                }
            }
            discardAllPendingChanges(requeuePhotos = true)
        }
    }

    // ----- Plan A-1: the recovery banner's two actions -----

    /**
     * "Review & apply" on the recovery strip: hide the strip and open the summary sheet.
     *
     * Deliberately not a direct apply. The batch came back from the database, so the user gets to
     * see exactly what is about to happen - including which photos move where - before any file is
     * touched. This is the same confirmation the swipe flow already requires.
     */
    fun reviewRecoveredChanges() {
        _uiState.update { currentState ->
            currentState.copy(
                showRecoveryBanner = false,
                showSummarySheet = currentState.pendingChanges.isNotEmpty()
            )
        }
    }

    /** "Discard" on the recovery strip: drop the restored batch and go back to swiping. */
    fun discardRecoveredChanges() {
        viewModelScope.launch { discardAllPendingChanges(requeuePhotos = true) }
    }

    /** The strip's close button: hides it without touching the batch (it is still in the sheet). */
    fun dismissRecoveryBanner() {
        _uiState.update { it.copy(showRecoveryBanner = false) }
    }

    fun reviewSkippedItems() {
        // The skip marker is persisted too, so it has to go when the review starts; otherwise the
        // photos would be filtered out again the next time this task is opened.
        clearTaskDecisions(_uiState.value.sessionSkippedMediaIds)
        _uiState.update { currentState ->
            if (currentState.sessionSkippedMediaIds.isEmpty()) return@update currentState

            val firstSkippedIndex = currentState.allMediaItems.indexOfFirst { it.id in currentState.sessionSkippedMediaIds }

            if (firstSkippedIndex != -1) {
                currentState.copy(
                    currentItem = currentState.allMediaItems[firstSkippedIndex],
                    currentIndex = firstSkippedIndex,
                    isSortingComplete = false,
                    isReviewingCompleted = false,
                    isFilteredViewActive = false,
                    activeFilterSpec = null,
                    isFilteredViewExhausted = false,
                    filteredIndices = emptyList(),
                    sessionSkippedMediaIds = emptySet(),
                    videoPlaybackPosition = 0L,
                    videoPlaybackSpeed = _defaultVideoSpeed,
                    isVideoMuted = true,
                    isCurrentItemPendingConversion = false
                )
            } else {
                currentState // Should not happen if button is visible, but safe fallback
            }
        }
        refreshQueueItemStatuses()
    }

    fun resetProcessedMedia() {
        viewModelScope.launch {
            preferencesRepository.clearProcessedMediaPaths()
            preferencesRepository.clearPermanentlySortedFolders()
            sessionProcessedMediaIds.clear()
            appRemovedPaths.clear()
            _uiState.update { it.copy(
                toastMessage = context.getString(R.string.sorted_media_reset_toast),
                sessionSkippedMediaIds = emptySet()
            ) }
            reloadTask()
        }
    }

    fun toggleSummaryViewMode() {
        viewModelScope.launch {
            val nextMode = when (_uiState.value.summaryViewMode) {
                SummaryViewMode.LIST -> SummaryViewMode.GRID
                SummaryViewMode.GRID -> SummaryViewMode.COMPACT
                SummaryViewMode.COMPACT -> SummaryViewMode.LIST
            }
            preferencesRepository.setSummaryViewMode(nextMode)
        }
    }

    fun toastMessageShown() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun saveVideoPlaybackPosition(position: Long) {
        if (position > 0) {
            _uiState.update { it.copy(videoPlaybackPosition = position) }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        _uiState.update { it.copy(videoPlaybackSpeed = speed) }
    }

    fun toggleMute(hasAudio: Boolean) {
        if (_uiState.value.currentItem?.isVideo != true) return

        val currentlyMuted = _uiState.value.isVideoMuted
        if (currentlyMuted) {
            if (hasAudio) {
                _uiState.update { it.copy(isVideoMuted = false) }
            } else {
                _uiState.update { it.copy(toastMessage = context.getString(R.string.video_no_audio_toast)) }
            }
        } else {
            _uiState.update { it.copy(isVideoMuted = true) }
        }
    }

    private fun prewarmNextImages() {
        prewarmJob?.cancel()
        prewarmJob = viewModelScope.launch {
            val state = _uiState.value
            if (state.allMediaItems.isEmpty() || state.isSortingComplete || state.isFilteredViewExhausted) return@launch

            val nextItems = if (state.isFilteredViewActive) {
                val pos = state.filteredIndices.indexOf(state.currentIndex)
                if (pos == -1) emptyList() else {
                    state.filteredIndices
                        .drop(pos + 1)
                        .mapNotNull { state.allMediaItems.getOrNull(it) }
                        .filterNot { it.isVideo }
                        .take(3)
                }
            } else {
                val allProcessedIds = taskDecidedPaths +
                    sessionProcessedMediaIds +
                    legacyProcessedIds +
                    state.pendingChanges.map { it.item.id }.toSet() +
                    state.sessionSkippedMediaIds

                state.allMediaItems
                    .drop(state.currentIndex + 1)
                    .filterNot { it.id in allProcessedIds || it.isVideo }
                    .take(3)
            }

            if (nextItems.isNotEmpty()) {
                val metrics = context.resources.displayMetrics
                val targetW = metrics.widthPixels.coerceAtLeast(1)
                val targetH = metrics.heightPixels.coerceAtLeast(1)
                nextItems.forEach { item ->
                    val request = ImageRequest.Builder(context)
                        .data(item.uri)
                        .size(targetW, targetH)
                        .precision(coil.size.Precision.INEXACT)
                        .build()
                    imageLoader.enqueue(request)
                }
            }
        }
    }
}

@Parcelize
sealed class SwiperAction : Parcelable {
    @Parcelize
    data class Keep(val item: MediaItem) : SwiperAction()
    @Parcelize
    data class Delete(val item: MediaItem) : SwiperAction()
    @Parcelize
    data class Move(val item: MediaItem, val targetFolderPath: String) : SwiperAction()
    @Parcelize
    data class Screenshot(val item: MediaItem, val timestampMicros: Long = -1L) : SwiperAction()
    @Parcelize
    data class ScreenshotAndDelete(val item: MediaItem, val timestampMicros: Long = -1L) : SwiperAction()
}
