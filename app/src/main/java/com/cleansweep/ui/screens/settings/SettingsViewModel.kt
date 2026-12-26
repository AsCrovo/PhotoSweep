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

package com.cleansweep.ui.screens.settings

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cleansweep.R
import com.cleansweep.data.repository.AddFolderFocusTarget
import com.cleansweep.data.repository.AppLocale
import com.cleansweep.data.repository.DeleteMode
import com.cleansweep.data.repository.ExternalNewMediaStrategy
import com.cleansweep.data.repository.FolderBarLayout
import com.cleansweep.data.repository.FolderNameLayout
import com.cleansweep.data.repository.FolderSelectionMode
import com.cleansweep.data.repository.MoveMode
import com.cleansweep.data.repository.PreferencesRepository
import com.cleansweep.data.repository.SwipeDownAction
import com.cleansweep.data.repository.SwipeSensitivity
import com.cleansweep.data.repository.MoveHistoryRepository
import com.cleansweep.data.repository.TrashRepository
import com.cleansweep.data.repository.UnselectScanScope
import com.cleansweep.domain.bus.AppLifecycleEventBus
import com.cleansweep.domain.bus.FolderUpdateEvent
import com.cleansweep.domain.bus.FolderUpdateEventBus
import com.cleansweep.domain.media.MediaIndexingSnapshot
import com.cleansweep.domain.media.MediaIndexingStatusCache
import com.cleansweep.domain.mover.DeleteModeCodec
import com.cleansweep.domain.mover.MoveModeCodec
import com.cleansweep.domain.repository.MediaRepository
import com.cleansweep.util.HiddenFileFilter
import com.cleansweep.ui.components.FolderSearchManager
import com.cleansweep.ui.theme.AppTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import javax.inject.Inject

data class DetailedIndexingStatus(
    val indexed: Int,
    val total: Int,
    val unindexedUserFiles: Int,
    val unindexedHiddenFiles: Int
)

data class SettingsUiState(
    val toastMessage: String? = null,
    val showDefaultPathSearchDialog: Boolean = false,
    val showForgetMediaSearchDialog: Boolean = false,
    val showAccentColorDialog: Boolean = false,
    val showResetDialogsConfirmation: Boolean = false,
    val showResetHistoryConfirmation: Boolean = false,
    val dontAskAgainResetHistory: Boolean = false,
    val showResetSourceFavoritesConfirmation: Boolean = false,
    val dontAskAgainResetSourceFavorites: Boolean = false,
    val showResetTargetFavoritesConfirmation: Boolean = false,
    val dontAskAgainResetTargetFavorites: Boolean = false,
    val missingImportedFolders: List<String>? = null,
    val showConfirmForgetFolderDialog: Boolean = false,
    val folderToForget: String? = null,
    val dontAskAgainForgetFolder: Boolean = false,
    val indexingStatus: DetailedIndexingStatus? = null,
    /** When [indexingStatus] was measured, so the UI can say how old the cached value is. */
    val indexingStatusCheckedAt: Long? = null,
    val isIndexingStatusLoading: Boolean = false, // To show spinner for quick refresh
    val isIndexing: Boolean = false, // For the long-running full scan
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val unindexedFilePaths: List<String> = emptyList()
)

@OptIn(FlowPreview::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val mediaRepository: MediaRepository,
    private val trashRepository: TrashRepository,
    private val moveHistoryRepository: MoveHistoryRepository,
    private val appLifecycleEventBus: AppLifecycleEventBus,
    private val folderUpdateEventBus: FolderUpdateEventBus,
    private val indexingStatusCache: MediaIndexingStatusCache,
    val folderSearchManager: FolderSearchManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    val debouncedSearchQuery: StateFlow<String> = _uiState
        .map { it.searchQuery }
        .debounce(200L)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val currentTheme: StateFlow<AppTheme> = preferencesRepository.themeFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = AppTheme.SYSTEM
        )

    val currentLocale: StateFlow<AppLocale> = preferencesRepository.appLocaleFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = AppLocale.SYSTEM
        )

    val useDynamicColors: StateFlow<Boolean> = preferencesRepository.useDynamicColorsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )

    val accentColorKey: StateFlow<String> = preferencesRepository.accentColorKeyFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = "DEFAULT_BLUE"
        )

    val compactFolderView: StateFlow<Boolean> = preferencesRepository.compactFolderViewFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val hideFilename: StateFlow<Boolean> = preferencesRepository.hideFilenameFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val invertSwipe: StateFlow<Boolean> = preferencesRepository.invertSwipeFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val fullScreenSwipe: StateFlow<Boolean> = preferencesRepository.fullScreenSwipeFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val folderSelectionMode: StateFlow<FolderSelectionMode> =
        preferencesRepository.folderSelectionModeFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = FolderSelectionMode.REMEMBER
            )

    val rememberProcessedMedia: StateFlow<Boolean> =
        preferencesRepository.rememberProcessedMediaFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = true
            )

    val unfavoriteRemovesFromBar: StateFlow<Boolean> =
        preferencesRepository.unfavoriteRemovesFromBarFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = true
            )

    val hideSkipButton: StateFlow<Boolean> =
        preferencesRepository.hideSkipButtonFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = true
            )

    /** Fix 9: skip gestures become keeps, and the skip button disappears from the bar. */
    val mergeKeepAndSkip: StateFlow<Boolean> =
        preferencesRepository.mergeKeepAndSkipFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = false
            )

    val defaultAlbumCreationPath: StateFlow<String> =
        preferencesRepository.defaultAlbumCreationPathFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val showFavoritesInSetup: StateFlow<Boolean> =
        preferencesRepository.showFavoritesFirstInSetupFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = true
            )

    val searchAutofocusEnabled: StateFlow<Boolean> =
        preferencesRepository.searchAutofocusEnabledFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = false
            )

    val skipPartialExpansion: StateFlow<Boolean> =
        preferencesRepository.skipPartialExpansionFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = true
            )

    val useFullScreenSummarySheet: StateFlow<Boolean> =
        preferencesRepository.useFullScreenSummarySheetFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = false
            )

    val folderBarLayout: StateFlow<FolderBarLayout> =
        preferencesRepository.folderBarLayoutFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = FolderBarLayout.HORIZONTAL
            )

    val folderNameLayout: StateFlow<FolderNameLayout> =
        preferencesRepository.folderNameLayoutFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = FolderNameLayout.ABOVE
            )

    val useLegacyFolderIcons: StateFlow<Boolean> =
        preferencesRepository.useLegacyFolderIconsFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = false
            )

    val addFolderFocusTarget: StateFlow<AddFolderFocusTarget> =
        preferencesRepository.addFolderFocusTargetFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = AddFolderFocusTarget.SEARCH_PATH
            )

    val swipeSensitivity: StateFlow<SwipeSensitivity> =
        preferencesRepository.swipeSensitivityFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = SwipeSensitivity.MEDIUM
            )

    val swipeDownAction: StateFlow<SwipeDownAction> =
        preferencesRepository.swipeDownActionFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = SwipeDownAction.NONE
            )

    val externalNewMediaStrategy: StateFlow<ExternalNewMediaStrategy> =
        preferencesRepository.externalNewMediaStrategyFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = ExternalNewMediaStrategy.PROMPT_MANUAL
            )

    val addFavoriteToTargetByDefault: StateFlow<Boolean> =
        preferencesRepository.addFavoriteToTargetByDefaultFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = true
            )

    /**
     * Where swiped-away photos go: the app bin, the Android bin, or straight to the void.
     *
     * The initial value comes from [DeleteModeCodec] so the picker cannot advertise a different
     * default than the repository actually uses (it used to hard-code `APP_TRASH`, which is the
     * cloud-unsafe mode).
     */
    val deleteMode: StateFlow<DeleteMode> =
        preferencesRepository.deleteModeFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = DeleteModeCodec.decode(null, Build.VERSION.SDK_INT)
            )

    /**
     * How a move reaches the disk (plan C-1).
     *
     * Defaults to [MoveModeCodec.defaultMode] so the switch shows the value a fresh install actually
     * uses, rather than a second hard-coded default that could drift from the repository's.
     */
    val moveMode: StateFlow<MoveMode> =
        preferencesRepository.moveModeFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = MoveModeCodec.defaultMode
            )

    /** Number of photos waiting in the app recycle bin; drives the settings entry subtitle. */
    val trashCount: StateFlow<Int> = trashRepository.trashCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Total count of recorded moves in move_history. */
    val moveHistoryTotalCount: StateFlow<Int> = moveHistoryRepository.totalCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Count of moves in move_history that have not been reverted yet. */
    val moveHistoryActiveCount: StateFlow<Int> = moveHistoryRepository.activeCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val hintOnExistingFolderName: StateFlow<Boolean> =
        preferencesRepository.hintOnExistingFolderNameFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = true
            )

    val defaultVideoSpeed: StateFlow<Float> =
        preferencesRepository.defaultVideoSpeedFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 1.0f
            )

    val screenshotDeletesVideo: StateFlow<Boolean> =
        preferencesRepository.screenshotDeletesVideoFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = false
            )

    val screenshotJpegQuality: StateFlow<String> =
        preferencesRepository.screenshotJpegQualityFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = "90"
            )

    val showConfirmDangerousOperations: StateFlow<Boolean> =
        preferencesRepository.showConfirmDangerousOperationsFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = true
            )

    val showConfirmGeneralOperations: StateFlow<Boolean> =
        preferencesRepository.showConfirmGeneralOperationsFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = true
            )

    fun setShowConfirmDangerousOperations(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setShowConfirmDangerousOperations(enabled)
        }
    }

    fun setShowConfirmGeneralOperations(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setShowConfirmGeneralOperations(enabled)
        }
    }

    val unselectAllInSearchScope: StateFlow<UnselectScanScope> =
        preferencesRepository.unselectAllInSearchScopeFlow
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = UnselectScanScope.GLOBAL
            )


    val standardAlbumDirectories: List<Pair<String, String>> = listOf(
        "Pictures" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath,
        "DCIM" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM).absolutePath,
        "Movies" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES).absolutePath
    )

    val appVersion: String by lazy {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.versionName ?: "N/A"
        } catch (e: Exception) {
            "N/A"
        }
    }

    init {
        observeAppLifecycle()
    }

    private fun observeAppLifecycle() {
        viewModelScope.launch {
            appLifecycleEventBus.appResumeEvent.collect {
                if (_uiState.value.showDefaultPathSearchDialog || _uiState.value.showForgetMediaSearchDialog) {
                    dismissFolderSearchDialog()
                    showToast(context.getString(R.string.folder_list_refreshed_toast))
                }
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleSearch() {
        _uiState.update {
            val isNowActive = !it.isSearchActive
            it.copy(
                isSearchActive = isNowActive,
                searchQuery = if (!isNowActive) "" else it.searchQuery // Clear query on close
            )
        }
    }

    fun exportTargetFavorites(uri: Uri) {
        viewModelScope.launch {
            try {
                val favorites = preferencesRepository.targetFavoriteFoldersFlow.first()
                if (favorites.isEmpty()) {
                    showToast(context.getString(R.string.no_target_favs_export))
                    return@launch
                }

                val existenceMap = mediaRepository.getFolderExistence(favorites)
                val existingFavorites = favorites.filter { existenceMap[it] == true }
                val skippedCount = favorites.size - existingFavorites.size

                if (existingFavorites.isEmpty()) {
                    showToast(context.getString(R.string.no_existing_favs_export))
                    return@launch
                }

                val jsonArray = JSONArray(existingFavorites)
                val jsonString = jsonArray.toString(2)

                context.contentResolver.openFileDescriptor(uri, "w")?.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).use { fileOutputStream ->
                        fileOutputStream.write(jsonString.toByteArray())
                    }
                }

                val baseMessage = context.resources.getQuantityString(
                    R.plurals.exported_favs_toast,
                    existingFavorites.size,
                    existingFavorites.size
                )
                val toastMessage = if (skippedCount > 0) {
                    baseMessage + context.resources.getQuantityString(
                        R.plurals.exported_favs_skipped_suffix,
                        skippedCount,
                        skippedCount
                    )
                } else {
                    baseMessage
                }
                showToast(toastMessage)

            } catch (e: Exception) {
                showToast(context.getString(R.string.error_prefix, e.message))
            }
        }
    }

    fun importTargetFavorites(uri: Uri) {
        viewModelScope.launch {
            try {
                val jsonString = context.contentResolver.openInputStream(uri)?.use {
                    BufferedReader(InputStreamReader(it)).readText()
                } ?: throw Exception("Could not read file.")

                val jsonArray = JSONArray(jsonString)
                val importedPaths = (0 until jsonArray.length())
                    .map { jsonArray.optString(it) }
                    .filter { !it.isNullOrBlank() }
                    .toSet()

                if (importedPaths.isEmpty()) {
                    showToast(context.getString(R.string.import_no_paths_found))
                    return@launch
                }

                val existenceMap = mediaRepository.getFolderExistence(importedPaths)
                val existingPaths = importedPaths.filter { existenceMap[it] == true }.toSet()
                val missingPaths = importedPaths.filter { existenceMap[it] == false }

                if (existingPaths.isNotEmpty()) {
                    preferencesRepository.addTargetFavoriteFolders(existingPaths)
                }

                if (missingPaths.isNotEmpty()) {
                    _uiState.update { it.copy(missingImportedFolders = missingPaths) }
                    showToast(context.resources.getQuantityString(
                        R.plurals.imported_favs_missing,
                        existingPaths.size,
                        existingPaths.size
                    ))
                } else {
                    showToast(context.resources.getQuantityString(
                        R.plurals.imported_favs_success,
                        existingPaths.size,
                        existingPaths.size
                    ))
                }

            } catch (e: JSONException) {
                showToast(context.getString(R.string.import_invalid_format))
            } catch (e: Exception) {
                showToast(context.getString(R.string.error_prefix, e.message))
            }
        }
    }

    fun createAndImportMissingFolders() {
        viewModelScope.launch {
            val missingFolders = _uiState.value.missingImportedFolders ?: return@launch
            val createdFolders = mutableSetOf<String>()

            missingFolders.forEach { path ->
                val parent = File(path).parent
                val name = File(path).name
                if (parent != null && name.isNotBlank()) {
                    mediaRepository.createNewFolder(name, parent).onSuccess {
                        createdFolders.add(it)
                    }
                }
            }

            if (createdFolders.isNotEmpty()) {
                preferencesRepository.addTargetFavoriteFolders(createdFolders)
                showToast(context.resources.getQuantityString(
                    R.plurals.created_missing_folders_toast,
                    createdFolders.size,
                    createdFolders.size
                ))
            } else {
                showToast(context.getString(R.string.could_not_create_folders))
            }
            dismissMissingFoldersDialog()
        }
    }

    fun dismissMissingFoldersDialog() {
        _uiState.update { it.copy(missingImportedFolders = null) }
    }


    fun setTheme(theme: AppTheme) {
        viewModelScope.launch {
            preferencesRepository.setTheme(theme)
        }
    }

    fun setAppLocale(locale: AppLocale) {
        viewModelScope.launch {
            preferencesRepository.setAppLocale(locale)
        }
    }

    fun setUseDynamicColors(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUseDynamicColors(enabled)
        }
    }

    fun setAccentColor(key: String) {
        viewModelScope.launch {
            preferencesRepository.setAccentColorKey(key)
            dismissAccentColorDialog()
        }
    }

    fun showAccentColorDialog() {
        _uiState.update { it.copy(showAccentColorDialog = true) }
    }

    fun dismissAccentColorDialog() {
        _uiState.update { it.copy(showAccentColorDialog = false) }
    }

    fun resetOnboarding() {
        viewModelScope.launch {
            preferencesRepository.resetOnboarding()
            showToast(context.getString(R.string.onboarding_replay_toast))
        }
    }

    fun setCompactFolderView(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setCompactFolderView(enabled)
        }
    }

    fun setHideFilename(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHideFilename(enabled)
        }
    }

    fun setInvertSwipe(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setInvertSwipe(enabled)
        }
    }

    fun setFullScreenSwipe(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setFullScreenSwipe(enabled)
        }
    }

    fun setFolderSelectionMode(mode: FolderSelectionMode) {
        viewModelScope.launch {
            preferencesRepository.setFolderSelectionMode(mode)
        }
    }

    fun setRememberProcessedMedia(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setRememberProcessedMedia(enabled)
        }
    }

    fun setUnfavoriteRemovesFromBar(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUnfavoriteRemovesFromBar(enabled)
        }
    }

    fun setHideSkipButton(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHideSkipButton(enabled)
        }
    }

    /**
     * Fix 9 / v1.2.2: merges "keep" and "skip" into one decision.
     *
     * Turning merged mode on must **not** write the standalone hide flag: while merged,
     * [com.cleansweep.domain.swiper.SkipMergePolicy.isSkipButtonVisible] already returns `false`, so
     * the button disappears on its own. The old code persisted `hideSkipButton = true`, which stuck
     * after merged mode was switched back off and made the skip button vanish for good.
     *
     * Turning it off writes `hideSkipButton = false`, which also heals an install whose flag an
     * older build had set: the user asked to merge, never to hide the button permanently.
     */
    fun setMergeKeepAndSkip(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setMergeKeepAndSkip(enabled)
            com.cleansweep.domain.swiper.SkipMergePolicy
                .hideSkipButtonWriteOnToggle(enabled)
                ?.let { hideSkipButton ->
                    preferencesRepository.setHideSkipButton(hideSkipButton)
                }
        }
    }

    fun setShowFavoritesInSetup(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setShowFavoritesFirstInSetup(enabled)
        }
    }

    fun setSearchAutofocusEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSearchAutofocusEnabled(enabled)
        }
    }

    fun onSkipPartialExpansionChanged(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setSkipPartialExpansion(enabled)
        }
    }

    fun onUseFullScreenSummarySheetChanged(useFullScreen: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUseFullScreenSummarySheet(useFullScreen)
        }
    }

    fun setFolderBarLayout(layout: FolderBarLayout) {
        viewModelScope.launch {
            preferencesRepository.setFolderBarLayout(layout)
        }
    }

    /** Puts the swiper's bottom action bar back into the shipped order. */
    fun resetActionBarLayout() {
        viewModelScope.launch {
            preferencesRepository.resetActionBarLayout()
            showToast(context.getString(R.string.action_bar_layout_reset_toast))
        }
    }

    fun setFolderNameLayout(layout: FolderNameLayout) {
        viewModelScope.launch {
            preferencesRepository.setFolderNameLayout(layout)
        }
    }

    fun setUseLegacyFolderIcons(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUseLegacyFolderIcons(enabled)
        }
    }

    fun setAddFolderFocusTarget(target: AddFolderFocusTarget) {
        viewModelScope.launch {
            preferencesRepository.setAddFolderFocusTarget(target)
        }
    }

    fun setSwipeSensitivity(sensitivity: SwipeSensitivity) {
        viewModelScope.launch {
            preferencesRepository.setSwipeSensitivity(sensitivity)
        }
    }

    fun setSwipeDownAction(action: SwipeDownAction) {
        viewModelScope.launch {
            preferencesRepository.setSwipeDownAction(action)
        }
    }

    fun setExternalNewMediaStrategy(strategy: ExternalNewMediaStrategy) {
        viewModelScope.launch {
            preferencesRepository.setExternalNewMediaStrategy(strategy)
        }
    }

    fun setDeleteMode(mode: DeleteMode) {
        viewModelScope.launch {
            preferencesRepository.setDeleteMode(mode)
        }
    }

    /** Plan C-1: switches between the cloud-safe atomic move and the silent file-level move. */
    fun setMoveMode(mode: MoveMode) {
        viewModelScope.launch {
            preferencesRepository.setMoveMode(mode)
        }
    }

    fun setAddFavoriteToTargetByDefault(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAddFavoriteToTargetByDefault(enabled)
        }
    }

    fun setHintOnExistingFolderName(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHintOnExistingFolderName(enabled)
        }
    }

    fun setDefaultVideoSpeed(speed: Float) {
        viewModelScope.launch {
            preferencesRepository.setDefaultVideoSpeed(speed)
        }
    }

    fun setScreenshotDeletesVideo(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setScreenshotDeletesVideo(enabled)
        }
    }

    fun setScreenshotJpegQuality(quality: String) {
        viewModelScope.launch {
            preferencesRepository.setScreenshotJpegQuality(quality)
        }
    }

    fun resetProcessedMediaIds() {
        viewModelScope.launch {
            if (preferencesRepository.processedMediaPathsFlow.first().isEmpty()) {
                showToast(context.getString(R.string.no_history_to_reset))
                return@launch
            }
            val shouldShowDialog = preferencesRepository.showConfirmDangerousOperationsFlow.first()
            if (shouldShowDialog) {
                _uiState.update { it.copy(showResetHistoryConfirmation = true) }
            } else {
                performResetProcessedMediaIds()
            }
        }
    }

    fun confirmResetDialogWarnings() {
        viewModelScope.launch {
            preferencesRepository.resetDialogConfirmations()
            showToast(context.getString(R.string.all_dialog_warnings_reset))
            _uiState.update { it.copy(showResetDialogsConfirmation = false) }
        }
    }

    fun confirmResetHistory() {
        viewModelScope.launch {
            if (_uiState.value.dontAskAgainResetHistory) {
                preferencesRepository.setShowConfirmDangerousOperations(false)
            }
            performResetProcessedMediaIds()
        }
    }

    private fun performResetProcessedMediaIds() {
        viewModelScope.launch {
            preferencesRepository.clearProcessedMediaPaths()
            preferencesRepository.clearPermanentlySortedFolders()
            folderUpdateEventBus.post(FolderUpdateEvent.FullRefreshRequired)
            showToast(context.getString(R.string.sorted_history_reset_success))
            _uiState.update { it.copy(showResetHistoryConfirmation = false, dontAskAgainResetHistory = false) }
        }
    }

    fun forgetSortedMediaInFolder(folderPath: String) {
        viewModelScope.launch {
            val shouldShowDialog = preferencesRepository.showConfirmGeneralOperationsFlow.first()
            if (shouldShowDialog) {
                _uiState.update {
                    it.copy(
                        showConfirmForgetFolderDialog = true,
                        folderToForget = folderPath
                    )
                }
            } else {
                performForgetSortedMediaInFolder(folderPath)
            }
            // Dismiss the search dialog regardless
            dismissFolderSearchDialog()
        }
    }

    fun confirmForgetSortedMediaInFolder() {
        viewModelScope.launch {
            val folderPath = _uiState.value.folderToForget ?: return@launch
            if (_uiState.value.dontAskAgainForgetFolder) {
                preferencesRepository.setShowConfirmGeneralOperations(false)
            }
            performForgetSortedMediaInFolder(folderPath)
        }
    }

    private fun performForgetSortedMediaInFolder(folderPath: String) {
        viewModelScope.launch {
            preferencesRepository.removeProcessedMediaPathsInFolder(folderPath)
            preferencesRepository.removePermanentlySortedFolder(folderPath)
            folderUpdateEventBus.post(FolderUpdateEvent.FullRefreshRequired)
            showToast(context.getString(R.string.folder_history_forgotten, File(folderPath).name))
            _uiState.update {
                it.copy(
                    showConfirmForgetFolderDialog = false,
                    folderToForget = null,
                    dontAskAgainForgetFolder = false
                )
            }
        }
    }

    fun clearSourceFavorites() {
        viewModelScope.launch {
            val favorites = preferencesRepository.sourceFavoriteFoldersFlow.first()
            if (favorites.isEmpty()) {
                showToast(context.getString(R.string.no_source_favs_to_reset))
                return@launch
            }

            val shouldShowDialog = preferencesRepository.showConfirmGeneralOperationsFlow.first()
            if (shouldShowDialog) {
                _uiState.update { it.copy(showResetSourceFavoritesConfirmation = true) }
            } else {
                performClearSourceFavorites()
            }
        }
    }

    fun confirmClearSourceFavorites() {
        viewModelScope.launch {
            if (_uiState.value.dontAskAgainResetSourceFavorites) {
                preferencesRepository.setShowConfirmGeneralOperations(false)
            }
            performClearSourceFavorites()
        }
    }

    private fun performClearSourceFavorites() {
        viewModelScope.launch {
            preferencesRepository.clearAllSourceFavorites()
            showToast(context.getString(R.string.source_favs_cleared))
            _uiState.update { it.copy(showResetSourceFavoritesConfirmation = false, dontAskAgainResetSourceFavorites = false) }
        }
    }

    fun clearTargetFavorites() {
        viewModelScope.launch {
            val favorites = preferencesRepository.targetFavoriteFoldersFlow.first()
            if (favorites.isEmpty()) {
                showToast(context.getString(R.string.no_target_favs_to_reset))
                return@launch
            }

            val shouldShowDialog = preferencesRepository.showConfirmGeneralOperationsFlow.first()
            if (shouldShowDialog) {
                _uiState.update { it.copy(showResetTargetFavoritesConfirmation = true) }
            } else {
                performClearTargetFavorites()
            }
        }
    }

    fun confirmClearTargetFavorites() {
        viewModelScope.launch {
            if (_uiState.value.dontAskAgainResetTargetFavorites) {
                preferencesRepository.setShowConfirmGeneralOperations(false)
            }
            performClearTargetFavorites()
        }
    }

    private fun performClearTargetFavorites() {
        viewModelScope.launch {
            preferencesRepository.clearAllTargetFavorites()
            showToast(context.getString(R.string.target_favs_cleared))
            _uiState.update { it.copy(showResetTargetFavoritesConfirmation = false, dontAskAgainResetTargetFavorites = false) }
        }
    }

    fun onDefaultAlbumPathChanged(newPath: String) {
        viewModelScope.launch {
            preferencesRepository.setDefaultAlbumCreationPath(newPath)
        }
    }

    fun showDefaultPathSearchDialog() {
        viewModelScope.launch {
            folderSearchManager.prepareForSearch(
                initialPath = defaultAlbumCreationPath.value,
                coroutineScope = viewModelScope
            )
            _uiState.update { it.copy(showDefaultPathSearchDialog = true) }
        }
    }

    fun showForgetMediaSearchDialog() {
        viewModelScope.launch {
            val foldersWithHistory = mediaRepository.getFoldersWithProcessedMedia()
            if (foldersWithHistory.isEmpty()) {
                showToast(context.getString(R.string.no_sorted_history_toast))
                return@launch
            }
            folderSearchManager.prepareWithPreFilteredList(foldersWithHistory)
            _uiState.update { it.copy(showForgetMediaSearchDialog = true) }
        }
    }

    fun onPathSelected(path: String) {
        viewModelScope.launch {
            folderSearchManager.selectPath(path)
        }
    }

    fun dismissFolderSearchDialog() {
        folderSearchManager.reset()
        _uiState.update { it.copy(
            showDefaultPathSearchDialog = false,
            showForgetMediaSearchDialog = false,
        ) }
    }

    fun confirmDefaultPathSelection() {
        val selectedPath = folderSearchManager.state.value.browsePath
        if (selectedPath != null) {
            onDefaultAlbumPathChanged(selectedPath)
        }
        dismissFolderSearchDialog()
    }

    fun resetDialogWarnings() {
        _uiState.update { it.copy(showResetDialogsConfirmation = true) }
    }

    fun dismissDialog(dialog: String) {
        when(dialog) {
            "resetWarnings" -> _uiState.update { it.copy(showResetDialogsConfirmation = false) }
            "resetHistory" -> _uiState.update { it.copy(showResetHistoryConfirmation = false, dontAskAgainResetHistory = false) }
            "resetSource" -> _uiState.update { it.copy(showResetSourceFavoritesConfirmation = false, dontAskAgainResetSourceFavorites = false) }
            "resetTarget" -> _uiState.update { it.copy(showResetTargetFavoritesConfirmation = false, dontAskAgainResetTargetFavorites = false) }
            "forgetFolder" -> _uiState.update { it.copy(showConfirmForgetFolderDialog = false, folderToForget = null, dontAskAgainForgetFolder = false) }
        }
    }

    fun onDontAskAgainChanged(dialog: String, isChecked: Boolean) {
        when(dialog) {
            "resetHistory" -> _uiState.update { it.copy(dontAskAgainResetHistory = isChecked) }
            "resetSource" -> _uiState.update { it.copy(dontAskAgainResetSourceFavorites = isChecked) }
            "resetTarget" -> _uiState.update { it.copy(dontAskAgainResetTargetFavorites = isChecked) }
            "forgetFolder" -> _uiState.update { it.copy(dontAskAgainForgetFolder = isChecked) }
        }
    }

    fun refreshIndexingStatus() {
        viewModelScope.launch {
            _uiState.update { it.copy(isIndexingStatusLoading = true) }
            val status = mediaRepository.getIndexingStatus()
            val unindexedPaths = mediaRepository.getUnindexedMediaPaths()
            val unindexedHidden = unindexedPaths.count { path -> HiddenFileFilter.isUiHidden(path) }
            val unindexedUser = unindexedPaths.size - unindexedHidden

            // Written through the shared cache so the next visit to this page paints the value
            // immediately instead of measuring again.
            val snapshot = indexingStatusCache.put(
                indexed = status.indexed,
                total = status.total,
                unindexedUserFiles = unindexedUser,
                unindexedHiddenFiles = unindexedHidden,
                unindexedFilePaths = unindexedPaths
            )

            _uiState.update {
                it.copy(
                    isIndexingStatusLoading = false,
                    indexingStatus = snapshot.toDetailedStatus(),
                    indexingStatusCheckedAt = snapshot.lastCheckedAtMillis,
                    unindexedFilePaths = unindexedPaths
                )
            }
        }
    }

    /**
     * Paints the cached indexing result, if any, without touching MediaStore.
     *
     * Opening Settings used to reset [SettingsUiState.indexingStatus] to null and re-run the whole
     * measurement, so the page always flickered through a spinner to show numbers that had not
     * moved. The cached value is shown with its timestamp instead, and re-measuring is left to the
     * explicit refresh action ([refreshIndexingStatus]) or a finished scan ([triggerFullScan]).
     */
    fun loadCachedIndexingStatus() {
        val cached = indexingStatusCache.get() ?: return
        _uiState.update { state ->
            if (state.indexingStatus != null) {
                state
            } else {
                state.copy(
                    indexingStatus = cached.toDetailedStatus(),
                    indexingStatusCheckedAt = cached.lastCheckedAtMillis,
                    unindexedFilePaths = cached.unindexedFilePaths
                )
            }
        }
    }

    private fun MediaIndexingSnapshot.toDetailedStatus() = DetailedIndexingStatus(
        indexed = indexed,
        total = total,
        unindexedUserFiles = unindexedUserFiles,
        unindexedHiddenFiles = unindexedHiddenFiles
    )

    /**
     * Entry point for the settings page: paint the cached numbers, and only measure when this
     * process has never measured them. This is what stops the page from re-reading MediaStore on
     * every single visit.
     */
    fun ensureIndexingStatusLoaded() {
        loadCachedIndexingStatus()
        if (_uiState.value.indexingStatus == null && !_uiState.value.isIndexingStatusLoading) {
            refreshIndexingStatus()
        }
    }

    fun triggerFullScan() {
        viewModelScope.launch {
            _uiState.update { it.copy(isIndexing = true) }
            val success = mediaRepository.triggerFullMediaStoreScan()
            if (success) {
                showToast(context.getString(R.string.full_device_scan_complete))
            } else {
                showToast(context.getString(R.string.scan_failed_interrupted))
            }
            refreshIndexingStatus() // Refresh status after scan
            _uiState.update { it.copy(isIndexing = false) }
        }
    }

    private fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun toastMessageShown() {
        _uiState.update { it.copy(toastMessage = null) }
    }

}
