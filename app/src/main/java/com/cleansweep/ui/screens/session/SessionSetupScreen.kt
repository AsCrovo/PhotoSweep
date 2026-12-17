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

package com.cleansweep.ui.screens.session

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cleansweep.R
import com.cleansweep.domain.model.FolderDetails
import com.cleansweep.domain.model.MediaSortOrder
import com.cleansweep.ui.components.AmbientBackdrop
import com.cleansweep.ui.components.AppDialog
import com.cleansweep.ui.components.AppDropdownMenu
import com.cleansweep.ui.components.AppMenuDivider
import com.cleansweep.ui.components.FastScrollbar
import com.cleansweep.ui.components.FolderSearchDialog
import com.cleansweep.ui.components.RenameFolderDialog
import com.cleansweep.ui.screens.task.CreateTaskDialog
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import kotlinx.coroutines.launch
import java.io.File
import java.text.DecimalFormat
import kotlin.math.log10
import kotlin.math.pow

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SessionSetupScreen(
    windowSizeClass: WindowSizeClass,
    onStartSession: (List<String>) -> Unit,
    onNavigateToSettings: () -> Unit,
    onCreateTask: ((title: String, sortOrder: MediaSortOrder) -> Unit)? = null,
    viewModel: SessionSetupViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val folderSearchState by viewModel.folderSearchManager.state.collectAsState()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val searchAutofocusEnabled by viewModel.searchAutofocusEnabled.collectAsState()
    val context = LocalContext.current
    val isExpandedScreen = windowSizeClass.widthSizeClass > WindowWidthSizeClass.Compact
    val pullToRefreshState = rememberPullToRefreshState()
    val logTag ="SessionSetupScreen"

    // Phase 2: picking albums now leads to a light confirmation (task name + sort order) before
    // the task record is written. Without a task hook the old "start session" path is kept.
    var showCreateTaskDialog by remember { mutableStateOf(false) }
    val defaultTaskTitle = remember(uiState.selectedBuckets) {
        when (uiState.selectedBuckets.size) {
            0 -> ""
            1 -> uiState.allFolderDetails.firstOrNull { it.path == uiState.selectedBuckets.first() }?.name
                ?: java.io.File(uiState.selectedBuckets.first()).name
            else -> uiState.selectedBuckets.joinToString(" + ") { path ->
                uiState.allFolderDetails.firstOrNull { it.path == path }?.name ?: java.io.File(path).name
            }
        }
    }

    fun startSelectedSession() {
        if (uiState.selectedBuckets.isEmpty()) return
        Log.d(logTag, "Starting session with ${uiState.selectedBuckets.size} folders: ${uiState.selectedBuckets}")
        viewModel.saveSelectedBucketsPreference()
        if (onCreateTask != null) {
            showCreateTaskDialog = true
        } else {
            onStartSession(uiState.selectedBuckets)
        }
    }

    if (showCreateTaskDialog && onCreateTask != null) {
        CreateTaskDialog(
            albumPaths = uiState.selectedBuckets,
            defaultTitle = defaultTaskTitle,
            onDismiss = { showCreateTaskDialog = false },
            onConfirm = { title, sortOrder ->
                showCreateTaskDialog = false
                onCreateTask(title, sortOrder)
            }
        )
    }

    BackHandler(enabled = uiState.isContextualSelectionMode) {
        viewModel.exitContextualSelectionMode()
    }

    BackHandler(enabled = uiState.searchQuery.isNotEmpty() && !uiState.isContextualSelectionMode) {
        viewModel.updateSearchQuery("")
    }

    // Handle toast messages
    LaunchedEffect(uiState.toastMessage) {
        uiState.toastMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.toastMessageShown()
        }
    }

    // Handle rename dialog
    uiState.showRenameDialogForPath?.let { path ->
        val folder = uiState.allFolderDetails.find { it.path == path }
        if (folder != null) {
            RenameFolderDialog(
                currentFolderName = folder.name,
                onConfirm = { newName ->
                    viewModel.renameFolder(path, newName)
                },
                onDismiss = { viewModel.dismissRenameDialog() }
            )
        }
    }

    // Handle "AddTargetFolder" dialog
    if (uiState.showMoveFolderDialogForPath != null) {
        FolderSearchDialog(
            state = folderSearchState,
            title = stringResource(R.string.move_to_ellipsis),
            searchLabel = stringResource(R.string.search_destination_label),
            confirmButtonText = stringResource(R.string.move_action),
            autoConfirmOnSelection = false, // Require explicit confirmation
            onDismiss = viewModel::dismissMoveFolderDialog,
            onQueryChanged = viewModel.folderSearchManager::updateSearchQuery,
            onFolderSelected = { path -> scope.launch { viewModel.folderSearchManager.selectPath(path) } },
            onConfirm = viewModel::confirmMoveFolderSelection,
            onSearch = { scope.launch { viewModel.folderSearchManager.selectSingleResultOrSelf() } },
            formatListItemTitle = { formatPathForDisplay(it) }
        )
    }

    // Handle "Mark Permanently as Sorted" confirmation dialog
    if (uiState.showMarkAsSortedConfirmation) {
        val foldersToMark = uiState.foldersToMarkAsSorted
        if (foldersToMark.isNotEmpty()) {
            val titleText: String
            val bodyText: String

            if (foldersToMark.size == 1) {
                val singleFolder = foldersToMark.first()
                val isRecursive = singleFolder.path in uiState.recursivelySelectedRoots
                titleText = stringResource(R.string.mark_sorted_title_single)
                bodyText = if (isRecursive) {
                    stringResource(R.string.mark_sorted_body_recursive, singleFolder.name)
                } else {
                    stringResource(R.string.mark_sorted_body_single, singleFolder.name)
                }
            } else {
                titleText = pluralStringResource(R.plurals.mark_sorted_title_multiple, foldersToMark.size, foldersToMark.size)
                bodyText = pluralStringResource(R.plurals.mark_sorted_body_multiple, foldersToMark.size, foldersToMark.size)
            }

            AppDialog(
                onDismissRequest = viewModel::dismissMarkAsSortedDialog,
                showDontAskAgain = true,
                dontAskAgainChecked = uiState.dontAskAgainMarkAsSorted,
                onDontAskAgainChanged = viewModel::onDontAskAgainMarkAsSortedChanged,
                title = { Text(text = titleText, style = MaterialTheme.typography.headlineSmall) },
                text = { Text(text = bodyText, style = MaterialTheme.typography.bodyMedium) },
                buttons = {
                    TextButton(onClick = viewModel::dismissMarkAsSortedDialog) {
                        Text(stringResource(R.string.cancel))
                    }
                    Button(onClick = viewModel::confirmMarkFolderAsSorted) {
                        Text(stringResource(R.string.confirm))
                    }
                }
            )
        }
    }

    LaunchedEffect(searchAutofocusEnabled) {
        if (searchAutofocusEnabled) {
            focusRequester.requestFocus()
        }
    }

    AmbientBackdrop {
    Scaffold(
        containerColor = Color.Transparent,
        modifier = Modifier.pointerInput(Unit) {
            detectTapGestures(onTap = {
                focusManager.clearFocus()
            })
        },
        topBar = {
            if (uiState.isContextualSelectionMode) {
                ContextualTopAppBar(
                    selectionCount = uiState.contextSelectedFolderPaths.size,
                    canFavorite = uiState.canFavoriteContextualSelection,
                    onClose = viewModel::exitContextualSelectionMode,
                    onSelectAll = viewModel::contextualSelectAll,
                    onMarkAsSorted = viewModel::markSelectedFoldersAsSorted,
                    onToggleFavorite = viewModel::toggleFavoriteForSelectedFolders
                )
            } else {
                DefaultTopAppBar(
                    uiState = uiState,
                    onSortOptionChange = viewModel::changeSortOption,
                    onNavigateToSettings = onNavigateToSettings
                )
            }
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = !uiState.isContextualSelectionMode,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                // Determine selection state based on visible folders (search results)
                val visibleFolders = uiState.folderCategories.flatMap { it.folders }
                val areAllVisibleSelected = visibleFolders.isNotEmpty() && visibleFolders.all { it.path in uiState.selectedBuckets }

                // If the list is empty (no results), we disable select all or show unselect if things are selected
                val isSelectAllMode = !areAllVisibleSelected

                if (isExpandedScreen) {
                    // For larger screens, stack the FABs vertically at the end.
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ExtendedFloatingActionButton(
                            onClick = { if (isSelectAllMode) viewModel.selectAll() else viewModel.unselectAll() },
                            shape = CircleShape,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Icon(
                                imageVector = if (isSelectAllMode) Icons.Default.CheckBoxOutlineBlank else Icons.Default.CheckBox,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isSelectAllMode) stringResource(R.string.select_all) else stringResource(R.string.unselect_all))
                        }
                        ExtendedFloatingActionButton(
                            onClick = { startSelectedSession() },
                            shape = CircleShape,
                            containerColor = if (uiState.selectedBuckets.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (uiState.selectedBuckets.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.start_session))
                        }
                    }
                } else {
                    // For compact screens, use the centered, two-button layout.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        ExtendedFloatingActionButton(
                            onClick = { if (isSelectAllMode) viewModel.selectAll() else viewModel.unselectAll() },
                            shape = CircleShape,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.align(Alignment.CenterStart)
                        ) {
                            Icon(
                                imageVector = if (isSelectAllMode) Icons.Default.CheckBoxOutlineBlank else Icons.Default.CheckBox,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isSelectAllMode) stringResource(R.string.select_all) else stringResource(R.string.unselect_all))
                        }
                        ExtendedFloatingActionButton(
                            onClick = { startSelectedSession() },
                            shape = CircleShape,
                            containerColor = if (uiState.selectedBuckets.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (uiState.selectedBuckets.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterEnd)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.start_session))
                        }
                    }
                }
            }
        },
        floatingActionButtonPosition = if (isExpandedScreen) FabPosition.End else FabPosition.Center
    ) { paddingValues ->
        Column(modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)) {
            TextField(
                value = uiState.searchQuery,
                onValueChange = { viewModel.updateSearchQuery(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        shape = CircleShape
                    )
                    .focusRequester(focusRequester),
                shape = CircleShape,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    }
                ),
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search_hint)) },
                trailingIcon = if (uiState.searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.clear_search))
                        }
                    }
                } else null
            )
            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = viewModel::refreshFolders,
                state = pullToRefreshState,
                modifier = Modifier.fillMaxSize(),
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullToRefreshState,
                        isRefreshing = uiState.isRefreshing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .then(
                                if (LocalAppTheme.current == AppTheme.AMOLED) {
                                    Modifier.padding(top = 16.dp)
                                } else {
                                    Modifier
                                }
                            )
                    )
                }
            ) {
                when {
                    // Case 1: Initial load, show the scanning message (true first launch/app's data deletion).
                    uiState.isInitialLoad && uiState.showScanningMessage -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = stringResource(R.string.scanning_device_message),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Case 2: Initial load from cache. Show nothing.
                    uiState.isInitialLoad -> {
                        // Render a just the skeleton while the cache loads.
                    }

                    // Case 3: Load complete, but device has no media folders at all.
                    uiState.allFolderDetails.isEmpty() -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            item {
                                EmptyStateMessage(modifier = Modifier.fillParentMaxSize())
                            }
                        }
                    }

                    // Case 4: Load complete, but the current search query filters them all out.
                    // Only show this if a search is not actively in progress.
                    uiState.folderCategories.isEmpty() && !uiState.isSearching -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            item {
                                NoSearchResultsMessage(
                                    searchQuery = uiState.searchQuery,
                                    modifier = Modifier.fillParentMaxSize()
                                )
                            }
                        }
                    }

                    // Case 5: Load complete, display the folder list (or the old list while a new search is debouncing).
                    else -> {
                        val listState = rememberLazyListState()
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 8.dp,
                                    bottom = 96.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                uiState.folderCategories.forEach { category ->
                                    if (category.folders.isNotEmpty()) {
                                        item {
                                            Text(
                                                text = category.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp, start = 4.dp)
                                            )
                                        }
                                        items(category.folders, key = { it.path }) { folder ->
                                            val isSelectedForSession = folder.path in uiState.selectedBuckets
                                            val isSelectedForContext = folder.path in uiState.contextSelectedFolderPaths
                                            EnhancedFolderItem(
                                                folder = folder,
                                                isSelected = if (uiState.isContextualSelectionMode) isSelectedForContext else isSelectedForSession,
                                                isContextualMode = uiState.isContextualSelectionMode,
                                                isFavorite = folder.path in uiState.favoriteFolders,
                                                isRecursiveRoot = folder.path in uiState.recursivelySelectedRoots,
                                                onToggle = {
                                                    if (uiState.isContextualSelectionMode) {
                                                        viewModel.toggleContextualSelection(folder.path)
                                                    } else {
                                                        if (isSelectedForSession) {
                                                            viewModel.unselectBucket(folder.path)
                                                        } else {
                                                            viewModel.selectBucket(folder.path)
                                                        }
                                                    }
                                                },
                                                onLongPress = {
                                                    viewModel.enterContextualSelectionMode(folder.path)
                                                },
                                                onToggleFavorite = { viewModel.toggleFavorite(folder.path) },
                                                onSelectRecursively = { viewModel.selectFolderRecursively(folder.path) },
                                                onDeselectRecursively = { viewModel.deselectChildren(folder.path) },
                                                onRename = { viewModel.showRenameDialog(folder.path) },
                                                onMove = { viewModel.showMoveFolderDialog(folder.path) },
                                                onMarkAsSorted = { viewModel.markFolderAsSorted(folder) }
                                            )
                                        }
                                    }
                                }
                            }
                            FastScrollbar(
                                state = listState,
                                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun EmptyStateMessage(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(bottom = 64.dp) // Offset from FABs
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
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Text(
                text = stringResource(R.string.no_media_folders_found),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.no_media_folders_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun NoSearchResultsMessage(searchQuery: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(bottom = 64.dp) // Offset from FABs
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
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SearchOff,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Text(
                text = stringResource(R.string.no_results_found),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.no_search_results_desc, searchQuery),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DefaultTopAppBar(
    uiState: SessionSetupUiState,
    onSortOptionChange: (FolderSortOption) -> Unit,
    onNavigateToSettings: () -> Unit
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent
        ),
        title = {
            Text(
                text = stringResource(R.string.select_folders_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        actions = {
            var showSortMenu by remember { mutableStateOf(false) }

            Box {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                    tooltip = { PlainTooltip { Text(stringResource(R.string.sort)) } },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.sort))
                    }
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sort_name_az)) },
                        onClick = {
                            onSortOptionChange(FolderSortOption.ALPHABETICAL_ASC)
                            showSortMenu = false
                        },
                        leadingIcon = {
                            if (uiState.currentSortOption == FolderSortOption.ALPHABETICAL_ASC) Icon(Icons.Default.Check, null)
                        })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sort_name_za)) },
                        onClick = {
                            onSortOptionChange(FolderSortOption.ALPHABETICAL_DESC)
                            showSortMenu = false
                        },
                        leadingIcon = {
                            if (uiState.currentSortOption == FolderSortOption.ALPHABETICAL_DESC) Icon(Icons.Default.Check, null)
                        })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sort_size_largest)) },
                        onClick = {
                            onSortOptionChange(FolderSortOption.SIZE_DESC)
                            showSortMenu = false
                        },
                        leadingIcon = {
                            if (uiState.currentSortOption == FolderSortOption.SIZE_DESC) Icon(Icons.Default.Check, null)
                        })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sort_size_smallest)) },
                        onClick = {
                            onSortOptionChange(FolderSortOption.SIZE_ASC)
                            showSortMenu = false
                        },
                        leadingIcon = {
                            if (uiState.currentSortOption == FolderSortOption.SIZE_ASC) Icon(Icons.Default.Check, null)
                        })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sort_count_most)) },
                        onClick = {
                            onSortOptionChange(FolderSortOption.ITEM_COUNT_DESC)
                            showSortMenu = false
                        },
                        leadingIcon = {
                            if (uiState.currentSortOption == FolderSortOption.ITEM_COUNT_DESC) Icon(Icons.Default.Check, null)
                        })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sort_count_fewest)) },
                        onClick = {
                            onSortOptionChange(FolderSortOption.ITEM_COUNT_ASC)
                            showSortMenu = false
                        },
                        leadingIcon = {
                            if (uiState.currentSortOption == FolderSortOption.ITEM_COUNT_ASC) Icon(Icons.Default.Check, null)
                        })
                }
            }
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.settings)) } },
                state = rememberTooltipState()
            ) {
                IconButton(onClick = onNavigateToSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContextualTopAppBar(
    selectionCount: Int,
    canFavorite: Boolean,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onMarkAsSorted: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.context_selected_count, selectionCount, selectionCount)) },
        navigationIcon = {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.close_selection_mode)) } },
                state = rememberTooltipState()
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close_selection_mode))
                }
            }
        },
        actions = {
            if (canFavorite) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                    tooltip = { PlainTooltip { Text(stringResource(R.string.add_to_favorites)) } },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(Icons.Default.Star, contentDescription = stringResource(R.string.add_to_favorites))
                    }
                }
            }
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.mark_as_sorted)) } },
                state = rememberTooltipState()
            ) {
                IconButton(onClick = onMarkAsSorted) {
                    Icon(Icons.Default.CheckCircleOutline, contentDescription = stringResource(R.string.mark_as_sorted))
                }
            }
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(stringResource(R.string.select_all)) } },
                state = rememberTooltipState()
            ) {
                IconButton(onClick = onSelectAll) {
                    Icon(Icons.Default.SelectAll, contentDescription = stringResource(R.string.select_all))
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun EnhancedFolderItem(
    folder: FolderDetails,
    isSelected: Boolean,
    isContextualMode: Boolean,
    isFavorite: Boolean,
    isRecursiveRoot: Boolean,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSelectRecursively: (String) -> Unit,
    onDeselectRecursively: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onMarkAsSorted: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showContextMenu by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    val itemShape = RoundedCornerShape(16.dp)
    val cardColors = when {
        isSelected -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        LocalAppTheme.current == AppTheme.AMOLED -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        else -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    }

    val secondaryTextColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        shape = itemShape,
        colors = cardColors,
        border = BorderStroke(
            width = 1.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            }
        ),
        modifier = modifier
            .clip(itemShape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onToggle,
                onLongClick = { if (!isContextualMode) onLongPress() }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 60.dp)
                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = stringResource(R.string.folder_icon_description),
                    modifier = Modifier.size(22.dp),
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSecondaryContainer
                )
                if (folder.isPrimarySystemFolder) {
                    Text(
                        text = "S",
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 6.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 4.dp, bottom = 3.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(text = folder.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = pluralStringResource(R.plurals.folder_item_desc, folder.itemCount, folder.itemCount, formatFileSize(folder.totalSize)),
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryTextColor
                )
            }
            if (isFavorite) {
                Icon(imageVector = Icons.Default.Star, contentDescription = stringResource(R.string.favorite), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 4.dp))
            }
            if (isRecursiveRoot) {
                Icon(imageVector = Icons.Default.AccountTree, contentDescription = stringResource(R.string.includes_subfolders), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f), modifier = Modifier.padding(horizontal = 4.dp))
            }

            if (!isContextualMode) {
                Box {
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(positioning = TooltipAnchorPosition.Above),
                        tooltip = { PlainTooltip { Text(stringResource(R.string.more_options)) } },
                        state = rememberTooltipState()
                    ) {
                        IconButton(onClick = { showContextMenu = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.more_options))
                        }
                    }
                    AppDropdownMenu(
                        expanded = showContextMenu,
                        onDismissRequest = { showContextMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename)) },
                            onClick = {
                                onRename()
                                showContextMenu = false
                            },
                            leadingIcon = { Icon(Icons.Default.Edit, null) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.move_to_ellipsis)) },
                            onClick = {
                                onMove()
                                showContextMenu = false
                            },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(if (isRecursiveRoot) stringResource(R.string.deselect_subfolders) else stringResource(R.string.select_folder_and_subfolders))
                            },
                            onClick = {
                                if (isRecursiveRoot) {
                                    onDeselectRecursively()
                                } else {
                                    onSelectRecursively(folder.path)
                                }
                                showContextMenu = false
                            },
                            leadingIcon = { Icon(Icons.Default.AccountTree, null) }
                        )
                        if (!folder.isSystemFolder) {
                            DropdownMenuItem(
                                text = { Text(if (isFavorite) stringResource(R.string.remove_from_favorites) else stringResource(R.string.add_to_favorites)) },
                                onClick = {
                                    onToggleFavorite(folder.path)
                                    showContextMenu = false
                                },
                                leadingIcon = {
                                    val icon = if (isFavorite) Icons.Default.StarOutline else Icons.Default.Star
                                    Icon(icon, null)
                                }
                            )
                        }
                        AppMenuDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.mark_permanently_as_sorted), color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                onMarkAsSorted()
                                showContextMenu = false
                            },
                            leadingIcon = { Icon(Icons.Default.CheckCircleOutline, null, tint = MaterialTheme.colorScheme.error) }
                        )
                    }
                }
            }

            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggle() }
            )
        }
    }
}

private fun formatPathForDisplay(path: String): Pair<String, String> {
    val file = File(path)
    val name = file.name
    val parentPath = file.parent?.replace("/storage/emulated/0", "") ?: ""
    val displayParent = if (parentPath.length > 30) "...${parentPath.takeLast(27)}" else parentPath
    return Pair(name, displayParent)
}

private fun formatFileSize(size: Long): String {
    if (size <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(size.toDouble()) / log10(1024.0)).toInt()
    val formatter = DecimalFormat("#,##0.#")
    return formatter.format(size / 1024.0.pow(digitGroups.toDouble())) + " " + units[digitGroups]
}

