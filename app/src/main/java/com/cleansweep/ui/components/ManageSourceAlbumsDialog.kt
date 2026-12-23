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

package com.cleansweep.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cleansweep.R
import com.cleansweep.data.repository.AddFolderFocusTarget
import com.cleansweep.ui.screens.swiper.AddTargetFolderDialog

/**
 * The "manage organize albums" surface for an already created project.
 *
 * Deliberately parallels [TargetAlbumManagerHost] but with its own title, icon, empty state,
 * confirmations and copy so the two album kinds stay clearly distinct:
 *  - organize albums (this dialog): which source albums the task scans;
 *  - target albums ([ManageTargetAlbumsDialog]): destinations offered by the quick move bar.
 */
@Composable
fun SourceAlbumManagerHost(
    manager: SourceAlbumManager,
    modifier: Modifier = Modifier
) {
    val state by manager.state.collectAsStateWithLifecycle()
    val searchState by manager.folderSearchManager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            manager.messageShown()
        }
    }

    SourceAlbumManagerDialogs(manager = manager, state = state, searchState = searchState)
}

@Composable
private fun SourceAlbumManagerDialogs(
    manager: SourceAlbumManager,
    state: SourceAlbumManagerState,
    searchState: FolderSearchState
) {
    if (state.isVisible) {
        ManageSourceAlbumsDialog(
            state = state,
            onDismiss = manager::dismiss,
            onAdd = manager::showAddDialog,
            onRemove = manager::requestRemove
        )
    }

    state.pendingRemoval?.let { album ->
        AppDialog(
            onDismissRequest = manager::cancelRemove,
            title = {
                Text(
                    text = stringResource(R.string.source_album_pending_confirm_title, album.pendingCount),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.source_album_pending_confirm_body,
                        album.pendingCount,
                        album.name
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = manager::cancelRemove) {
                    Text(stringResource(R.string.cancel))
                }
                Button(onClick = manager::confirmRemove) {
                    Text(stringResource(R.string.source_album_pending_confirm_action))
                }
            }
        )
    }

    if (state.showAddDialog) {
        AddTargetFolderDialog(
            folderSearchState = searchState,
            addFolderFocusTarget = AddFolderFocusTarget.SEARCH_PATH,
            addFavoriteToTargetByDefault = false,
            hintOnExistingFolderName = true,
            currentItemPath = null,
            targetFavorites = emptySet(),
            onDismissRequest = manager::dismissAddDialog,
            onSearchQueryChange = manager::onSearchQueryChanged,
            onPathSelected = manager::onPathSelected,
            onSearchFocusChanged = manager::onSearchFocusChanged,
            onResetFolderSelection = manager::resetFolderSelection,
            showMoveActions = false,
            showFavoritesOption = false,
            dialogTitle = stringResource(R.string.source_album_add_dialog_title),
            onConfirm = manager::confirmAddAlbum
        )
    }
}

/** The project organize-album list dialog with add/remove actions. */
@Composable
private fun ManageSourceAlbumsDialog(
    state: SourceAlbumManagerState,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (ManagedSourceAlbum) -> Unit
) {
    AppDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = true
        ),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.manage_source_albums_title),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = stringResource(R.string.manage_source_albums_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.albums.isEmpty()) {
                    Text(
                        text = stringResource(R.string.source_albums_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    state.albums.forEach { album ->
                        ManagedSourceAlbumRow(album = album, onRemove = { onRemove(album) })
                    }
                }
                Spacer(Modifier.height(4.dp))
                Surface(
                    onClick = onAdd,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    contentColor = MaterialTheme.colorScheme.primary,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(vertical = 11.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.source_album_add_action),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done))
            }
        }
    )
}

@Composable
private fun ManagedSourceAlbumRow(
    album: ManagedSourceAlbum,
    onRemove: () -> Unit
) {
    // Removal stays tappable even on the last album: the manager answers with a clear
    // "keep at least one organize album" toast instead of failing silently.
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = album.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = friendlyAlbumPath(album.path),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (album.photoCount > 0 || album.decidedCount > 0) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = buildList {
                            if (album.photoCount > 0) {
                                add(stringResource(R.string.source_album_photo_count_badge, album.photoCount))
                            }
                            if (album.decidedCount > 0) {
                                add(stringResource(R.string.source_album_decided_count_badge, album.decidedCount))
                            }
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (album.pendingCount > 0) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(
                            R.string.source_album_pending_badge,
                            album.pendingCount
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            IconButton(
                onClick = onRemove
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.source_album_remove_action),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
