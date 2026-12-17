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

package com.cleansweep.ui.screens.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.cleansweep.R
import com.cleansweep.ui.components.AmbientBackdrop
import com.cleansweep.ui.components.AppDialog
import com.cleansweep.ui.components.BrandAppIcon
import com.cleansweep.ui.components.SemanticTagPill
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.LocalAppTheme
import com.cleansweep.ui.theme.semanticColors
import com.cleansweep.util.PermissionManager
import kotlinx.coroutines.launch

data class OnboardingPage(
    val titleRes: Int,
    val descriptionRes: Int,
    val icon: ImageVector,
    val primaryColor: Color = Color.Unspecified
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalPermissionsApi::class)
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val pages = listOf(
        OnboardingPage(
            titleRes = R.string.onboarding_p1_title,
            descriptionRes = R.string.onboarding_p1_desc,
            icon = Icons.Default.SwapHoriz
        ),
        OnboardingPage(
            titleRes = R.string.onboarding_p2_title,
            descriptionRes = R.string.onboarding_p2_desc,
            icon = Icons.Default.FolderOpen
        ),
        OnboardingPage(
            titleRes = R.string.onboarding_p3_title,
            descriptionRes = R.string.onboarding_p3_desc,
            icon = Icons.Default.Storage
        )
    )

    // Check if we have All Files Access (for Android 11+)
    var hasAllFilesAccess by remember { mutableStateOf(PermissionManager.hasAllFilesAccess()) }
    var showPermissionScreen by remember { mutableStateOf(false) }
    var showCloseDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // Storage permission launcher for MANAGE_EXTERNAL_STORAGE - only initialize if we have a ComponentActivity
    val storagePermissionLauncher = remember {
        try {
            val activity = context as? ComponentActivity
            if (activity != null) {
                PermissionManager.registerAllFilesAccessLauncher(activity) { granted ->
                    hasAllFilesAccess = granted
                    if (!granted) {
                        showPermissionScreen = true
                    }
                }
            } else {
                null
            }
        } catch (e: Exception) {
            println("Error creating permission launcher: ${e.message}")
            null
        }
    }

    // Update the state when returning from settings
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val newPermissionState = PermissionManager.hasAllFilesAccess()
                if (newPermissionState != hasAllFilesAccess) {
                    hasAllFilesAccess = newPermissionState
                    if (newPermissionState) {
                        // Permission was granted, dismiss permission screen
                        showPermissionScreen = false
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val isLastPage = pagerState.currentPage == pages.size - 1

    AmbientBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            // Header with skip button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 16.dp)
                    .height(48.dp), // Fixed height for consistent positioning
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BrandAppIcon(
                        size = 32.dp,
                        contentDescription = stringResource(R.string.app_name)
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                // Always reserve space for skip button to maintain consistent layout
                if (!isLastPage) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(pages.size - 1)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        Text(
                            stringResource(R.string.onboarding_skip),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                } else {
                    // Use same sized box to maintain layout consistency
                    Box(
                        modifier = Modifier
                            .size(width = 68.dp, height = 48.dp)
                    )
                }
            }

            // Pager content
            if (showPermissionScreen) {
                PermissionRequiredScreen(
                    onGrant = {
                        storagePermissionLauncher?.let { launcher ->
                            PermissionManager.requestAllFilesAccess(context, launcher)
                        } ?: run {
                            // Fallback: try to open settings directly
                            try {
                                val intent = PermissionManager.createAllFilesAccessIntent(context)
                                if (intent != null) {
                                    context.startActivity(intent)
                                }
                            } catch (e: Exception) {
                                // If all fails, keep showing permission screen
                            }
                        }
                    },
                    onClose = {
                        showCloseDialog = true
                        // Don't hide permission screen here - keep it visible behind dialog
                    }
                )
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) { page ->
                    OnboardingPageContent(
                        page = pages[page],
                        pageIndex = page,
                        isLastPage = page == pages.lastIndex,
                        hasAllFilesAccess = hasAllFilesAccess,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Page indicators
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(pages.size) { index ->
                    val isSelected = pagerState.currentPage == index
                    val width by animateDpAsState(
                        targetValue = if (isSelected) 24.dp else 8.dp,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                        label = "indicatorWidth"
                    )
                    val color by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        label = "indicatorColor"
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .height(8.dp)
                            .width(width)
                            .clip(CircleShape)
                            .background(color)
                    )
                }
            }

            // Bottom buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 8.dp),
                horizontalArrangement = if (isLastPage) Arrangement.Center else Arrangement.spacedBy(12.dp)
            ) {
                if (!isLastPage) {
                    if (pagerState.currentPage > 0) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .height(54.dp)
                                .weight(1f),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                        ) {
                            Text(
                                stringResource(R.string.onboarding_previous),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        },
                        shape = CircleShape,
                        modifier = if (pagerState.currentPage > 0) {
                            Modifier
                                .height(54.dp)
                                .weight(1f)
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                        },
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                    ) {
                        Text(
                            stringResource(R.string.onboarding_next),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                } else {
                    // Last page - check permissions
                    if (!hasAllFilesAccess) {
                        Button(
                            onClick = {
                                storagePermissionLauncher?.let { launcher ->
                                    PermissionManager.requestAllFilesAccess(context, launcher)
                                } ?: run {
                                    // Fallback if launcher couldn't be created
                                    showPermissionScreen = true
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                        ) {
                            Text(
                                stringResource(R.string.onboarding_grant_permission),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                viewModel.completeOnboarding()
                                onComplete()
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                        ) {
                            Text(
                                stringResource(R.string.onboarding_get_started),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCloseDialog) {
        AppDialog(
            onDismissRequest = { showCloseDialog = false },
            title = { Text(stringResource(R.string.onboarding_close_dialog_title), style = MaterialTheme.typography.headlineSmall) },
            text = {
                Text(
                    stringResource(R.string.onboarding_close_dialog_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            buttons = {
                TextButton(onClick = {
                    showCloseDialog = false
                    showPermissionScreen = true
                }) { Text(stringResource(R.string.cancel)) }
                Button(onClick = {
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)
                        .launch {
                            (context as? ComponentActivity)?.finish()
                        }
                }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnboardingPageContent(
    page: OnboardingPage,
    pageIndex: Int = 0,
    isLastPage: Boolean = false,
    hasAllFilesAccess: Boolean = true,
    modifier: Modifier = Modifier
) {
    val semantics = MaterialTheme.semanticColors
    val isAmoled = LocalAppTheme.current == AppTheme.AMOLED

    Column(
        modifier = modifier.padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Brand & Icon stage with multi-layer radial halo
        Box(
            modifier = Modifier
                .size(164.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = if (isAmoled) 0.20f else 0.26f),
                            semantics.accentCyan.copy(alpha = if (isAmoled) 0.08f else 0.12f),
                            Color.Transparent
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(118.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isAmoled) 0.22f else 0.48f))
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (pageIndex == 0) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        BrandAppIcon(
                            size = 82.dp,
                            cornerRadius = 21.dp,
                            contentDescription = stringResource(R.string.app_name)
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .offset(x = 6.dp, y = 6.dp)
                                .size(28.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = page.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                        shadowElevation = if (isAmoled) 0.dp else 4.dp,
                        modifier = Modifier.size(84.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = page.icon,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(30.dp))

        // Title
        Text(
            text = stringResource(page.titleRes),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Description
        Text(
            text = stringResource(page.descriptionRes),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.15f
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Compact feature highlight pills reinforcing key benefits
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (pageIndex) {
                0 -> {
                    SemanticTagPill(
                        text = stringResource(R.string.onboarding_badge_gestures),
                        icon = Icons.Default.Swipe,
                        containerColor = semantics.keepContainer,
                        contentColor = semantics.onKeepContainer
                    )
                    SemanticTagPill(
                        text = stringResource(R.string.onboarding_badge_offline),
                        icon = Icons.Default.Lock,
                        containerColor = semantics.moveContainer,
                        contentColor = semantics.onMoveContainer
                    )
                }
                1 -> {
                    SemanticTagPill(
                        text = stringResource(R.string.onboarding_badge_albums),
                        icon = Icons.Default.DriveFileMove,
                        containerColor = semantics.moveContainer,
                        contentColor = semantics.onMoveContainer
                    )
                    SemanticTagPill(
                        text = stringResource(R.string.onboarding_badge_favorites),
                        icon = Icons.Default.Star,
                        containerColor = semantics.warningContainer,
                        contentColor = semantics.onWarningContainer
                    )
                }
                else -> {
                    SemanticTagPill(
                        text = stringResource(R.string.onboarding_badge_no_prompts),
                        icon = Icons.Default.Bolt,
                        containerColor = semantics.keepContainer,
                        contentColor = semantics.onKeepContainer
                    )
                    SemanticTagPill(
                        text = stringResource(R.string.onboarding_badge_local_index),
                        icon = Icons.Default.Folder,
                        containerColor = semantics.moveContainer,
                        contentColor = semantics.onMoveContainer
                    )
                }
            }
        }

        if (isLastPage) {
            Spacer(modifier = Modifier.height(20.dp))
            Surface(
                shape = CircleShape,
                color = if (hasAllFilesAccess) {
                    semantics.keepContainer
                } else {
                    semantics.deleteContainer
                },
                contentColor = if (hasAllFilesAccess) {
                    semantics.onKeepContainer
                } else {
                    semantics.onDeleteContainer
                },
                border = BorderStroke(
                    1.dp,
                    (if (hasAllFilesAccess) semantics.keep else semantics.delete).copy(alpha = 0.35f)
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = if (hasAllFilesAccess) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (hasAllFilesAccess) R.string.onboarding_permission_granted
                            else R.string.onboarding_permission_missing
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRequiredScreen(
    onGrant: () -> Unit,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = null,
                        modifier = Modifier.size(38.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = stringResource(R.string.permission_screen_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.permission_screen_desc),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = stringResource(R.string.permission_screen_instruction),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(28.dp))

            Button(
                onClick = onGrant,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(stringResource(R.string.open_settings))
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onClose,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(stringResource(R.string.close_app))
            }
        }
    }
}
