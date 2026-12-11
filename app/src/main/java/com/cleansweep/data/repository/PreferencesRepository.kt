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

package com.cleansweep.data.repository

import android.content.Context
import android.os.Build
import android.os.Environment
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cleansweep.domain.mover.DeleteModeCodec
import com.cleansweep.domain.mover.MoveModeCodec
import com.cleansweep.domain.swiper.ActionBarConfig
import com.cleansweep.domain.swiper.ActionBarLayout
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.predefinedAccentColors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class FolderSelectionMode {
    ALL,
    REMEMBER,
    NONE
}

enum class SummaryViewMode {
    LIST,
    GRID,
    COMPACT
}

enum class FolderBarLayout {
    HORIZONTAL,
    VERTICAL
}

enum class AddFolderFocusTarget {
    SEARCH_PATH,
    FOLDER_NAME,
    NONE
}

enum class SwipeSensitivity {
    LOW,
    MEDIUM,
    HIGH
}

enum class FolderNameLayout {
    ABOVE,
    BELOW,
    HIDDEN
}

enum class SwipeDownAction {
    NONE,
    MOVE_TO_EDIT,
    SKIP_ITEM,
    ADD_TARGET_FOLDER,
    SHARE,
    OPEN_WITH,
    /** Hand the photo to ACG Image Tracer; opt-in, so the old default behaviour is untouched. */
    TRACE_SOURCE
}

enum class UnselectScanScope {
    GLOBAL,
    VISIBLE_ONLY
}

/**
 * How media that shows up in the album behind the user's back (camera auto-save, WeChat,
 * a file manager push, …) should be folded into the running organize queue.
 */
enum class ExternalNewMediaStrategy {
    /** Append new photos straight to the tail of the queue and badge them as NEW. */
    AUTO_APPEND,

    /** Stage new photos behind a banner; only the ones the user accepts join the queue. */
    PROMPT_MANUAL
}

/**
 * What actually happens to a photo the user swipes away.
 *
 * [SYSTEM_TRASH] is the default from Android 11 on: the batch goes to the platform recycle bin
 * through one `MediaStore.createTrashRequest`, so MediaProvider performs the deletion itself and a
 * cloud-synced album (Xiaomi / HyperOS Gallery, Google Photos) sees a normal deletion instead of a
 * missing file it should repair. On API 29 - which has no system bin - the default stays [APP_TRASH].
 * See [com.cleansweep.domain.mover.DeleteModeCodec] for the rule and the reasoning.
 *
 * [APP_TRASH] is the fast, silent option: the file is moved into a hidden `.PhotoSweepTrash` folder
 * that carries a `.nomedia` marker, so no system or vendor gallery can see it, and PhotoSweep can
 * restore it to its original path for 30 days. It stays available on every API level, both as an
 * explicit choice and as the API 29 default, and the in-app bin keeps working for photos that are
 * already inside it.
 *
 * [PERMANENT] deletes the file outright. From Android 11 on it goes through a single
 * `MediaStore.createDeleteRequest` (cloud-safe, no restore, not recoverable); on API 29 it falls back
 * to `ContentResolver.delete` plus a verified file-level delete.
 */
enum class DeleteMode {
    /**
     * Move into the in-app hidden recycle bin. No system dialog at all.
     *
     * Fast and silent, but **not** cloud-sync safe: from the provider's point of view the file simply
     * vanished, which is what makes Xiaomi Cloud and friends restore it.
     */
    APP_TRASH,

    /**
     * Hand the batch to the Android system recycle bin (API 30+; falls back to [APP_TRASH]).
     *
     * Default from Android 11 on. One platform confirmation per batch, and the photo stays
     * recoverable from the gallery's own recycle bin.
     */
    SYSTEM_TRASH,

    /**
     * Delete the original file immediately. Not recoverable.
     *
     * From Android 11 on this is a `MediaStore.createDeleteRequest` batch (one confirmation,
     * cloud-safe); on API 29 a resolver delete plus a verified file-level delete.
     */
    PERMANENT
}

/**
 * How a photo is moved into a target album (plan C-1).
 *
 * The two modes exist because a plain file-level move is invisible to MediaStore on purpose: the
 * provider sees one row disappear and a brand-new row appear. A cloud-synced album (Xiaomi /
 * HyperOS Gallery, Google Photos, OneDrive camera upload) reads the disappearing row as "the user
 * threw this photo away" and pulls the original back down from the cloud, so the user finds a copy
 * in the source album **and** in the target album.
 *
 * [MEDIA_STORE_ATOMIC] moves the MediaStore row itself, so the `_ID` survives, the sync engine sees
 * the same photo in a new folder, and nothing is restored. The price is one platform confirmation
 * dialog per batch on Android 11+. [DIRECT_FILE] keeps the silent, instant file-level move and
 * accepts that a two-way cloud sync may bring a copy back.
 */
enum class MoveMode {
    /**
     * Default. `ContentResolver.update(RELATIVE_PATH = …)` on API 30+ (with one
     * `MediaStore.createWriteRequest` confirmation per batch), a direct update on API 29.
     * Items MediaProvider cannot move atomically fall back to the hardened file-level move.
     */
    MEDIA_STORE_ATOMIC,

    /**
     * Zero dialogs, zero MediaStore involvement: `File.renameTo` with collision-free naming,
     * streaming copy + size verification + rollback across volumes. May trigger a cloud restore.
     */
    DIRECT_FILE
}

enum class AppLocale(val tag: String?) {
    SYSTEM(null),
    ENGLISH("en"),
    CHINESE("zh-CN"),
    ITALIAN("it")
}


@Singleton
class PreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val DEFAULT_ALBUM_CREATION_PATH =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath
        private val KEY_DEFAULT_ALBUM_PATH = stringPreferencesKey("default_album_creation_path")
    }

    private object PreferencesKeys {
        val THEME = stringPreferencesKey("theme")
        val APP_LOCALE = stringPreferencesKey("app_locale")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val COMPACT_FOLDER_VIEW = booleanPreferencesKey("compact_folder_view")
        val HIDE_FILENAME = booleanPreferencesKey("hide_filename")
        val INVERT_SWIPE = booleanPreferencesKey("invert_swipe")
        val FULL_SCREEN_SWIPE = booleanPreferencesKey("full_screen_swipe")
        val FOLDER_SELECTION_MODE = stringPreferencesKey("folder_selection_mode")
        val PREVIOUS_BUCKETS = stringPreferencesKey("previous_buckets")
        val SUMMARY_VIEW_MODE = stringPreferencesKey("summary_view_mode")
        val PROCESSED_MEDIA_PATHS = stringPreferencesKey("processed_media_paths")
        val REMEMBER_PROCESSED_MEDIA = booleanPreferencesKey("remember_processed_media")
        val SOURCE_FAVORITE_FOLDERS = stringPreferencesKey("source_favorite_folders")
        val TARGET_FAVORITE_FOLDERS = stringPreferencesKey("target_favorite_folders")
        val SHOW_FAVORITES_FIRST_IN_SETUP = booleanPreferencesKey("show_favorites_first_in_setup")
        val SEARCH_AUTOFOCUS_ENABLED = booleanPreferencesKey("search_autofocus_enabled")
        val SKIP_PARTIAL_EXPANSION = booleanPreferencesKey("expand_summary_sheet") // Renamed, key kept for migration
        val USE_FULL_SCREEN_SUMMARY_SHEET = booleanPreferencesKey("use_full_screen_summary_sheet")
        val FOLDER_BAR_LAYOUT = stringPreferencesKey("folder_bar_layout")
        val ACTION_BAR_LAYOUT = stringPreferencesKey("action_bar_layout")
        val FOLDER_NAME_LAYOUT = stringPreferencesKey("folder_name_layout")
        val USE_LEGACY_FOLDER_ICONS = booleanPreferencesKey("use_legacy_folder_icons")
        val ADD_FOLDER_FOCUS_TARGET = stringPreferencesKey("add_folder_focus_target")
        val SWIPE_SENSITIVITY = stringPreferencesKey("swipe_sensitivity")
        val PERMANENTLY_SORTED_FOLDERS = stringPreferencesKey("permanently_sorted_folders")
        val ADD_FAVORITE_TO_TARGET_BY_DEFAULT = booleanPreferencesKey("add_favorite_to_target_by_default")
        val HINT_ON_EXISTING_FOLDER_NAME = booleanPreferencesKey("hint_on_existing_folder_name")
        val USE_DYNAMIC_COLORS = booleanPreferencesKey("use_dynamic_colors")
        val ACCENT_COLOR_KEY = stringPreferencesKey("accent_color_key")
        val BOTTOM_BAR_EXPANDED = booleanPreferencesKey("bottom_bar_expanded")
        val UNFAVORITE_REMOVES_FROM_BAR = booleanPreferencesKey("unfavorite_removes_from_bar")
        val SCREENSHOT_DELETES_VIDEO = booleanPreferencesKey("screenshot_deletes_video")
        val SCREENSHOT_JPEG_QUALITY = stringPreferencesKey("screenshot_jpeg_quality")
        val HIDE_SWIPER_SKIP_BUTTON = booleanPreferencesKey("hide_swiper_skip_button")
        val MERGE_KEEP_AND_SKIP = booleanPreferencesKey("merge_keep_and_skip_flow")
        val HIDDEN_QUICK_BAR_FOLDERS = stringPreferencesKey("hidden_quick_bar_folders")
        val SWIPE_DOWN_ACTION = stringPreferencesKey("swipe_down_action")
        val EXTERNAL_NEW_MEDIA_STRATEGY = stringPreferencesKey("external_new_media_strategy")
        val DELETE_MODE = stringPreferencesKey("delete_mode")
        val MOVE_MODE = stringPreferencesKey("move_mode")

        val DEFAULT_VIDEO_SPEED = floatPreferencesKey("default_video_speed")

        // Dialog Confirmation Preferences
        // The six original per-dialog "don't ask again" flags are collapsed into two tiers.
        val SHOW_CONFIRM_DANGEROUS = booleanPreferencesKey("show_confirm_dangerous_operations")
        val SHOW_CONFIRM_GENERAL = booleanPreferencesKey("show_confirm_general_operations")
        val UNSELECT_ALL_IN_SEARCH_SCOPE = stringPreferencesKey("unselect_all_in_search_scope")
    }

    val themeFlow: Flow<AppTheme> = context.dataStore.data
        .map { preferences ->
            val themeName = preferences[PreferencesKeys.THEME] ?: AppTheme.SYSTEM.name
            try {
                AppTheme.valueOf(themeName)
            } catch (e: IllegalArgumentException) {
                AppTheme.SYSTEM
            }
        }

    val appLocaleFlow: Flow<AppLocale> = context.dataStore.data
        .map { preferences ->
            val localeName = preferences[PreferencesKeys.APP_LOCALE] ?: AppLocale.SYSTEM.name
            try {
                AppLocale.valueOf(localeName)
            } catch (e: IllegalArgumentException) {
                AppLocale.SYSTEM
            }
        }

    val useDynamicColorsFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.USE_DYNAMIC_COLORS] ?: true
        }

    val accentColorKeyFlow: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.ACCENT_COLOR_KEY] ?: predefinedAccentColors.first().key
        }

    val isOnboardingCompletedFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.ONBOARDING_COMPLETED] ?: false
        }

    val compactFolderViewFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.COMPACT_FOLDER_VIEW] ?: false
        }

    val hideFilenameFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.HIDE_FILENAME] ?: false
        }

    val invertSwipeFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.INVERT_SWIPE] ?: false
        }

    val fullScreenSwipeFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.FULL_SCREEN_SWIPE] ?: false
        }

    val folderSelectionModeFlow: Flow<FolderSelectionMode> = context.dataStore.data
        .map { preferences ->
            val name = preferences[PreferencesKeys.FOLDER_SELECTION_MODE]
                ?: FolderSelectionMode.REMEMBER.name
            FolderSelectionMode.valueOf(name)
        }.catch { _ ->
            emit(FolderSelectionMode.REMEMBER)
        }

    val previouslySelectedBucketsFlow: Flow<List<String>> = context.dataStore.data
        .map { preferences ->
            val bucketString = preferences[PreferencesKeys.PREVIOUS_BUCKETS] ?: ""
            if (bucketString.isEmpty()) emptyList() else bucketString.split(",")
        }

    val summaryViewModeFlow: Flow<SummaryViewMode> = context.dataStore.data
        .map { preferences ->
            val modeName =
                preferences[PreferencesKeys.SUMMARY_VIEW_MODE] ?: SummaryViewMode.LIST.name
            try {
                SummaryViewMode.valueOf(modeName)
            } catch (e: IllegalArgumentException) {
                SummaryViewMode.LIST
            }
        }

    val rememberProcessedMediaFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.REMEMBER_PROCESSED_MEDIA] ?: true
        }

    val unfavoriteRemovesFromBarFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.UNFAVORITE_REMOVES_FROM_BAR] ?: false
        }

    val hideSkipButtonFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.HIDE_SWIPER_SKIP_BUTTON] ?: false
        }

    /**
     * Drops the separate "skip" affordance: the skip button disappears from the bar and every skip
     * gesture is turned into a keep, so a skipped photo still counts as processed.
     */
    val mergeKeepAndSkipFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.MERGE_KEEP_AND_SKIP] ?: false
        }

    /**
     * Folders the user removed from the quick bar by hand.
     *
     * Persisted (unlike the old in-memory set, which died with the session) so the removal survives
     * leaving the sort screen, and kept separate from [targetFavoriteFoldersFlow] so the favourite
     * itself is not destroyed: re-favouriting or re-adding the folder clears the hidden entry.
     */
    val hiddenQuickBarFoldersFlow: Flow<Set<String>> = context.dataStore.data
        .map { preferences ->
            val pathsString = preferences[PreferencesKeys.HIDDEN_QUICK_BAR_FOLDERS] ?: ""
            if (pathsString.isEmpty()) {
                emptySet()
            } else {
                pathsString.split(",").filter { it.isNotBlank() }.toSet()
            }
        }

    val processedMediaPathsFlow: Flow<Set<String>> = context.dataStore.data
        .map { preferences ->
            val pathsString = preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] ?: ""
            if (pathsString.isEmpty()) {
                emptySet()
            } else {
                pathsString.split(",").filter { it.isNotBlank() }.toSet()
            }
        }

    val sourceFavoriteFoldersFlow: Flow<Set<String>> = context.dataStore.data
        .map { preferences ->
            val favoritesString = preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] ?: ""
            if (favoritesString.isEmpty()) {
                emptySet()
            } else {
                favoritesString.split(",").filter { it.isNotBlank() }.toSet()
            }
        }

    val targetFavoriteFoldersFlow: Flow<Set<String>> = context.dataStore.data
        .map { preferences ->
            val favoritesString = preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] ?: ""
            if (favoritesString.isEmpty()) {
                emptySet()
            } else {
                favoritesString.split(",").filter { it.isNotBlank() }.toSet()
            }
        }

    val permanentlySortedFoldersFlow: Flow<Set<String>> = context.dataStore.data
        .map { preferences ->
            val pathsString = preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] ?: ""
            if (pathsString.isEmpty()) {
                emptySet()
            } else {
                pathsString.split(",").filter { it.isNotBlank() }.toSet()
            }
        }

    val addFavoriteToTargetByDefaultFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.ADD_FAVORITE_TO_TARGET_BY_DEFAULT] ?: true
        }

    val hintOnExistingFolderNameFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.HINT_ON_EXISTING_FOLDER_NAME] ?: true
        }

    val showFavoritesFirstInSetupFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SHOW_FAVORITES_FIRST_IN_SETUP] ?: true
        }

    val defaultAlbumCreationPathFlow: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[KEY_DEFAULT_ALBUM_PATH] ?: DEFAULT_ALBUM_CREATION_PATH
        }

    val searchAutofocusEnabledFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SEARCH_AUTOFOCUS_ENABLED] ?: false
        }

    val skipPartialExpansionFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SKIP_PARTIAL_EXPANSION] ?: true
        }

    val useFullScreenSummarySheetFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.USE_FULL_SCREEN_SUMMARY_SHEET] ?: false
        }

    val folderBarLayoutFlow: Flow<FolderBarLayout> = context.dataStore.data
        .map { preferences ->
            val layoutName =
                preferences[PreferencesKeys.FOLDER_BAR_LAYOUT] ?: FolderBarLayout.HORIZONTAL.name
            try {
                FolderBarLayout.valueOf(layoutName)
            } catch (e: IllegalArgumentException) {
                FolderBarLayout.HORIZONTAL
            }
        }

    /**
     * The user's custom bottom action bar arrangement.
     *
     * Decoded through [ActionBarLayout.decode], which repairs unknown, duplicate or missing actions
     * instead of throwing - a bad preference value must never cost the user a button.
     */
    val actionBarLayoutFlow: Flow<ActionBarConfig> = context.dataStore.data
        .map { preferences ->
            ActionBarLayout.decode(preferences[PreferencesKeys.ACTION_BAR_LAYOUT])
        }

    val folderNameLayoutFlow: Flow<FolderNameLayout> = context.dataStore.data
        .map { preferences ->
            val layoutName =
                preferences[PreferencesKeys.FOLDER_NAME_LAYOUT] ?: FolderNameLayout.ABOVE.name
            try {
                FolderNameLayout.valueOf(layoutName)
            } catch (e: IllegalArgumentException) {
                FolderNameLayout.ABOVE
            }
        }

    val useLegacyFolderIconsFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.USE_LEGACY_FOLDER_ICONS] ?: false
        }

    val addFolderFocusTargetFlow: Flow<AddFolderFocusTarget> = context.dataStore.data
        .map { preferences ->
            val targetName = preferences[PreferencesKeys.ADD_FOLDER_FOCUS_TARGET] ?: AddFolderFocusTarget.SEARCH_PATH.name
            try {
                AddFolderFocusTarget.valueOf(targetName)
            } catch (e: IllegalArgumentException) {
                AddFolderFocusTarget.SEARCH_PATH
            }
        }

    val swipeSensitivityFlow: Flow<SwipeSensitivity> = context.dataStore.data
        .map { preferences ->
            val sensitivityName = preferences[PreferencesKeys.SWIPE_SENSITIVITY] ?: SwipeSensitivity.MEDIUM.name
            try {
                SwipeSensitivity.valueOf(sensitivityName)
            } catch (e: IllegalArgumentException) {
                SwipeSensitivity.MEDIUM
            }
        }

    val swipeDownActionFlow: Flow<SwipeDownAction> = context.dataStore.data
        .map { preferences ->
            val actionName = preferences[PreferencesKeys.SWIPE_DOWN_ACTION] ?: SwipeDownAction.NONE.name
            try {
                SwipeDownAction.valueOf(actionName)
            } catch (e: IllegalArgumentException) {
                SwipeDownAction.NONE
            }
        }

    val externalNewMediaStrategyFlow: Flow<ExternalNewMediaStrategy> = context.dataStore.data
        .map { preferences ->
            val strategyName = preferences[PreferencesKeys.EXTERNAL_NEW_MEDIA_STRATEGY]
                ?: ExternalNewMediaStrategy.PROMPT_MANUAL.name
            try {
                ExternalNewMediaStrategy.valueOf(strategyName)
            } catch (e: IllegalArgumentException) {
                ExternalNewMediaStrategy.PROMPT_MANUAL
            }
        }

    /**
     * The delete mode, with the API-aware default applied.
     *
     * A missing or unreadable value resolves through [DeleteModeCodec], which picks `SYSTEM_TRASH` on
     * Android 11+ and `APP_TRASH` on API 29. The old code hard-coded `APP_TRASH` in three places
     * (here and in both ViewModels' `stateIn`), so the cloud-sync bug came back for every user who
     * never opened the settings screen. A value the user really picked is always returned unchanged -
     * including `APP_TRASH` on a modern device, because changing a default must not override a
     * deliberate choice.
     *
     * `Build.VERSION.SDK_INT` is read here rather than injected so the repository keeps its single
     * constructor parameter; [DeleteModeCodec] takes it as an argument so the rule itself is unit
     * tested without a device.
     */
    val deleteModeFlow: Flow<DeleteMode> = context.dataStore.data
        .map { preferences ->
            DeleteModeCodec.decode(preferences[PreferencesKeys.DELETE_MODE], Build.VERSION.SDK_INT)
        }

    /**
     * Plan C-1: how a move reaches the disk.
     *
     * Decoded through [com.cleansweep.domain.mover.MoveModeCodec], so an unreadable stored value
     * falls back to the cloud-safe default instead of throwing inside the settings screen.
     */
    val moveModeFlow: Flow<MoveMode> = context.dataStore.data
        .map { preferences ->
            MoveModeCodec.decode(preferences[PreferencesKeys.MOVE_MODE])
        }

    val bottomBarExpandedFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.BOTTOM_BAR_EXPANDED] ?: false
        }

    val defaultVideoSpeedFlow: Flow<Float> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.DEFAULT_VIDEO_SPEED] ?: 1.0f
        }

    val screenshotDeletesVideoFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SCREENSHOT_DELETES_VIDEO] ?: false
        }

    val screenshotJpegQualityFlow: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.SCREENSHOT_JPEG_QUALITY] ?: "90"
        }

    // Dialog Confirmation Flows
    // Tier 1: destructive operations (reset all history, etc.)
    val showConfirmDangerousOperationsFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences -> preferences[PreferencesKeys.SHOW_CONFIRM_DANGEROUS] ?: true }

    // Tier 2: ordinary operations (mark as sorted, forget folder, reset favorites)
    val showConfirmGeneralOperationsFlow: Flow<Boolean> = context.dataStore.data
        .map { preferences -> preferences[PreferencesKeys.SHOW_CONFIRM_GENERAL] ?: true }

    val unselectAllInSearchScopeFlow: Flow<UnselectScanScope> = context.dataStore.data
        .map { preferences ->
            val scopeName = preferences[PreferencesKeys.UNSELECT_ALL_IN_SEARCH_SCOPE] ?: UnselectScanScope.GLOBAL.name
            try {
                UnselectScanScope.valueOf(scopeName)
            } catch (e: IllegalArgumentException) {
                UnselectScanScope.GLOBAL
            }
        }

    suspend fun setTheme(theme: AppTheme) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.THEME] = theme.name
        }
    }

    suspend fun setAppLocale(locale: AppLocale) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.APP_LOCALE] = locale.name
        }
    }

    suspend fun setUseDynamicColors(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_DYNAMIC_COLORS] = enabled
        }
    }

    suspend fun setAccentColorKey(key: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ACCENT_COLOR_KEY] = key
        }
    }

    suspend fun setOnboardingCompleted() {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ONBOARDING_COMPLETED] = true
        }
    }

    suspend fun setCompactFolderView(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.COMPACT_FOLDER_VIEW] = enabled
        }
    }

    suspend fun setHideFilename(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HIDE_FILENAME] = enabled
        }
    }

    suspend fun setInvertSwipe(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.INVERT_SWIPE] = enabled
        }
    }

    suspend fun setFullScreenSwipe(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_SCREEN_SWIPE] = enabled
        }
    }

    suspend fun setFolderSelectionMode(mode: FolderSelectionMode) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDER_SELECTION_MODE] = mode.name
        }
    }

    suspend fun savePreviouslySelectedBuckets(bucketIds: List<String>) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.PREVIOUS_BUCKETS] = bucketIds.joinToString(",")
        }
    }

    suspend fun setSummaryViewMode(mode: SummaryViewMode) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SUMMARY_VIEW_MODE] = mode.name
        }
    }

    suspend fun setRememberProcessedMedia(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.REMEMBER_PROCESSED_MEDIA] = enabled
        }
    }

    suspend fun setUnfavoriteRemovesFromBar(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.UNFAVORITE_REMOVES_FROM_BAR] = enabled
        }
    }

    suspend fun setHideSkipButton(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HIDE_SWIPER_SKIP_BUTTON] = enabled
        }
    }

    /** Fix 9: merges "keep" and "skip" into one decision. */
    suspend fun setMergeKeepAndSkip(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.MERGE_KEEP_AND_SKIP] = enabled
        }
    }

    /** Fix 3: a folder removed by hand from the quick bar stays gone across sessions. */
    suspend fun hideQuickBarFolder(folderPath: String) {
        if (folderPath.isBlank()) return
        context.dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.HIDDEN_QUICK_BAR_FOLDERS] ?: ""
            val hidden = if (current.isEmpty()) {
                mutableSetOf(folderPath)
            } else {
                current.split(",").filter { it.isNotBlank() }.toMutableSet().apply { add(folderPath) }
            }
            preferences[PreferencesKeys.HIDDEN_QUICK_BAR_FOLDERS] = hidden.joinToString(",")
        }
    }

    /** Called whenever the folder is re-added or re-favourited, so it comes back to the bar. */
    suspend fun unhideQuickBarFolder(folderPath: String) {
        if (folderPath.isBlank()) return
        context.dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.HIDDEN_QUICK_BAR_FOLDERS] ?: ""
            if (current.isEmpty()) return@edit
            val hidden = current.split(",").filter { it.isNotBlank() && it != folderPath }
            preferences[PreferencesKeys.HIDDEN_QUICK_BAR_FOLDERS] = hidden.joinToString(",")
        }
    }

    suspend fun addProcessedMediaPaths(mediaPaths: Set<String>) {
        if (mediaPaths.isEmpty()) return
        context.dataStore.edit { preferences ->
            val currentPaths = preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] ?: ""
            val pathsSet = if (currentPaths.isEmpty()) {
                mediaPaths
            } else {
                currentPaths.split(",")
                    .filter { it.isNotBlank() }
                    .toMutableSet()
                    .apply { addAll(mediaPaths) }
            }
            preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] = pathsSet.joinToString(",")
        }
    }

    suspend fun clearProcessedMediaPaths() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.PROCESSED_MEDIA_PATHS)
        }
    }

    suspend fun removeProcessedMediaPathsInFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentPaths = preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] ?: ""
            if (currentPaths.isNotEmpty()) {
                val newPaths = currentPaths.split(',')
                    .filter { path ->
                        if (path.isBlank()) return@filter false
                        val parent = try { File(path).parent } catch (e: Exception) { null }
                        parent != folderPath
                    }
                    .joinToString(",")
                preferences[PreferencesKeys.PROCESSED_MEDIA_PATHS] = newPaths
            }
        }
    }

    suspend fun resetOnboarding() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.ONBOARDING_COMPLETED)
        }
    }

    suspend fun addSourceFavoriteFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] ?: ""
            val favoritesSet = if (currentFavorites.isEmpty()) {
                setOf(folderPath)
            } else {
                currentFavorites.split(",").filter { it.isNotBlank() }.toMutableSet().apply {
                    add(folderPath)
                }
            }
            preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] = favoritesSet.joinToString(",")
        }
    }

    suspend fun addTargetFavoriteFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] ?: ""
            val favoritesSet = if (currentFavorites.isEmpty()) {
                setOf(folderPath)
            } else {
                currentFavorites.split(",").filter { it.isNotBlank() }.toMutableSet().apply {
                    add(folderPath)
                }
            }
            preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] = favoritesSet.joinToString(",")
            // Fix 3: favouriting a folder always brings it back to the quick bar, otherwise a
            // manual removal would silently override the favourite forever.
            val hidden = preferences[PreferencesKeys.HIDDEN_QUICK_BAR_FOLDERS] ?: ""
            if (hidden.isNotEmpty()) {
                val remaining = hidden.split(",").filter { it.isNotBlank() && it != folderPath }
                preferences[PreferencesKeys.HIDDEN_QUICK_BAR_FOLDERS] = remaining.joinToString(",")
            }
        }
    }

    suspend fun addTargetFavoriteFolders(folderPaths: Set<String>) {
        if (folderPaths.isEmpty()) return
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] ?: ""
            val favoritesSet = if (currentFavorites.isEmpty()) {
                folderPaths
            } else {
                currentFavorites.split(",").filter { it.isNotBlank() }.toMutableSet().apply {
                    addAll(folderPaths)
                }
            }
            preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] = favoritesSet.joinToString(",")
            // Fix 3: batch favouriting also clears the manual "hidden from bar" marks.
            val hidden = preferences[PreferencesKeys.HIDDEN_QUICK_BAR_FOLDERS] ?: ""
            if (hidden.isNotEmpty()) {
                val remaining = hidden.split(",")
                    .filter { it.isNotBlank() && it !in folderPaths }
                preferences[PreferencesKeys.HIDDEN_QUICK_BAR_FOLDERS] = remaining.joinToString(",")
            }
        }
    }

    suspend fun removeSourceFavoriteFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] ?: ""
            if (currentFavorites.isNotEmpty()) {
                val favoritesSet = currentFavorites.split(",")
                    .filter { it.isNotBlank() && it != folderPath }
                    .toSet()
                preferences[PreferencesKeys.SOURCE_FAVORITE_FOLDERS] = favoritesSet.joinToString(",")
            }
        }
    }

    suspend fun removeTargetFavoriteFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] ?: ""
            if (currentFavorites.isNotEmpty()) {
                val favoritesSet = currentFavorites.split(",")
                    .filter { it.isNotBlank() && it != folderPath }
                    .toSet()
                preferences[PreferencesKeys.TARGET_FAVORITE_FOLDERS] = favoritesSet.joinToString(",")
            }
        }
    }

    suspend fun clearAllSourceFavorites() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.SOURCE_FAVORITE_FOLDERS)
        }
    }

    suspend fun clearAllTargetFavorites() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.TARGET_FAVORITE_FOLDERS)
        }
    }

    suspend fun setShowFavoritesFirstInSetup(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_FAVORITES_FIRST_IN_SETUP] = enabled
        }
    }

    suspend fun setDefaultAlbumCreationPath(path: String) {
        context.dataStore.edit { preferences ->
            preferences[KEY_DEFAULT_ALBUM_PATH] = path
        }
    }

    suspend fun setSearchAutofocusEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SEARCH_AUTOFOCUS_ENABLED] = enabled
        }
    }

    suspend fun setSkipPartialExpansion(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SKIP_PARTIAL_EXPANSION] = enabled
        }
    }

    suspend fun setUseFullScreenSummarySheet(useFullScreen: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_FULL_SCREEN_SUMMARY_SHEET] = useFullScreen
        }
    }

    suspend fun setFolderBarLayout(layout: FolderBarLayout) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDER_BAR_LAYOUT] = layout.name
        }
    }

    suspend fun setActionBarLayout(config: ActionBarConfig) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ACTION_BAR_LAYOUT] = ActionBarLayout.encode(config)
        }
    }

    /** Puts the bottom action bar back into the shipped order. */
    suspend fun resetActionBarLayout() {
        setActionBarLayout(ActionBarLayout.DEFAULT_CONFIG)
    }

    suspend fun setFolderNameLayout(layout: FolderNameLayout) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDER_NAME_LAYOUT] = layout.name
        }
    }

    suspend fun setUseLegacyFolderIcons(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_LEGACY_FOLDER_ICONS] = enabled
        }
    }

    suspend fun setAddFolderFocusTarget(target: AddFolderFocusTarget) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ADD_FOLDER_FOCUS_TARGET] = target.name
        }
    }

    suspend fun setSwipeSensitivity(sensitivity: SwipeSensitivity) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SWIPE_SENSITIVITY] = sensitivity.name
        }
    }

    suspend fun setSwipeDownAction(action: SwipeDownAction) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SWIPE_DOWN_ACTION] = action.name
        }
    }

    suspend fun setExternalNewMediaStrategy(strategy: ExternalNewMediaStrategy) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.EXTERNAL_NEW_MEDIA_STRATEGY] = strategy.name
        }
    }

    suspend fun setDeleteMode(mode: DeleteMode) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DELETE_MODE] = mode.name
        }
    }

    suspend fun setMoveMode(mode: MoveMode) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.MOVE_MODE] = MoveModeCodec.encode(mode)
        }
    }

    suspend fun setBottomBarExpanded(isExpanded: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.BOTTOM_BAR_EXPANDED] = isExpanded
        }
    }

    suspend fun setDefaultVideoSpeed(speed: Float) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.DEFAULT_VIDEO_SPEED] = speed
        }
    }

    suspend fun setScreenshotDeletesVideo(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SCREENSHOT_DELETES_VIDEO] = enabled
        }
    }

    suspend fun setScreenshotJpegQuality(quality: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SCREENSHOT_JPEG_QUALITY] = quality
        }
    }

    suspend fun updateFolderPath(oldPath: String, newPath: String) {
        context.dataStore.edit { preferences ->
            val keysToUpdate = listOf(
                PreferencesKeys.SOURCE_FAVORITE_FOLDERS,
                PreferencesKeys.TARGET_FAVORITE_FOLDERS,
                PreferencesKeys.PREVIOUS_BUCKETS,
                KEY_DEFAULT_ALBUM_PATH,
                PreferencesKeys.PERMANENTLY_SORTED_FOLDERS
            )

            keysToUpdate.forEach { key ->
                val currentValue = preferences[key]
                if (currentValue != null && currentValue.contains(oldPath)) {
                    // Use a more robust replacement to avoid partial matches
                    val pathSet = currentValue.split(',').map {
                        if (it == oldPath) newPath else it
                    }.toSet()
                    preferences[key] = pathSet.joinToString(",")
                }
            }
        }
    }

    suspend fun addPermanentlySortedFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] ?: ""
            val set = current.split(",").filter { it.isNotBlank() }.toMutableSet()
            set.add(folderPath)
            preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] = set.joinToString(",")
        }
    }

    suspend fun removePermanentlySortedFolder(folderPath: String) {
        context.dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] ?: ""
            if (current.isNotEmpty()) {
                val set = current.split(",").filter { it.isNotBlank() && it != folderPath }.toSet()
                preferences[PreferencesKeys.PERMANENTLY_SORTED_FOLDERS] = set.joinToString(",")
            }
        }
    }

    suspend fun clearPermanentlySortedFolders() {
        context.dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.PERMANENTLY_SORTED_FOLDERS)
        }
    }

    suspend fun setAddFavoriteToTargetByDefault(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ADD_FAVORITE_TO_TARGET_BY_DEFAULT] = enabled
        }
    }

    suspend fun setHintOnExistingFolderName(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HINT_ON_EXISTING_FOLDER_NAME] = enabled
        }
    }

    // Dialog Confirmation Setters
    suspend fun setShowConfirmDangerousOperations(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[PreferencesKeys.SHOW_CONFIRM_DANGEROUS] = enabled }
    }

    suspend fun setShowConfirmGeneralOperations(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[PreferencesKeys.SHOW_CONFIRM_GENERAL] = enabled }
    }

    suspend fun resetDialogConfirmations() {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_CONFIRM_DANGEROUS] = true
            preferences[PreferencesKeys.SHOW_CONFIRM_GENERAL] = true
        }
    }

    suspend fun setUnselectAllInSearchScope(scope: UnselectScanScope) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.UNSELECT_ALL_IN_SEARCH_SCOPE] = scope.name
        }
    }
}
