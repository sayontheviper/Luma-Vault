package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import com.example.ui.components.GlassPill
import com.example.ui.components.IosSpinner
import com.example.ui.components.photoRequest
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.foundation.ExperimentalFoundationApi
import com.example.model.VaultFilter
import android.net.Uri
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.AnimatedVisibility
import com.example.ui.components.ProcessingPreview
import com.example.camera.ProcessingQueue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import kotlin.math.abs
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    photos: List<CapturedPhoto>,
    selectedPhoto: CapturedPhoto?,
    processing: List<ProcessingQueue.Job>,
    focals: Map<Uri, Int>,
    onNeedFocals: () -> Unit,
    onShareMany: (List<CapturedPhoto>) -> Unit,
    onDeleteMany: (List<CapturedPhoto>) -> Unit,
    openedJob: Long?,
    onOpenJob: (Long?) -> Unit,
    onSelectPhoto: (CapturedPhoto?) -> Unit,
    onShare: (CapturedPhoto) -> Unit,
    onOpenExternal: (CapturedPhoto) -> Unit,
    onDelete: (CapturedPhoto) -> Unit,
    onShareInstagram: (CapturedPhoto) -> Unit,
    onShareWhatsApp: (CapturedPhoto) -> Unit,
    onBackToCamera: () -> Unit,
    savedColumns: Int,
    onColumnsChange: (Int) -> Unit,
    importing: Boolean,
    imported: CapturedPhoto?,
    onImport: (List<Uri>) -> Unit,
    onImportedOpened: () -> Unit,
    editor: @Composable (CapturedPhoto, close: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by remember { mutableStateOf<CapturedPhoto?>(null) }
    // The phone's own photo picker, which needs no permission
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { onImport(it) }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    LaunchedEffect(imported) {
        val photo = imported ?: return@LaunchedEffect
        if (editing == null) {
            onSelectPhoto(photo)
            editing = photo
        }
        onImportedOpened()
    }
    var pendingDelete by remember { mutableStateOf<CapturedPhoto?>(null) }
    // Kept here so that the grid is where it was left after looking at a photo
    val gridState = rememberLazyGridState()
    // Thumbnails across the grid, changed by pinching
    var columns by remember { mutableIntStateOf(savedColumns) }
    LaunchedEffect(savedColumns) { columns = savedColumns }
    val keepColumns by rememberUpdatedState(onColumnsChange)

    // Search by date and lens
    var searching by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(VaultFilter()) }
    val matching = remember(photos, filter, focals) {
        if (!filter.active) photos
        else photos.filter { filter.accepts(it.dateAddedSec * 1000, focals[it.uri]) }
    }
    LaunchedEffect(searching, photos) { if (searching) onNeedFocals() }
    // A photo just processed may fall outside the search; show everything rather than the wrong one
    val viewable = if (selectedPhoto != null && matching.none { it.uri == selectedPhoto.uri }) photos else matching

    // Long press picks photos to share or delete together
    var picked by remember { mutableStateOf(emptySet<Uri>()) }
    val chosen = matching.filter { it.uri in picked }
    val choosing = chosen.isNotEmpty()
    var deletingMany by remember { mutableStateOf(false) }
    fun toggle(uri: Uri) {
        picked = if (uri in picked) picked - uri else picked + uri
    }

    BackHandler {
        when {
            selectedPhoto != null -> onSelectPhoto(null)
            choosing -> picked = emptySet()
            searching -> {
                searching = false
                filter = VaultFilter()
            }
            else -> onBackToCamera()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        AnimatedContent(
            targetState = selectedPhoto,
            // Moving between photos is the pager's job; this only animates opening and closing
            contentKey = { it != null },
            transitionSpec = {
                val opening = targetState != null
                (fadeIn(tween(220)) + scaleIn(
                    spring(dampingRatio = 0.86f, stiffness = 320f), initialScale = if (opening) 0.86f else 1.05f,
                )) togetherWith (fadeOut(tween(180)) + scaleOut(tween(220), targetScale = if (opening) 1.05f else 0.9f))
            },
            label = "viewer",
        ) { shown ->
        if (shown == null) {
            // Grid View
            Column(modifier = Modifier.fillMaxSize()) {
                if (choosing) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { picked = emptySet() },
                            modifier = Modifier.semantics { contentDescription = "Cancel selection" },
                        ) { Icon(Icons.Outlined.Close, contentDescription = null, tint = IvoryWhite) }
                        Text(
                            text = "${chosen.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            color = IvoryWhite,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                        TextButton(onClick = { picked = matching.map { it.uri }.toSet() }) {
                            Text("All", color = LumaGoldBright)
                        }
                        IconButton(
                            onClick = { onShareMany(chosen) },
                            modifier = Modifier.semantics { contentDescription = "Share selected" },
                        ) { Icon(Icons.Outlined.Share, contentDescription = null, tint = IvoryWhite) }
                        IconButton(
                            onClick = { deletingMany = true },
                            modifier = Modifier.semantics { contentDescription = "Delete selected" },
                        ) { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = StatusCoral) }
                    }
                } else {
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
                                text = if (filter.active) "${matching.size} of ${photos.size} photos" else "${photos.size} photos · DCIM/LumaVault",
                                style = MaterialTheme.typography.labelSmall,
                                color = LumaGoldBright,
                            )
                        }
                        if (importing) {
                            IosSpinner(Modifier.padding(8.dp))
                        } else {
                            IconButton(
                                onClick = { pick() },
                                modifier = Modifier
                                    .testTag("vault_import")
                                    .semantics { contentDescription = "Import photos from device" },
                            ) {
                                Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, tint = IvoryWhite)
                            }
                        }
                        IconButton(
                            onClick = {
                                if (searching) filter = VaultFilter()
                                searching = !searching
                            },
                            modifier = Modifier.semantics { contentDescription = "Search by date and lens" },
                        ) {
                            Icon(
                                imageVector = if (searching) Icons.Outlined.Close else Icons.Outlined.Search,
                                contentDescription = null,
                                tint = if (searching) LumaGoldBright else IvoryWhite,
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = searching) {
                    VaultSearchBar(
                        filter = filter,
                        focals = focals.values.filter { it > 0 }.distinct().sorted(),
                        onChange = {
                            filter = it
                            picked = emptySet()
                        },
                    )
                }

                if (photos.isEmpty() && processing.isEmpty()) {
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
                            Spacer(modifier = Modifier.height(16.dp))
                            GlassPill("Import from device", { pick() }, enabled = !importing)
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(columns),
                        contentPadding = PaddingValues(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            // Two fingers are taken before the grid can scroll or open a photo
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    var pinched = 1f
                                    var two = false
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        if (event.changes.count { it.pressed } > 1) two = true
                                        if (two) {
                                            pinched *= event.calculateZoom()
                                            if (pinched > 1.25f) {
                                                columns = (columns - 1).coerceAtLeast(2)
                                                pinched = 1f
                                            } else if (pinched < 0.8f) {
                                                columns = (columns + 1).coerceAtMost(7)
                                                pinched = 1f
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    } while (event.changes.any { it.pressed })
                                    if (two) keepColumns(columns)
                                }
                            },
                    ) {
                        items(processing, key = { "job${it.id}" }) { job ->
                            ProcessingPreview(
                                job = job,
                                mark = if (columns <= 3) 44.dp else 22.dp,
                                label = columns <= 2,
                                modifier = Modifier
                                    .animateItem()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(3.dp))
                                    .clickable(role = Role.Button) { onOpenJob(job.id) },
                            )
                        }
                        items(matching, key = { it.uri.toString() }) { photo ->
                            val touch = remember { MutableInteractionSource() }
                            val pressed by touch.collectIsPressedAsState()
                            val scale by animateFloatAsState(
                                if (pressed) 0.93f else 1f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "press",
                            )
                            Box(
                                modifier = Modifier
                                    // Neighbours glide into place when a photo is added or deleted
                                    .animateItem()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                    }
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(ObsidianElevated)
                                    .combinedClickable(
                                        role = Role.Button,
                                        onClick = { if (choosing) toggle(photo.uri) else onSelectPhoto(photo) },
                                        onLongClick = { toggle(photo.uri) },
                                        indication = ripple(color = LumaGoldBright),
                                        interactionSource = touch,
                                    )
                                    .testTag("vault_photo_${photo.displayName}"),
                            ) {
                                AsyncImage(
                                    model = photoRequest(photo.uri),
                                    contentDescription = photo.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (photo.uri in picked) {
                                    Box(Modifier.fillMaxSize().background(ObsidianBlack.copy(alpha = 0.35f)))
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = LumaGoldBright,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp),
                                    )
                                }
                                if (columns <= 3) {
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
            }
        } else {
            // Full-screen Viewer
            Box(modifier = Modifier.fillMaxSize()) {
                val current by rememberUpdatedState(viewable)
                val pager = rememberPagerState(
                    initialPage = viewable.indexOfFirst { it.uri == shown.uri }.coerceAtLeast(0),
                ) { current.size }
                LaunchedEffect(pager) {
                    snapshotFlow { pager.settledPage }.drop(1).collect { page ->
                        current.getOrNull(page)?.let(onSelectPhoto)
                    }
                }
                // The photo follows the finger, the next one coming up slightly smaller behind
                var zoomed by remember { mutableStateOf(false) }
                HorizontalPager(
                    state = pager,
                    key = { viewable.getOrNull(it)?.uri?.toString() ?: it },
                    beyondViewportPageCount = 1,
                    // While zoomed in, a drag moves around the picture instead
                    userScrollEnabled = !zoomed,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    viewable.getOrNull(page)?.let { photo ->
                        ZoomablePhoto(
                            photo = photo,
                            active = page == pager.currentPage,
                            onZoomed = { zoomed = it },
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                val away = abs((pager.currentPage - page) + pager.currentPageOffsetFraction)
                                    .coerceIn(0f, 1f)
                                scaleX = 1f - 0.12f * away
                                scaleY = 1f - 0.12f * away
                                alpha = 1f - 0.5f * away
                            },
                        )
                    }
                }

                Filmstrip(
                    photos = viewable,
                    pager = pager,
                    // Just above the action bar
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp),
                )

                // Quick sharing, under the right thumb
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    QuickShare("Story", "Share to Instagram story", Icons.Outlined.AddCircleOutline) {
                        onShareInstagram(shown)
                    }
                    QuickShare("Status", "Share to WhatsApp status", Icons.AutoMirrored.Outlined.Chat) {
                        onShareWhatsApp(shown)
                    }
                }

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
                            text = shown.exifSummary,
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
                        onClick = { onShare(shown) },
                        modifier = Modifier
                            .testTag("viewer_share_button")
                            .semantics { contentDescription = "Share Photo" },
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, tint = IvoryWhite)
                    }
                    IconButton(
                        onClick = { editing = shown },
                        modifier = Modifier
                            .testTag("viewer_edit_button")
                            .semantics { contentDescription = "Edit Photo" },
                    ) {
                        Icon(Icons.Outlined.Tune, contentDescription = null, tint = IvoryWhite)
                    }
                    IconButton(
                        onClick = { onOpenExternal(shown) },
                        modifier = Modifier
                            .testTag("viewer_open_external_button")
                            .semantics { contentDescription = "Open in Photos" },
                    ) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = IvoryWhite)
                    }
                    IconButton(
                        onClick = { pendingDelete = shown },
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

        // An unfinished shot opened: blurred, with the name, until the photo fades in over it
        var last by remember { mutableStateOf<ProcessingQueue.Job?>(null) }
        val watching = processing.firstOrNull { it.id == openedJob }
        if (watching != null) last = watching
        AnimatedVisibility(
            visible = watching != null,
            enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(450)),
        ) {
            last?.let { job ->
                BackHandler { onOpenJob(null) }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBlack)
                        // Nothing underneath should be tapped through it
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    ProcessingPreview(job, mark = 72.dp, label = true, whole = true, modifier = Modifier.fillMaxSize())
                    Box(modifier = Modifier.padding(12.dp).liquidGlass(shape = CircleShape)) {
                        IconButton(
                            onClick = { onOpenJob(null) },
                            modifier = Modifier.semantics { contentDescription = "Back to Vault Grid" },
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, tint = IvoryWhite)
                        }
                    }
                }
            }
        }
    }

    // Over everything else in the vault
    editing?.let { photo -> editor(photo) { editing = null } }

    if (deletingMany) {
        AlertDialog(
            onDismissRequest = { deletingMany = false },
            containerColor = ObsidianElevated,
            title = { Text("Delete ${chosen.size} photos?", color = IvoryWhite) },
            text = { Text(stringResource(R.string.delete_confirm_body), color = SilverText) },
            confirmButton = {
                TextButton(onClick = {
                    deletingMany = false
                    onDeleteMany(chosen)
                    picked = emptySet()
                }) { Text(stringResource(R.string.action_delete), color = StatusCoral) }
            },
            dismissButton = {
                TextButton(onClick = { deletingMany = false }) {
                    Text(stringResource(R.string.cancel), color = Color.White)
                }
            },
        )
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

/** A round one-tap share button with its name under it. */
@Composable
private fun QuickShare(label: String, description: String, icon: ImageVector, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.86f else 1f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "share",
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(interactionSource = touch, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Box(
            modifier = Modifier.size(52.dp).liquidGlass(shape = CircleShape, dense = true),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = LumaGoldBright)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = IvoryWhite)
    }
}
