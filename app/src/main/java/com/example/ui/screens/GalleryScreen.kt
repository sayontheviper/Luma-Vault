package com.example.ui.screens

import com.example.ui.components.swipeToStep
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.CapturedPhoto
import com.example.ui.components.liquidGlass
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.SilverText
import com.example.ui.theme.StatusCoral

/**
 * Built-in zero-permission Vault Gallery reading exclusively from DCIM/LumaVault,
 * with full-screen inspection, EXIF summary badge, share, external view, and delete actions.
 */
@Composable
fun GalleryScreen(
    photos: List<CapturedPhoto>,
    selectedPhoto: CapturedPhoto?,
    onSelectPhoto: (CapturedPhoto?) -> Unit,
    onShare: (CapturedPhoto) -> Unit,
    onOpenExternal: (CapturedPhoto) -> Unit,
    onDelete: (CapturedPhoto) -> Unit,
    onStepPhoto: (Int) -> Unit,
    onBackToCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingDelete by remember { mutableStateOf<CapturedPhoto?>(null) }

    BackHandler {
        if (selectedPhoto != null) onSelectPhoto(null) else onBackToCamera()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        if (selectedPhoto == null) {
            // Grid View
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.liquidGlass(shape = CircleShape)) {
                        IconButton(
                            onClick = onBackToCamera,
                            modifier = Modifier
                                .testTag("gallery_back_button")
                                .semantics { contentDescription = "Back to Camera" },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = null,
                                tint = IvoryWhite,
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 14.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.gallery_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = IvoryWhite,
                        )
                        Text(
                            text = "${photos.size} photos · DCIM/LumaVault",
                            style = MaterialTheme.typography.labelSmall,
                            color = LumaGoldBright,
                        )
                    }
                }

                if (photos.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(32.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .liquidGlass(shape = CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CameraAlt,
                                    contentDescription = null,
                                    tint = LumaGoldBright,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.gallery_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = IvoryWhite,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.gallery_empty_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverText,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 112.dp),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(photos, key = { it.uri.toString() }) { photo ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(0.85f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ObsidianElevated)
                                    .clickable(
                                        role = Role.Button,
                                        onClick = { onSelectPhoto(photo) },
                                        indication = ripple(color = LumaGoldBright),
                                        interactionSource = null,
                                    )
                                    .testTag("vault_photo_${photo.displayName}"),
                            ) {
                                AsyncImage(
                                    model = photo.uri,
                                    contentDescription = photo.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .background(
                                            color = ObsidianBlack.copy(alpha = 0.72f),
                                            shape = RoundedCornerShape(8.dp),
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = photo.megapixelsLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LumaGoldBright,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Full-screen Viewer
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = selectedPhoto.uri,
                    contentDescription = selectedPhoto.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().swipeToStep(stepWidth = 64.dp, onStep = onStepPhoto),
                )

                // Top Bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(modifier = Modifier.liquidGlass(shape = CircleShape)) {
                        IconButton(
                            onClick = { onSelectPhoto(null) },
                            modifier = Modifier
                                .testTag("viewer_back_button")
                                .semantics { contentDescription = "Back to Vault Grid" },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = null,
                                tint = IvoryWhite,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .liquidGlass(shape = RoundedCornerShape(18.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = selectedPhoto.exifSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = LumaGoldBright,
                        )
                    }
                }

                // Bottom Liquid Glass Action Bar
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 24.dp, vertical = 18.dp)
                        .liquidGlass(shape = RoundedCornerShape(28.dp), dense = true)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { onShare(selectedPhoto) },
                        modifier = Modifier
                            .testTag("viewer_share_button")
                            .semantics { contentDescription = "Share Photo" },
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, tint = IvoryWhite)
                    }
                    IconButton(
                        onClick = { onOpenExternal(selectedPhoto) },
                        modifier = Modifier
                            .testTag("viewer_open_external_button")
                            .semantics { contentDescription = "Open in Photos" },
                    ) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = IvoryWhite)
                    }
                    IconButton(
                        onClick = { pendingDelete = selectedPhoto },
                        modifier = Modifier
                            .testTag("viewer_delete_button")
                            .semantics { contentDescription = "Delete Photo" },
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = StatusCoral)
                    }
                }
            }
        }
    }

    pendingDelete?.let { photo ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = ObsidianElevated,
            title = {
                Text(stringResource(R.string.delete_confirm_title), color = IvoryWhite)
            },
            text = {
                Text(stringResource(R.string.delete_confirm_body), color = SilverText)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        onDelete(photo)
                    },
                ) {
                    Text(stringResource(R.string.action_delete), color = StatusCoral)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.cancel), color = Color.White)
                }
            },
        )
    }
}
