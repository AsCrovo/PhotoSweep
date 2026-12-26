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

import android.content.ClipData
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwipeDown
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewCompact
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cleansweep.R
import com.cleansweep.data.repository.AddFolderFocusTarget
import com.cleansweep.data.repository.AppLocale
import com.cleansweep.data.repository.DeleteMode
import com.cleansweep.data.repository.MoveMode
import com.cleansweep.data.repository.ExternalNewMediaStrategy
import com.cleansweep.data.repository.FolderBarLayout
import com.cleansweep.data.repository.FolderNameLayout
import com.cleansweep.data.repository.FolderSelectionMode
import com.cleansweep.data.repository.SwipeDownAction
import com.cleansweep.data.repository.SwipeSensitivity
import com.cleansweep.data.repository.UnselectScanScope
import com.cleansweep.domain.trace.AcgTraceIntentContract
import com.cleansweep.domain.trace.AcgTraceTargetResolver
import com.cleansweep.ui.components.AmbientBackdrop
import com.cleansweep.ui.components.AppDialog
import com.cleansweep.ui.components.BrandAppIcon
import com.cleansweep.ui.components.ColoredIconBadge
import com.cleansweep.ui.components.FolderSearchDialog
import com.cleansweep.ui.components.SemanticTagPill
import com.cleansweep.ui.components.cardHairlineBorder
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import com.cleansweep.ui.theme.predefinedAccentColors
import com.cleansweep.ui.theme.semanticColors
import com.cleansweep.util.rememberIsUsingGestureNavigation
import kotlinx.coroutines.launch
import java.io.File
import java.text.NumberFormat
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalResources

@Composable
private fun SettingsItem(
    title: AnnotatedString,
    summary: AnnotatedString,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null
) {
    val modifier = if (onClick != null || onLongClick != null) {
        Modifier.pointerInput(Unit) {
            detectTapGestures(
                onTap = { onClick?.invoke() },
                onLongPress = { onLongClick?.invoke() }
            )
        }
    } else Modifier

    Column(modifier = modifier.fillMaxWidth()) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsItem(
    title: String,
    summary: String,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null
) {
    SettingsItem(
        title = AnnotatedString(title),
        summary = AnnotatedString(summary),
        onClick = onClick,
        onLongClick = onLongClick
    )
}

private data class SettingContent(
    val titleRes: Int,
    val summaryAnnotated: AnnotatedString? = null,
    val keywords: List<String> = emptyList(),
    val icon: ImageVector? = null,
    val iconTint: (@Composable () -> Color)? = null,
    val isVisible: () -> Boolean = { true },
    val content: @Composable () -> Unit
)

private data class SettingSection(
    val titleRes: Int,
    val items: List<SettingContent>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateUp: () -> Unit,
    onNavigateToLibraries: () -> Unit,
    onNavigateToTrash: () -> Unit = {},
    onNavigateToMoveHistory: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val debouncedSearchQuery by viewModel.debouncedSearchQuery.collectAsState()
    val scope = rememberCoroutineScope()
    val folderSearchState by viewModel.folderSearchManager.state.collectAsState()
    val currentTheme by viewModel.currentTheme.collectAsState()
    val currentLocale by viewModel.currentLocale.collectAsState()
    val useDynamicColors by viewModel.useDynamicColors.collectAsState()
    val accentColorKey by viewModel.accentColorKey.collectAsState()
    val compactFolderView by viewModel.compactFolderView.collectAsState()
    val hideFilename by viewModel.hideFilename.collectAsState()
    val invertSwipe by viewModel.invertSwipe.collectAsState()
    val fullScreenSwipe by viewModel.fullScreenSwipe.collectAsState()
    val folderSelectionMode by viewModel.folderSelectionMode.collectAsState()
    val rememberProcessedMedia by viewModel.rememberProcessedMedia.collectAsState()
    val unfavoriteRemovesFromBar by viewModel.unfavoriteRemovesFromBar.collectAsState()
    val hideSkipButton by viewModel.hideSkipButton.collectAsState()
    val mergeKeepAndSkip by viewModel.mergeKeepAndSkip.collectAsState()
    val defaultPath by viewModel.defaultAlbumCreationPath.collectAsState()
    val showFavoritesInSetup by viewModel.showFavoritesInSetup.collectAsState()
    val searchAutofocusEnabled by viewModel.searchAutofocusEnabled.collectAsState()
    val skipPartialExpansion by viewModel.skipPartialExpansion.collectAsState()
    val useFullScreenSummarySheet by viewModel.useFullScreenSummarySheet.collectAsState()
    val folderBarLayout by viewModel.folderBarLayout.collectAsState()
    val folderNameLayout by viewModel.folderNameLayout.collectAsState()
    val useLegacyFolderIcons by viewModel.useLegacyFolderIcons.collectAsState()
    val addFolderFocusTarget by viewModel.addFolderFocusTarget.collectAsState()
    val swipeSensitivity by viewModel.swipeSensitivity.collectAsState()
    val swipeDownAction by viewModel.swipeDownAction.collectAsState()
    val externalNewMediaStrategy by viewModel.externalNewMediaStrategy.collectAsState()
    val deleteMode by viewModel.deleteMode.collectAsState()
    val moveMode by viewModel.moveMode.collectAsState()
    val trashCount by viewModel.trashCount.collectAsState()
    val moveHistoryTotalCount by viewModel.moveHistoryTotalCount.collectAsState()
    val moveHistoryActiveCount by viewModel.moveHistoryActiveCount.collectAsState()
    val addFavoriteToTargetByDefault by viewModel.addFavoriteToTargetByDefault.collectAsState()
    val hintOnExistingFolderName by viewModel.hintOnExistingFolderName.collectAsState()
    val pathOptions = viewModel.standardAlbumDirectories
    val defaultVideoSpeed by viewModel.defaultVideoSpeed.collectAsState()
    val screenshotDeletesVideo by viewModel.screenshotDeletesVideo.collectAsState()
    val screenshotJpegQuality by viewModel.screenshotJpegQuality.collectAsState()
    val showConfirmDangerous by viewModel.showConfirmDangerousOperations.collectAsState()
    val showConfirmGeneral by viewModel.showConfirmGeneralOperations.collectAsState()
    val unselectAllInSearchScope by viewModel.unselectAllInSearchScope.collectAsState()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val configuration = LocalConfiguration.current

    // Fix 4: paint the cached indexing numbers on entry; measuring only happens on demand.
    LaunchedEffect(Unit) {
        viewModel.ensureIndexingStatusLoaded()
    }

    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let { message ->
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
            viewModel.toastMessageShown()
        }
    }

    // Hoist the string resource to avoid calling it inside the callback
    val defaultExportFilename = stringResource(R.string.export_filename_default)
    val exportFavoritesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { viewModel.exportTargetFavorites(it) }
    }

    val importFavoritesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importTargetFavorites(it) }
    }

    val isGestureMode = rememberIsUsingGestureNavigation()
    val supportsDynamicColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var showAboutSortMediaDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.isSearchActive) {
        if (uiState.isSearchActive) {
            focusRequester.requestFocus()
            keyboardController?.show()
        } else {
            keyboardController?.hide()
        }
    }

    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED

    AmbientBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    ),
                    title = {
                        if (uiState.isSearchActive) {
                            TextField(
                                value = uiState.searchQuery,
                                onValueChange = viewModel::onSearchQueryChanged,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester),
                                placeholder = { Text(stringResource(R.string.search_settings_placeholder)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    disabledContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    disabledIndicatorColor = Color.Transparent
                                )
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.settings),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateUp) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.navigate_back)
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::toggleSearch) {
                            Icon(
                                imageVector = if (uiState.isSearchActive) Icons.Default.Clear else Icons.Default.Search,
                                contentDescription = if (uiState.isSearchActive) stringResource(R.string.close_search) else stringResource(R.string.search_settings_icon_desc)
                            )
                        }
                    }
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { paddingValues ->
            val settingSections = remember {
                listOf(
                    SettingSection(
                        titleRes = R.string.appearance_section_title,
                        items = listOf(
                            SettingContent(
                                titleRes = R.string.language_title,
                                keywords = listOf("translation", "it", "en"),
                                icon = Icons.Default.Language,
                                iconTint = { MaterialTheme.colorScheme.primary }
                            ) {
                                ExposedDropdownMenu(
                                    titleRes = R.string.language_title,
                                    descriptionRes = R.string.language_desc,
                                    options = AppLocale.entries,
                                    selectedOption = currentLocale,
                                    onOptionSelected = { viewModel.setAppLocale(it) },
                                    getDisplayName = { getAppLocaleDisplayName(it) })
                            },
                            SettingContent(
                                titleRes = R.string.theme_title,
                                keywords = listOf("dark", "light", "amoled", "system"),
                                icon = Icons.Default.DarkMode,
                                iconTint = { Color(0xFF6366F1) }
                            ) {
                                ExposedDropdownMenu(
                                    titleRes = R.string.theme_title,
                                    descriptionRes = getThemeDescriptionRes(currentTheme),
                                    options = AppTheme.entries,
                                    selectedOption = currentTheme,
                                    onOptionSelected = { viewModel.setTheme(it) },
                                    getDisplayName = { getThemeDisplayName(it) })
                            },
                            SettingContent(
                                titleRes = R.string.dynamic_colors_title,
                                keywords = listOf("system theme", "material you"),
                                icon = Icons.Default.AutoAwesome,
                                iconTint = { MaterialTheme.semanticColors.accentCyan }
                            ) {
                                val desc = if (supportsDynamicColors) stringResource(R.string.dynamic_colors_desc) else stringResource(R.string.dynamic_colors_req_android_12)
                                SettingSwitch(
                                    titleRes = R.string.dynamic_colors_title,
                                    description = desc,
                                    checked = useDynamicColors,
                                    onCheckedChange = { viewModel.setUseDynamicColors(it) },
                                    enabled = supportsDynamicColors
                                )
                            },
                            SettingContent(
                                titleRes = R.string.accent_color_title,
                                keywords = listOf("customize colors"),
                                icon = Icons.Default.Palette,
                                iconTint = { MaterialTheme.colorScheme.primary },
                                isVisible = { !useDynamicColors || !supportsDynamicColors }
                            ) {
                                AccentColorSetting(
                                    currentAccentKey = accentColorKey,
                                    onClick = viewModel::showAccentColorDialog
                                )
                            },
                            SettingContent(
                                titleRes = R.string.compact_folder_view_title,
                                keywords = listOf("list style"),
                                icon = Icons.Default.ViewCompact,
                                iconTint = { MaterialTheme.colorScheme.secondary }
                            ) {
                                SettingSwitch(
                                    titleRes = R.string.compact_folder_view_title,
                                    descriptionRes = R.string.compact_folder_view_desc,
                                    checked = compactFolderView,
                                    onCheckedChange = { viewModel.setCompactFolderView(it) })
                            },
                            SettingContent(
                                titleRes = R.string.hide_media_filename_title,
                                keywords = listOf("overlay"),
                                icon = Icons.Default.VisibilityOff,
                                iconTint = { MaterialTheme.colorScheme.secondary }
                            ) {
                                SettingSwitch(
                                    titleRes = R.string.hide_media_filename_title,
                                    descriptionRes = R.string.hide_media_filename_desc,
                                    checked = hideFilename,
                                    onCheckedChange = { viewModel.setHideFilename(it) })
                            },
                            SettingContent(
                                titleRes = R.string.folder_bar_layout_title,
                                keywords = listOf("horizontal", "vertical", "scrolling"),
                                icon = Icons.Default.ViewAgenda,
                                iconTint = { MaterialTheme.semanticColors.move }
                            ) {
                                ExposedDropdownMenu(
                                    titleRes = R.string.folder_bar_layout_title,
                                    descriptionRes = R.string.folder_bar_layout_desc,
                                    options = FolderBarLayout.entries,
                                    selectedOption = folderBarLayout,
                                    onOptionSelected = { viewModel.setFolderBarLayout(it) },
                                    getDisplayName = { layout ->
                                        when (layout) {
                                            FolderBarLayout.HORIZONTAL -> stringResource(R.string.layout_horizontal)
                                            FolderBarLayout.VERTICAL -> stringResource(R.string.layout_vertical)
                                        }
                                    })
                            },
                            SettingContent(
                                titleRes = R.string.reset_action_bar_layout_title,
                                keywords = listOf("button", "order", "action bar", "restore"),
                                icon = Icons.Default.RestartAlt,
                                iconTint = { MaterialTheme.semanticColors.warning }
                            ) {
                                ResetActionBarLayoutSetting(viewModel)
                            },
                        )
                    ),
                    SettingSection(
                        titleRes = R.string.behavior_section_title,
                        items = listOf(
                            SettingContent(
                                titleRes = R.string.swipe_sensitivity_title,
                                keywords = listOf("low", "medium", "high"),
                                icon = Icons.Default.TouchApp,
                                iconTint = { MaterialTheme.colorScheme.primary }
                            ) {
                                ExposedDropdownMenu(
                                    titleRes = R.string.swipe_sensitivity_title,
                                    descriptionRes = R.string.swipe_sensitivity_desc,
                                    options = SwipeSensitivity.entries,
                                    selectedOption = swipeSensitivity,
                                    onOptionSelected = { viewModel.setSwipeSensitivity(it) },
                                    getDisplayName = { getSwipeSensitivityDisplayName(it) })
                            },
                            SettingContent(
                                titleRes = R.string.swipe_down_action_title,
                                keywords = listOf("gesture", "shortcut", "edit", "skip", "add folder", "share", "open"),
                                icon = Icons.Default.SwipeDown,
                                iconTint = { MaterialTheme.semanticColors.accentCyan }
                            ) {
                                ExposedDropdownMenu(
                                    titleRes = R.string.swipe_down_action_title,
                                    descriptionRes = R.string.swipe_down_action_desc,
                                    options = SwipeDownAction.entries,
                                    selectedOption = swipeDownAction,
                                    onOptionSelected = { viewModel.setSwipeDownAction(it) },
                                    getDisplayName = { getSwipeDownActionDisplayName(it) }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.full_screen_swipe_title,
                                keywords = listOf("gesture area", "background"),
                                icon = Icons.Default.OpenInFull,
                                iconTint = { Color(0xFF6366F1) }
                            ) {
                                SettingSwitch(
                                    titleRes = R.string.full_screen_swipe_title,
                                    descriptionRes = R.string.full_screen_swipe_desc,
                                    checked = fullScreenSwipe,
                                    onCheckedChange = { viewModel.setFullScreenSwipe(it) })
                            },
                            SettingContent(
                                titleRes = R.string.default_video_speed_title,
                                keywords = listOf("playback"),
                                icon = Icons.Default.Speed,
                                iconTint = { Color(0xFF8B5CF6) }
                            ) {
                                val videoSpeedOptions = listOf(1.0f, 1.5f, 2.0f)
                                ExposedDropdownMenu(
                                    titleRes = R.string.default_video_speed_title,
                                    descriptionRes = R.string.default_video_speed_desc,
                                    options = videoSpeedOptions,
                                    selectedOption = defaultVideoSpeed,
                                    onOptionSelected = { viewModel.setDefaultVideoSpeed(it) },
                                    getDisplayName = { speed -> "${speed}x" }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.screenshot_deletes_video_title,
                                keywords = listOf("screenshot also deletes original video"),
                                icon = Icons.Default.DeleteForever,
                                iconTint = { MaterialTheme.semanticColors.delete }
                            ) {
                                SettingSwitch(
                                    titleRes = R.string.screenshot_deletes_video_title,
                                    descriptionRes = R.string.screenshot_deletes_video_desc,
                                    checked = screenshotDeletesVideo,
                                    onCheckedChange = { viewModel.setScreenshotDeletesVideo(it) }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.screenshot_quality_title,
                                keywords = listOf("jpeg"),
                                icon = Icons.Default.HighQuality,
                                iconTint = { MaterialTheme.semanticColors.warning }
                            ) {
                                val qualityOptions = listOf("95", "90", "85", "75")
                                ExposedDropdownMenu(
                                    titleRes = R.string.screenshot_quality_title,
                                    descriptionRes = R.string.screenshot_quality_desc,
                                    options = qualityOptions,
                                    selectedOption = screenshotJpegQuality,
                                    onOptionSelected = { viewModel.setScreenshotJpegQuality(it) },
                                    getDisplayName = { quality ->
                                        when(quality) {
                                            "95" -> stringResource(R.string.quality_high)
                                            "90" -> stringResource(R.string.quality_good)
                                            "85" -> stringResource(R.string.quality_balanced)
                                            "75" -> stringResource(R.string.quality_low)
                                            else -> quality
                                        }
                                    }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.invert_swipe_title,
                                keywords = listOf("left", "right", "keep", "delete"),
                                icon = Icons.Default.SwapHoriz,
                                iconTint = { Color(0xFFEA580C) }
                            ) {
                                SettingSwitch(
                                    titleRes = R.string.invert_swipe_title,
                                    descriptionRes = R.string.invert_swipe_desc,
                                    checked = invertSwipe,
                                    onCheckedChange = { viewModel.setInvertSwipe(it) })
                            },
                            SettingContent(
                                titleRes = R.string.merge_keep_skip_title,
                                keywords = listOf("skip", "keep", "merge", "combined", "progress"),
                                icon = Icons.Default.MergeType,
                                iconTint = { MaterialTheme.semanticColors.keep }
                            ) {
                                SettingSwitch(
                                    titleRes = R.string.merge_keep_skip_title,
                                    descriptionRes = R.string.merge_keep_skip_desc,
                                    checked = mergeKeepAndSkip,
                                    onCheckedChange = { viewModel.setMergeKeepAndSkip(it) })
                            },
                            SettingContent(
                                titleRes = R.string.default_album_location_title,
                                keywords = listOf("pictures", "dcim", "movies", "custom folder"),
                                icon = Icons.Default.Folder,
                                iconTint = { MaterialTheme.semanticColors.move }
                            ) {
                                DefaultAlbumLocationSetting(viewModel, defaultPath, pathOptions)
                            },
                            SettingContent(
                                titleRes = R.string.remember_organized_media_title,
                                keywords = listOf("remember organized media", "skip media", "reset history"),
                                icon = Icons.Default.History,
                                iconTint = { MaterialTheme.semanticColors.accentCyan }
                            ) {
                                RememberMediaSetting(viewModel, rememberProcessedMedia)
                            },
                            SettingContent(
                                titleRes = R.string.external_new_media_title,
                                keywords = listOf("new photos", "external", "camera", "wechat", "auto append", "manual"),
                                icon = Icons.Default.NewReleases,
                                iconTint = { MaterialTheme.colorScheme.primary }
                            ) {
                                ExposedDropdownMenu(
                                    titleRes = R.string.external_new_media_title,
                                    descriptionRes = R.string.external_new_media_desc,
                                    options = ExternalNewMediaStrategy.entries,
                                    selectedOption = externalNewMediaStrategy,
                                    onOptionSelected = { viewModel.setExternalNewMediaStrategy(it) },
                                    getDisplayName = { getExternalNewMediaStrategyDisplayName(it) }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.delete_mode_title,
                                keywords = listOf("delete", "trash", "recycle bin", "remove", "permanent", "system trash", "删除", "回收站", "彻底删除", "永久删除", "系统回收站", "云同步", "小米"),
                                icon = Icons.Default.Delete,
                                iconTint = { MaterialTheme.semanticColors.delete }
                            ) {
                                DeleteModeSetting(viewModel, deleteMode)
                            },
                            SettingContent(
                                titleRes = R.string.move_mode_title,
                                keywords = listOf("move", "move method", "xiaomi", "mi cloud", "cloud sync", "duplicate", "copy", "silent", "atomic", "移动", "小米", "云同步", "重复", "副本", "原子移动", "静默"),
                                icon = Icons.AutoMirrored.Filled.DriveFileMove,
                                iconTint = { MaterialTheme.semanticColors.keep }
                            ) {
                                MoveModeSetting(viewModel, moveMode)
                            },
                            SettingContent(
                                titleRes = R.string.trace_status_title,
                                keywords = listOf("trace", "acg", "image tracer", "acgtracer", "source", "溯源", "识图", "图片溯源", "伴侣应用"),
                                icon = Icons.Default.Search,
                                iconTint = { MaterialTheme.semanticColors.accentCyan }
                            ) {
                                val tracerInstalled = remember(context) {
                                    val spec = (AcgTraceIntentContract.planTrace(
                                        displayName = "probe.jpg",
                                        streamUri = "content://probe/0",
                                        mimeType = "image/jpeg",
                                        isVideo = false
                                    ) as? AcgTraceIntentContract.Plan.Ready)?.spec
                                    spec != null && AcgTraceTargetResolver.isTracerAvailable(context, spec)
                                }
                                val semantics = MaterialTheme.semanticColors
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.trace_status_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SemanticTagPill(
                                            text = stringResource(
                                                if (tracerInstalled) R.string.trace_status_badge_ready
                                                else R.string.trace_status_badge_missing
                                            ),
                                            containerColor = if (tracerInstalled) semantics.keepContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                                            contentColor = if (tracerInstalled) semantics.onKeepContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(
                                            if (tracerInstalled) R.string.trace_status_installed
                                            else R.string.trace_status_not_installed
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            SettingContent(
                                titleRes = R.string.trash_title,
                                keywords = listOf("trash", "recycle bin", "restore", "recover", "deleted", "回收站", "还原", "恢复", "垃圾桶"),
                                icon = Icons.Default.DeleteSweep,
                                iconTint = { MaterialTheme.semanticColors.warning }
                            ) {
                                SettingsItem(
                                    title = stringResource(R.string.trash_title),
                                    summary = if (trashCount > 0) {
                                        pluralStringResource(R.plurals.trash_entry_summary_count, trashCount, trashCount)
                                    } else {
                                        stringResource(R.string.trash_entry_summary_empty)
                                    },
                                    onClick = onNavigateToTrash
                                )
                            },
                            SettingContent(
                                titleRes = R.string.move_history_title,
                                keywords = listOf("move", "history", "undo", "revert", "restore", "移动历史", "移动记录", "撤回", "移回"),
                                icon = Icons.Default.History,
                                iconTint = { MaterialTheme.semanticColors.move }
                            ) {
                                SettingsItem(
                                    title = stringResource(R.string.move_history_title),
                                    summary = if (moveHistoryTotalCount > 0) {
                                        pluralStringResource(
                                            R.plurals.move_history_entry_summary_count,
                                            moveHistoryTotalCount,
                                            moveHistoryTotalCount,
                                            moveHistoryActiveCount
                                        )
                                    } else {
                                        stringResource(R.string.move_history_entry_summary_empty)
                                    },
                                    onClick = onNavigateToMoveHistory
                                )
                            },
                        )
                    ),
                    SettingSection(
                        titleRes = R.string.advanced_section_title,
                        items = listOf(
                            SettingContent(
                                titleRes = R.string.media_indexing_status_title,
                                keywords = listOf("mediastore", "scan"),
                                icon = null
                            ) {
                                MediaIndexingStatusItem(
                                    status = uiState.indexingStatus,
                                    checkedAtMillis = uiState.indexingStatusCheckedAt,
                                    isStatusLoading = uiState.isIndexingStatusLoading,
                                    isScanning = uiState.isIndexing,
                                    onRefresh = viewModel::refreshIndexingStatus,
                                    onScan = viewModel::triggerFullScan
                                )
                            },
                            SettingContent(
                                titleRes = R.string.export_target_favorites_title,
                                keywords = listOf("save", "backup"),
                                icon = Icons.Default.Upload,
                                iconTint = { MaterialTheme.semanticColors.keep }
                            ) {
                                SettingsItem(
                                    title = stringResource(R.string.export_target_favorites_title),
                                    summary = stringResource(R.string.export_target_favorites_desc),
                                    onClick = { exportFavoritesLauncher.launch(defaultExportFilename) }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.import_target_favorites_title,
                                keywords = listOf("load", "restore"),
                                icon = Icons.Default.Download,
                                iconTint = { MaterialTheme.semanticColors.move }
                            ) {
                                SettingsItem(
                                    title = stringResource(R.string.import_target_favorites_title),
                                    summary = stringResource(R.string.import_target_favorites_desc),
                                    onClick = { importFavoritesLauncher.launch(arrayOf("application/json", "text/plain")) }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.confirm_dangerous_operations_title,
                                keywords = listOf("confirmation", "dangerous", "reset history"),
                                icon = Icons.Default.Shield,
                                iconTint = { MaterialTheme.semanticColors.delete }
                            ) {
                                SettingSwitch(
                                    titleRes = R.string.confirm_dangerous_operations_title,
                                    descriptionRes = R.string.confirm_dangerous_operations_desc,
                                    checked = showConfirmDangerous,
                                    onCheckedChange = { viewModel.setShowConfirmDangerousOperations(it) }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.confirm_general_operations_title,
                                keywords = listOf("confirmation", "mark as sorted", "forget folder"),
                                icon = Icons.Default.VerifiedUser,
                                iconTint = { MaterialTheme.semanticColors.warning }
                            ) {
                                SettingSwitch(
                                    titleRes = R.string.confirm_general_operations_title,
                                    descriptionRes = R.string.confirm_general_operations_desc,
                                    checked = showConfirmGeneral,
                                    onCheckedChange = { viewModel.setShowConfirmGeneralOperations(it) }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.reset_dialog_warnings_title,
                                keywords = listOf("confirmation"),
                                icon = Icons.Default.Warning,
                                iconTint = { Color(0xFFEA580C) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.resetDialogWarnings() },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.reset_dialog_warnings_title),
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = stringResource(R.string.reset_dialog_warnings_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        )
                    ),
                    SettingSection(
                        titleRes = R.string.help_support_section_title,
                        items = listOf(
                            SettingContent(
                                titleRes = R.string.onboarding_tutorial_title,
                                keywords = listOf("replay", "help"),
                                icon = Icons.Default.School,
                                iconTint = { MaterialTheme.semanticColors.accentCyan }
                            ) {
                                Column {
                                    Text(stringResource(R.string.onboarding_tutorial_title), style = MaterialTheme.typography.titleMedium)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        stringResource(R.string.onboarding_tutorial_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { viewModel.resetOnboarding() },
                                        shape = CircleShape,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(stringResource(R.string.replay_tutorial_button))
                                    }
                                }
                            }
                        )
                    ),
                    SettingSection(
                        titleRes = R.string.about_section_title,
                        items = listOf(
                            SettingContent(
                                titleRes = R.string.about_cleansweep_title,
                                keywords = listOf("info", "version", "build"),
                                icon = null
                            ) {
                                val versionString = viewModel.appVersion
                                val copyMessage = stringResource(R.string.app_version_copied, versionString)
                                AboutBrandShowcaseCard(
                                    versionString = versionString,
                                    onClick = { showAboutSortMediaDialog = true },
                                    onLongClickVersion = {
                                        scope.launch {
                                            val clipData = ClipData.newPlainText("label", versionString)
                                            val clipEntry = ClipEntry(clipData)
                                            clipboard.setClipEntry(clipEntry)
                                            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                                                android.widget.Toast.makeText(context, copyMessage, android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.github_summary,
                                keywords = listOf("source code"),
                                icon = Icons.Default.Code,
                                iconTint = { MaterialTheme.colorScheme.primary }
                            ) {
                                val uriHandler = LocalUriHandler.current
                                val url = stringResource(R.string.github_summary)
                                SettingsItem(
                                    title = stringResource(R.string.github_title),
                                    summary = url,
                                    onClick = { uriHandler.openUri("https://$url") }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.about_upstream_title,
                                keywords = listOf("upstream", "cleansweep", "credit"),
                                icon = Icons.Default.Info,
                                iconTint = { MaterialTheme.colorScheme.secondary }
                            ) {
                                val uriHandler = LocalUriHandler.current
                                SettingsItem(
                                    title = stringResource(R.string.about_upstream_title),
                                    summary = stringResource(R.string.about_upstream_summary),
                                    onClick = { uriHandler.openUri("https://github.com/LoopOtto/CleanSweep") }
                                )
                            },
                            SettingContent(
                                titleRes = R.string.about_license_title,
                                keywords = listOf("gpl", "license"),
                                icon = Icons.Default.Gavel,
                                iconTint = { MaterialTheme.semanticColors.warning }
                            ) {
                                SettingsItem(
                                    title = stringResource(R.string.about_license_title),
                                    summary = stringResource(R.string.about_license_summary),
                                    onClick = onNavigateToLibraries
                                )
                            },
                            SettingContent(
                                titleRes = R.string.open_source_licenses_title,
                                keywords = listOf("libraries"),
                                icon = Icons.Default.Description,
                                iconTint = { MaterialTheme.semanticColors.accentCyan }
                            ) {
                                SettingsItem(
                                    title = stringResource(R.string.open_source_licenses_title),
                                    summary = stringResource(R.string.open_source_licenses_desc),
                                    onClick = onNavigateToLibraries
                                )
                            }
                        )
                    )
                )
            }

            val resources = LocalResources.current
            val filteredSections = remember(debouncedSearchQuery, settingSections, configuration) {
                if (debouncedSearchQuery.isBlank()) {
                    settingSections
                } else {
                    settingSections.mapNotNull { section ->
                        val sectionTitle = resources.getString(section.titleRes)
                        val sectionTitleMatches = sectionTitle.contains(debouncedSearchQuery, ignoreCase = true)
                        val matchingItems = section.items.filter { item ->
                            val itemTitle = resources.getString(item.titleRes)
                            itemTitle.contains(debouncedSearchQuery, ignoreCase = true) ||
                                    item.keywords.any { it.contains(debouncedSearchQuery, ignoreCase = true) }
                        }
                        if (sectionTitleMatches || matchingItems.isNotEmpty()) {
                            section.copy(items = if (sectionTitleMatches) section.items else matchingItems)
                        } else {
                            null
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = if (isGestureMode) 20.dp else 48.dp)
            ) {
                filteredSections.forEachIndexed { sectionIndex, section ->
                    val visibleItems = section.items.filter { it.isVisible() }
                    if (visibleItems.isNotEmpty()) {
                        if (sectionIndex > 0) {
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(14.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(section.titleRes),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = if (isAmoled) MaterialTheme.semanticColors.amoledCardMuted else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = cardHairlineBorder(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                visibleItems.forEachIndexed { itemIndex, item ->
                                    if (item.icon != null) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            ColoredIconBadge(
                                                icon = item.icon,
                                                tint = item.iconTint?.invoke() ?: MaterialTheme.colorScheme.primary,
                                                size = 36.dp,
                                                iconSize = 18.dp,
                                                cornerRadius = 11.dp
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Box(modifier = Modifier.weight(1f)) {
                                                item.content()
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                        ) {
                                            item.content()
                                        }
                                    }
                                    if (itemIndex < visibleItems.lastIndex) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (filteredSections.isEmpty() && debouncedSearchQuery.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.no_settings_found, debouncedSearchQuery),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (uiState.showAccentColorDialog) {
        AccentColorDialog(
            currentAccentKey = accentColorKey,
            onDismiss = viewModel::dismissAccentColorDialog,
            onColorSelected = viewModel::setAccentColor
        )
    }

    if (showAboutSortMediaDialog) {
        AppDialog(
            onDismissRequest = { showAboutSortMediaDialog = false },
            title = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BrandAppIcon(
                        size = 56.dp,
                        contentDescription = stringResource(R.string.app_name)
                    )
                    Text(
                        text = stringResource(R.string.about_cleansweep_title),
                        style = MaterialTheme.typography.headlineSmall
                    )
                }
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Text(
                            text = "${stringResource(R.string.version_title)} ${viewModel.appVersion}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                    // Fix 8: state what the app is, where it came from and under which licence.
                    Text(
                        text = stringResource(R.string.about_app_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            },
            buttons = {
                TextButton(onClick = { showAboutSortMediaDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
    val missingFolders = uiState.missingImportedFolders
    if (missingFolders != null) {
        AppDialog(
            onDismissRequest = { viewModel.dismissMissingFoldersDialog() },
            title = { Text(stringResource(R.string.some_folders_not_found_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.some_folders_not_found_body))
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(modifier = Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState())) {
                        missingFolders.forEach { path ->
                            Text(".../${path.takeLast(35)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissMissingFoldersDialog() }) {
                    Text(stringResource(R.string.skip))
                }
                Button(onClick = { viewModel.createAndImportMissingFolders() }) {
                    Text(stringResource(R.string.create))
                }
            }
        )
    }

    if (uiState.showDefaultPathSearchDialog) {
        FolderSearchDialog(
            state = folderSearchState,
            title = stringResource(R.string.default_album_location_title),
            searchLabel = stringResource(R.string.search_hint) + "…",
            confirmButtonText = stringResource(R.string.confirm),
            autoConfirmOnSelection = false,
            onDismiss = viewModel::dismissFolderSearchDialog,
            onQueryChanged = viewModel.folderSearchManager::updateSearchQuery,
            onFolderSelected = viewModel::onPathSelected,
            onConfirm = viewModel::confirmDefaultPathSelection,
            onSearch = { scope.launch { viewModel.folderSearchManager.selectSingleResultOrSelf() } },
            formatListItemTitle = { formatPathForDisplay(it) }
        )
    }

    if (uiState.showForgetMediaSearchDialog) {
        FolderSearchDialog(
            state = folderSearchState,
            title = stringResource(R.string.forget_sorted_media_title),
            searchLabel = stringResource(R.string.search_hint) + "…",
            confirmButtonText = stringResource(R.string.forget_action),
            autoConfirmOnSelection = true,
            onDismiss = viewModel::dismissFolderSearchDialog,
            onQueryChanged = viewModel.folderSearchManager::updateSearchQuery,
            onFolderSelected = { path -> viewModel.forgetSortedMediaInFolder(path) },
            onConfirm = { /* Not needed here */ },
            onSearch = { scope.launch { viewModel.folderSearchManager.selectSingleResultOrSelf() } },
            formatListItemTitle = { formatPathForDisplay(it) }
        )
    }

    if (uiState.showConfirmForgetFolderDialog) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("forgetFolder") },
            showDontAskAgain = true,
            dontAskAgainChecked = uiState.dontAskAgainForgetFolder,
            onDontAskAgainChanged = { isChecked -> viewModel.onDontAskAgainChanged("forgetFolder", isChecked) },
            title = { Text(stringResource(R.string.forget_confirm_title)) },
            text = { Text(stringResource(R.string.forget_confirm_body, File(uiState.folderToForget ?: "").name)) },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("forgetFolder") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmForgetSortedMediaInFolder) { Text(stringResource(R.string.confirm)) }
            }
        )
    }

    if (uiState.showResetDialogsConfirmation) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("resetWarnings") },
            title = { Text(stringResource(R.string.reset_all_warnings_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    stringResource(R.string.reset_all_warnings_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("resetWarnings") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmResetDialogWarnings) { Text(stringResource(R.string.reset)) }
            }
        )
    }

    if (uiState.showResetHistoryConfirmation) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("resetHistory") },
            showDontAskAgain = true,
            dontAskAgainChecked = uiState.dontAskAgainResetHistory,
            onDontAskAgainChanged = { viewModel.onDontAskAgainChanged("resetHistory", it) },
            title = { Text(stringResource(R.string.reset_history_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    stringResource(R.string.reset_history_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("resetHistory") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmResetHistory) { Text(stringResource(R.string.reset)) }
            }
        )
    }

    if (uiState.showResetSourceFavoritesConfirmation) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("resetSource") },
            showDontAskAgain = true,
            dontAskAgainChecked = uiState.dontAskAgainResetSourceFavorites,
            onDontAskAgainChanged = { viewModel.onDontAskAgainChanged("resetSource", it) },
            title = { Text(stringResource(R.string.reset_source_favs_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    stringResource(R.string.reset_source_favs_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("resetSource") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmClearSourceFavorites) { Text(stringResource(R.string.reset)) }
            }
        )
    }

    if (uiState.showResetTargetFavoritesConfirmation) {
        AppDialog(
            onDismissRequest = { viewModel.dismissDialog("resetTarget") },
            showDontAskAgain = true,
            dontAskAgainChecked = uiState.dontAskAgainResetTargetFavorites,
            onDontAskAgainChanged = { viewModel.onDontAskAgainChanged("resetTarget", it) },
            title = { Text(stringResource(R.string.reset_target_favs_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    stringResource(R.string.reset_target_favs_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = { viewModel.dismissDialog("resetTarget") }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = viewModel::confirmClearTargetFavorites) { Text(stringResource(R.string.reset)) }
            }
        )
    }
}

private fun formatPathForDisplay(path: String): Pair<String, String> {
    val file = File(path)
    val name = file.name
    val parentPath = file.parent?.replace("/storage/emulated/0", "") ?: ""
    val displayParent = if (parentPath.length > 30) "...${parentPath.takeLast(27)}" else parentPath
    return Pair(name, displayParent)
}
/**
 * Fix 4: "last checked" is only informative to the minute, so a compact local time is enough and
 * avoids pulling in a date formatter for the rare cross-day case, which still reads correctly.
 */
private fun formatCheckedAt(millis: Long): String {
    val calendar = java.util.Calendar.getInstance()
    calendar.timeInMillis = millis
    return String.format(
        java.util.Locale.US,
        "%02d:%02d",
        calendar.get(java.util.Calendar.HOUR_OF_DAY),
        calendar.get(java.util.Calendar.MINUTE)
    )
}

@Composable
private fun MediaIndexingStatusItem(
    status: DetailedIndexingStatus?,
    checkedAtMillis: Long?,
    isStatusLoading: Boolean,
    isScanning: Boolean,
    onRefresh: () -> Unit,
    onScan: () -> Unit
) {
    val statusText = when {
        isScanning -> stringResource(R.string.indexing_status_scanning)
        isStatusLoading -> stringResource(R.string.indexing_status_loading)
        status == null -> stringResource(R.string.indexing_status_initial)
        else -> {
            val percentage = if (status.total > 0) (status.indexed.toDouble() / status.total * 100) else 100.0
            val formattedPercentage = String.format(java.util.Locale.US, "%.1f%%", percentage)
            val totalFormatted = NumberFormat.getInstance().format(status.total)
            val indexedFormatted = NumberFormat.getInstance().format(status.indexed)
            stringResource(R.string.indexing_status_format, indexedFormatted, totalFormatted, formattedPercentage)
        }
    }

    val supportingText = if (status != null && !isScanning && !isStatusLoading) {
        if (status.total > status.indexed) {
            val unindexedTotal = status.unindexedUserFiles + status.unindexedHiddenFiles
            val breakdown = stringResource(R.string.indexing_status_breakdown, status.unindexedUserFiles, status.unindexedHiddenFiles)
            pluralStringResource(R.plurals.indexing_status_unindexed_count, unindexedTotal, unindexedTotal) + "\n$breakdown"
        } else {
            stringResource(R.string.indexing_status_all_indexed)
        }
    } else null

    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(stringResource(R.string.media_indexing_status_title)) },
        supportingContent = {
            Column {
                Text(statusText)
                if (supportingText != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status != null && status.total > status.indexed)
                            MaterialTheme.colorScheme.primary
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // Fix 4: the numbers may come from a cached scan, so show how old they are instead
                // of silently re-reading MediaStore every time the page opens.
                if (checkedAtMillis != null && !isStatusLoading && !isScanning) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(
                            R.string.indexing_status_checked_at,
                            formatCheckedAt(checkedAtMillis)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        leadingContent = {
            if (isStatusLoading || isScanning) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            } else {
                Icon(Icons.Default.Info, contentDescription = null)
            }
        },
        trailingContent = {
            IconButton(
                onClick = {
                    if (status != null && status.total > status.indexed) {
                        onScan()
                    } else {
                        onRefresh()
                    }
                },
                enabled = !isScanning && !isStatusLoading
            ) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh_scan_icon_desc))
            }
        }
    )
}

@Composable
private fun AboutBrandShowcaseCard(
    versionString: String,
    onClick: () -> Unit,
    onLongClickVersion: () -> Unit
) {
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED
    val semantics = MaterialTheme.semanticColors
    val cardBrush = if (isAmoled) {
        Brush.linearGradient(colors = listOf(MaterialTheme.semanticColors.amoledHeroStart, Color.Black))
    } else {
        Brush.linearGradient(
            colors = listOf(
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                MaterialTheme.colorScheme.surfaceContainer,
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f)
            )
        )
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        border = cardHairlineBorder(emphasized = true, accentColor = MaterialTheme.colorScheme.primary),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { onLongClickVersion() }
                )
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cardBrush)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(70.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                                Color.Transparent
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                BrandAppIcon(
                    size = 56.dp,
                    cornerRadius = 15.dp,
                    contentDescription = stringResource(R.string.app_name)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    SemanticTagPill(
                        text = "v$versionString",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.about_brand_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.about_tap_to_copy_version),
                    style = MaterialTheme.typography.labelSmall,
                    color = semantics.accentCyan
                )
            }
        }
    }
}

@Composable
private fun AccentColorSetting(
    currentAccentKey: String,
    onClick: () -> Unit
) {
    val currentAccent = predefinedAccentColors.find { it.key == currentAccentKey }
        ?: predefinedAccentColors.first()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.accent_color_title), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = currentAccent.displayName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentColorDialog(
    currentAccentKey: String,
    onDismiss: () -> Unit,
    onColorSelected: (String) -> Unit
) {
    var localSelectedKey by remember { mutableStateOf(currentAccentKey) }
    val isDark = isSystemInDarkTheme()

    val selectedAccent = predefinedAccentColors.find { it.key == localSelectedKey }
        ?: predefinedAccentColors.first()

    fun Color.toHexString(): String {
        return String.format("#%06X", (0xFFFFFF and this.toArgb()))
    }

    val selectedColorForHex = if (isDark) selectedAccent.darkColor else selectedAccent.lightColor

    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.customize_colors_title), style = MaterialTheme.typography.headlineSmall) },
        text = {
            val gradientColors = remember(isDark) {
                predefinedAccentColors.map { if (isDark) it.darkColor else it.lightColor }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    predefinedAccentColors.forEach { accent ->
                        val swatchColor = if (isDark) accent.darkColor else accent.lightColor
                        val isSelected = accent.key == localSelectedKey
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Black.copy(alpha = 0.2f),
                                    shape = CircleShape
                                )
                                .clickable { localSelectedKey = accent.key },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = if (isDark) Color.Black else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                androidx.compose.foundation.Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clip(CircleShape)
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                                val index = (fraction * (gradientColors.size - 1)).roundToInt()
                                localSelectedKey = predefinedAccentColors[index].key
                            }
                        }
                ) {
                    drawRoundRect(
                        brush = Brush.linearGradient(colors = gradientColors),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx())
                    )

                    val selectedIndex = predefinedAccentColors.indexOfFirst { it.key == localSelectedKey }
                    if (selectedIndex != -1) {
                        val positionFraction = selectedIndex.toFloat() / (gradientColors.size - 1).toFloat()
                        val indicatorX = (size.width * positionFraction).coerceIn(10.dp.toPx(), size.width - 10.dp.toPx())

                        drawCircle(
                            color = Color.White,
                            radius = 9.dp.toPx(),
                            center = Offset(indicatorX, size.height / 2)
                        )
                        drawCircle(
                            color = gradientColors[selectedIndex],
                            radius = 5.5.dp.toPx(),
                            center = Offset(indicatorX, size.height / 2)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = selectedAccent.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    SemanticTagPill(
                        text = selectedColorForHex.toHexString(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(onClick = { onColorSelected(localSelectedKey) }) {
                Text(stringResource(R.string.ok))
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ExposedDropdownMenu(
    titleRes: Int,
    descriptionRes: Int,
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    getDisplayName: @Composable (T) -> String,
    /**
     * Optional supporting line under each menu option.
     *
     * The delete-mode and move-mode pickers use it to spell out the cloud-sync consequence right
     * where the user picks, instead of after they have already discovered the hard way that a
     * "deleted" photo came back.
     */
    getOptionDescription: (@Composable (T) -> String)? = null,
    recommendedOption: T? = null
) {
    var expanded by remember { mutableStateOf(false) }
    val semantics = MaterialTheme.semanticColors
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
            if (recommendedOption != null && selectedOption == recommendedOption) {
                SemanticTagPill(
                    text = stringResource(R.string.badge_recommended),
                    containerColor = semantics.keepContainer,
                    contentColor = semantics.onKeepContainer
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(descriptionRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded }
        ) {
            OutlinedTextField(
                modifier = Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true)
                    .fillMaxWidth(),
                readOnly = true,
                shape = RoundedCornerShape(14.dp),
                value = getDisplayName(selectedOption),
                onValueChange = {},
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) }
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(getDisplayName(option))
                                    if (recommendedOption != null && option == recommendedOption) {
                                        SemanticTagPill(
                                            text = stringResource(R.string.badge_recommended),
                                            containerColor = semantics.keepContainer,
                                            contentColor = semantics.onKeepContainer
                                        )
                                    }
                                }
                                if (getOptionDescription != null) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = getOptionDescription(option),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        onClick = {
                            onOptionSelected(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ExposedDropdownMenu(
    titleRes: Int,
    description: String,
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    getDisplayName: @Composable (T) -> String
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(text = stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded }
        ) {
            OutlinedTextField(
                modifier = Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true)
                    .fillMaxWidth(),
                readOnly = true,
                shape = RoundedCornerShape(14.dp),
                value = getDisplayName(selectedOption),
                onValueChange = {},
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) }
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(getDisplayName(option)) },
                        onClick = {
                            onOptionSelected(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingSwitch(
    titleRes: Int,
    descriptionRes: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(descriptionRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun SettingSwitch(
    titleRes: Int,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun DefaultAlbumLocationSetting(
    viewModel: SettingsViewModel,
    defaultPath: String,
    pathOptions: List<Pair<String, String>>
) {
    Column {
        Text(text = stringResource(R.string.default_album_location_title), style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.default_album_location_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            pathOptions.forEach { (name, path) ->
                FilterChip(
                    selected = defaultPath == path,
                    onClick = { viewModel.onDefaultAlbumPathChanged(path) },
                    shape = CircleShape,
                    label = {
                        Text(
                            text = name,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = { viewModel.showDefaultPathSearchDialog() },
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.search_custom_folder))
        }
        Spacer(modifier = Modifier.height(8.dp))
        val currentPathDisplay = if (defaultPath.isNotBlank()) {
            val standardOption = pathOptions.find { it.second == defaultPath }
            if (standardOption != null) stringResource(R.string.current_path_prefix, standardOption.first) else stringResource(R.string.current_path_prefix, ".../${defaultPath.takeLast(30)}")
        } else stringResource(R.string.no_default_folder_selected)
        Text(
            text = currentPathDisplay,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RememberMediaSetting(viewModel: SettingsViewModel, rememberProcessedMedia: Boolean) {
    Column {
        SettingSwitch(
            titleRes = R.string.remember_organized_media_title,
            descriptionRes = R.string.remember_organized_media_desc,
            checked = rememberProcessedMedia,
            onCheckedChange = { viewModel.setRememberProcessedMedia(it) }
        )
        AnimatedVisibility(visible = rememberProcessedMedia) {
            OutlinedButton(
                onClick = { viewModel.resetProcessedMediaIds() },
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Text(stringResource(R.string.reset_organized_media_history))
            }
        }
    }
}

@Composable
private fun ResetActionBarLayoutSetting(viewModel: SettingsViewModel) {
    Column {
        Text(stringResource(R.string.reset_action_bar_layout_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.reset_action_bar_layout_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = { viewModel.resetActionBarLayout() },
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.reset_action_bar_layout_title))
        }
    }
}

@Composable
private fun ForgetSortedMediaSetting(viewModel: SettingsViewModel) {
    Column {
        Text(stringResource(R.string.forget_sorted_media_folder_title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.forget_sorted_media_folder_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = { viewModel.showForgetMediaSearchDialog() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.select_folder_to_forget))
        }
    }
}

@Composable
private fun getAppLocaleDisplayName(locale: AppLocale): String {
    return when (locale) {
        AppLocale.SYSTEM -> stringResource(R.string.language_system)
        AppLocale.ENGLISH -> stringResource(R.string.language_english)
        AppLocale.CHINESE -> stringResource(R.string.language_chinese)
        AppLocale.ITALIAN -> stringResource(R.string.language_italian)
    }
}

@Composable
private fun getSwipeSensitivityDisplayName(sensitivity: SwipeSensitivity): String {
    return when (sensitivity) {
        SwipeSensitivity.LOW -> stringResource(R.string.sensitivity_low)
        SwipeSensitivity.MEDIUM -> stringResource(R.string.sensitivity_medium)
        SwipeSensitivity.HIGH -> stringResource(R.string.sensitivity_high)
    }
}

@Composable
private fun getSwipeDownActionDisplayName(action: SwipeDownAction): String {
    return when (action) {
        SwipeDownAction.NONE -> stringResource(R.string.action_none)
        SwipeDownAction.MOVE_TO_EDIT -> stringResource(R.string.move_to_to_edit)
        SwipeDownAction.SKIP_ITEM -> stringResource(R.string.skip_item)
        SwipeDownAction.ADD_TARGET_FOLDER -> stringResource(R.string.add_target_folder)
        SwipeDownAction.SHARE -> stringResource(R.string.share)
        SwipeDownAction.OPEN_WITH -> stringResource(R.string.open_with)
        SwipeDownAction.TRACE_SOURCE -> stringResource(R.string.trace_source)
    }
}

@Composable
private fun getExternalNewMediaStrategyDisplayName(strategy: ExternalNewMediaStrategy): String {
    return when (strategy) {
        ExternalNewMediaStrategy.AUTO_APPEND -> stringResource(R.string.external_new_media_auto_append)
        ExternalNewMediaStrategy.PROMPT_MANUAL -> stringResource(R.string.external_new_media_prompt_manual)
    }
}

/**
 * The move-mode picker (plan C-1).
 *
 * Sits right below the delete-mode picker and uses the same Material 3 dropdown shape, because the
 * two settings answer the same kind of question: "what may the system do behind my back?".
 *
 * The subtitle under each option is the whole point of the setting - "cloud-sync safe, one system
 * confirmation per batch" versus "no dialog at all, but a two-way cloud album may restore a
 * duplicate" - so it is shown as the row's supporting text instead of being hidden in a tooltip.
 */
@Composable
private fun MoveModeSetting(
    viewModel: SettingsViewModel,
    selectedMode: MoveMode
) {
    val semantics = MaterialTheme.semanticColors
    val isCloudSafe = selectedMode == MoveMode.MEDIA_STORE_ATOMIC
    Column {
        ExposedDropdownMenu(
            titleRes = R.string.move_mode_title,
            descriptionRes = R.string.move_mode_desc,
            options = MoveMode.entries,
            selectedOption = selectedMode,
            onOptionSelected = { viewModel.setMoveMode(it) },
            getDisplayName = { getMoveModeDisplayName(it) },
            getOptionDescription = { stringResource(getMoveModeDescriptionRes(it)) },
            recommendedOption = MoveMode.MEDIA_STORE_ATOMIC
        )
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (isCloudSafe) semantics.keepContainer.copy(alpha = 0.65f) else semantics.warningContainer.copy(alpha = 0.65f),
            border = BorderStroke(
                0.85.dp,
                (if (isCloudSafe) semantics.keep else semantics.warning).copy(alpha = 0.35f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                SemanticTagPill(
                    text = stringResource(if (isCloudSafe) R.string.badge_cloud_safe else R.string.badge_cloud_risk),
                    containerColor = if (isCloudSafe) semantics.keepContainer else semantics.warningContainer,
                    contentColor = if (isCloudSafe) semantics.onKeepContainer else semantics.onWarningContainer
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(getMoveModeDescriptionRes(selectedMode)),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isCloudSafe) semantics.onKeepContainer else semantics.onWarningContainer
                )
            }
        }
    }
}

@Composable
private fun getMoveModeDisplayName(mode: MoveMode): String {
    return when (mode) {
        MoveMode.MEDIA_STORE_ATOMIC -> stringResource(R.string.move_mode_media_store_atomic)
        MoveMode.DIRECT_FILE -> stringResource(R.string.move_mode_direct_file)
    }
}

private fun getMoveModeDescriptionRes(mode: MoveMode): Int {
    return when (mode) {
        MoveMode.MEDIA_STORE_ATOMIC -> R.string.move_mode_media_store_atomic_desc
        MoveMode.DIRECT_FILE -> R.string.move_mode_direct_file_desc
    }
}

@Composable
private fun getDeleteModeDisplayName(mode: DeleteMode): String {
    return when (mode) {
        DeleteMode.APP_TRASH -> stringResource(R.string.delete_mode_app_trash)
        DeleteMode.SYSTEM_TRASH -> stringResource(R.string.delete_mode_system_trash)
        DeleteMode.PERMANENT -> stringResource(R.string.delete_mode_permanent)
    }
}

/**
 * The cloud-sync consequence of each delete mode, shown as the picker's supporting text.
 *
 * These sentences are the whole point of the setting, exactly like the move-mode subtitles: "no
 * dialog but the cloud may restore it", "one dialog and the deletion sticks", "one dialog and it is
 * gone for good". Hiding them in a tooltip would leave the user to discover the difference by finding
 * a "deleted" photo back in the album.
 */
@StringRes
private fun getDeleteModeDescriptionRes(mode: DeleteMode): Int {
    return when (mode) {
        DeleteMode.APP_TRASH -> R.string.delete_mode_app_trash_desc
        DeleteMode.SYSTEM_TRASH -> R.string.delete_mode_system_trash_desc
        DeleteMode.PERMANENT -> R.string.delete_mode_permanent_desc
    }
}

/**
 * The delete-mode picker.
 *
 * Each option spells out its own consequence right in the menu row, because the difference
 * between "no dialog", "one Android dialog" and "gone forever" is the whole point of the setting -
 * and, since the Xiaomi cloud restore, so is whether a cloud album will undo the delete.
 */
@Composable
private fun DeleteModeSetting(
    viewModel: SettingsViewModel,
    selectedMode: DeleteMode
) {
    val systemBinAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    val semantics = MaterialTheme.semanticColors
    val isPermanent = selectedMode == DeleteMode.PERMANENT
    val isCloudSafe = selectedMode != DeleteMode.APP_TRASH
    val cardAccent = when (selectedMode) {
        DeleteMode.PERMANENT -> semantics.delete
        DeleteMode.SYSTEM_TRASH -> semantics.keep
        DeleteMode.APP_TRASH -> semantics.warning
    }
    val cardContainer = when (selectedMode) {
        DeleteMode.PERMANENT -> semantics.deleteContainer
        DeleteMode.SYSTEM_TRASH -> semantics.keepContainer
        DeleteMode.APP_TRASH -> semantics.warningContainer
    }
    val cardOnContainer = when (selectedMode) {
        DeleteMode.PERMANENT -> semantics.onDeleteContainer
        DeleteMode.SYSTEM_TRASH -> semantics.onKeepContainer
        DeleteMode.APP_TRASH -> semantics.onWarningContainer
    }
    Column {
        ExposedDropdownMenu(
            titleRes = R.string.delete_mode_title,
            descriptionRes = R.string.delete_mode_desc,
            options = DeleteMode.entries,
            selectedOption = selectedMode,
            onOptionSelected = { viewModel.setDeleteMode(it) },
            getDisplayName = { getDeleteModeDisplayName(it) },
            getOptionDescription = { stringResource(getDeleteModeDescriptionRes(it)) },
            recommendedOption = if (systemBinAvailable) DeleteMode.SYSTEM_TRASH else DeleteMode.APP_TRASH
        )
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = cardContainer.copy(alpha = 0.65f),
            border = BorderStroke(0.85.dp, cardAccent.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SemanticTagPill(
                        text = stringResource(if (isCloudSafe) R.string.badge_cloud_safe else R.string.badge_cloud_risk),
                        containerColor = if (isCloudSafe) semantics.keepContainer else semantics.warningContainer,
                        contentColor = if (isCloudSafe) semantics.onKeepContainer else semantics.onWarningContainer
                    )
                    if (isPermanent) {
                        SemanticTagPill(
                            text = stringResource(R.string.badge_irreversible),
                            containerColor = semantics.deleteContainer,
                            contentColor = semantics.onDeleteContainer
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(getDeleteModeDescriptionRes(selectedMode)),
                    style = MaterialTheme.typography.bodySmall,
                    color = cardOnContainer
                )
            }
        }
        // A system-backed mode that the running release cannot offer would otherwise look chosen
        // while the pipeline silently uses the app bin; say so instead of failing quietly.
        if (!systemBinAvailable && selectedMode != DeleteMode.APP_TRASH) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.delete_mode_unavailable_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun getFolderNameLayoutDisplayName(layout: FolderNameLayout): String {
    return when (layout) {
        FolderNameLayout.ABOVE -> stringResource(R.string.folder_name_layout_above)
        FolderNameLayout.BELOW -> stringResource(R.string.folder_name_layout_below)
        FolderNameLayout.HIDDEN -> stringResource(R.string.folder_name_layout_hidden)
    }
}

@Composable
private fun getThemeDisplayName(theme: AppTheme): String {
    return when (theme) {
        AppTheme.SYSTEM -> stringResource(R.string.theme_system_display)
        AppTheme.LIGHT -> stringResource(R.string.theme_light_display)
        AppTheme.DARK -> stringResource(R.string.theme_dark_display)
        AppTheme.DARKER -> stringResource(R.string.theme_darker_display)
        AppTheme.AMOLED -> stringResource(R.string.theme_amoled_display)
    }
}

@Composable
private fun getThemeDescriptionRes(theme: AppTheme): Int {
    return when (theme) {
        AppTheme.SYSTEM -> R.string.theme_system_desc
        AppTheme.LIGHT -> R.string.theme_light_desc
        AppTheme.DARK -> R.string.theme_dark_desc
        AppTheme.DARKER -> R.string.theme_darker_desc
        AppTheme.AMOLED -> R.string.theme_amoled_desc
    }
}

@Composable
private fun getFolderSelectionModeDisplayName(mode: FolderSelectionMode): String {
    return when (mode) {
        FolderSelectionMode.ALL -> stringResource(R.string.mode_all_folders)
        FolderSelectionMode.REMEMBER -> stringResource(R.string.mode_remember_previous)
        FolderSelectionMode.NONE -> stringResource(R.string.mode_none)
    }
}

@Composable
private fun getFolderSelectionModeDescriptionRes(mode: FolderSelectionMode): Int {
    return when (mode) {
        FolderSelectionMode.ALL -> R.string.desc_mode_all
        FolderSelectionMode.REMEMBER -> R.string.desc_mode_remember
        FolderSelectionMode.NONE -> R.string.desc_mode_none
    }
}

@Composable
private fun getAddFolderFocusTargetDisplayName(target: AddFolderFocusTarget): String {
    return when (target) {
        AddFolderFocusTarget.SEARCH_PATH -> stringResource(R.string.focus_search_path)
        AddFolderFocusTarget.FOLDER_NAME -> stringResource(R.string.focus_folder_name)
        AddFolderFocusTarget.NONE -> stringResource(R.string.action_none)
    }
}

@Composable
private fun getUnselectAllScopeDisplayName(scope: UnselectScanScope): String {
    return when (scope) {
        UnselectScanScope.GLOBAL -> stringResource(R.string.unselect_everything)
        UnselectScanScope.VISIBLE_ONLY -> stringResource(R.string.unselect_visible_only)
    }
}

@Composable
private fun getUnselectAllScopeDescriptionRes(scope: UnselectScanScope): Int {
    return when (scope) {
        UnselectScanScope.GLOBAL -> R.string.desc_unselect_global
        UnselectScanScope.VISIBLE_ONLY -> R.string.desc_unselect_visible
    }
}
