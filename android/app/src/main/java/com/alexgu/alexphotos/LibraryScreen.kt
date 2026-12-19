package com.alexgu.alexphotos

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private const val FINISHED_BANNER_MILLISECONDS = 6_000L
private const val SETTLE_MILLISECONDS = 220

/** Past this many columns the tiles are too small for the little cloud and video marks. */
private const val MOST_COLUMNS_WITH_BADGES = 7
private val BottomClearance = 12.dp

private sealed interface GridRow {
    data class Heading(val index: Int, val label: String) : GridRow
    data class Tile(val entry: LibraryEntry) : GridRow
    data class Footer(val text: String) : GridRow
}

private val GridRow.key: String
    get() = when (this) {
        is GridRow.Heading -> "heading-$index"
        is GridRow.Tile -> entry.id
        is GridRow.Footer -> "footer"
    }

private fun countsText(entries: List<LibraryEntry>): String {
    val videos = entries.count { it.isVideo }
    val photos = entries.size - videos
    fun plural(count: Int, word: String) = "$count $word" + if (count == 1) "" else "s"
    return when {
        videos == 0 -> plural(photos, "Photo")
        photos == 0 -> plural(videos, "Video")
        else -> "${plural(photos, "Photo")}, ${plural(videos, "Video")}"
    }
}

/** The Library tab: every picture on the phone and on the server, in one grid, like the iPhone's Photos app. */
@Composable
fun LibraryScreen(
    library: LibraryViewModel,
    backup: BackupViewModel,
    media: LibraryMedia,
    onRequestAccess: () -> Unit,
    onOpenSettings: () -> Unit,
    onDeleteAlbum: () -> Unit,
    onOpenLocked: (Album) -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    val locale = remember { Locale.getDefault() }
    val entries = library.entries
    val zoom = library.zoom
    val showingAlbumList = zoom == LibraryZoom.ALBUMS && library.openAlbum == null
    BackHandler(enabled = library.openAlbum != null && !library.selecting, onBack = library::leaveAlbum)
    val density = LocalDensity.current
    var headerHeightPx by remember { mutableIntStateOf(0) }
    var footerHeightPx by remember { mutableIntStateOf(0) }
    val topInset = with(density) { headerHeightPx.toDp() }
    val bottomInset = with(density) { footerHeightPx.toDp() } + BottomClearance

    val rows = remember(entries, zoom) {
        buildList {
            if (zoom == LibraryZoom.DAYS) {
                groupByDay(entries, zone, LocalDate.now(zone), locale).forEachIndexed { index, period ->
                    add(GridRow.Heading(index, period.label))
                    period.entries.forEach { add(GridRow.Tile(it)) }
                }
            } else {
                entries.forEach { add(GridRow.Tile(it)) }
            }
            add(GridRow.Footer(countsText(entries)))
        }
    }
    val periods = remember(entries, zoom) {
        when (zoom) {
            LibraryZoom.YEARS -> groupByYear(entries, zone)
            LibraryZoom.MONTHS -> groupByMonth(entries, zone, locale)
            else -> emptyList()
        }
    }
    val gridState = key(zoom) { rememberLazyGridState() }
    val subtitle by remember(entries, zoom, rows) { derivedStateOf { subtitleFor(zoom, entries, rows, gridState, zone, locale) } }

    Box(Modifier.fillMaxSize().background(ios.background)) {
        when {
            entries.isEmpty() && library.filter.active -> EmptyLibrary(
                title = "No Matches",
                message = if (library.filter.favoritesOnly && library.filter.query.isBlank()) {
                    "Tap the heart on a picture to add it to your favorites."
                } else {
                    "Nothing matches what you typed. Try a year, a month, a folder, or the word video."
                },
                action = null,
                onAction = {},
            )
            entries.isEmpty() && !backup.hasMediaAccess -> EmptyLibrary(
                title = "Allow Access to Your Photos",
                message = "Alex Photos needs permission to see the pictures on this phone. They are only ever sent to your own server.",
                action = "Allow Access",
                onAction = onRequestAccess,
            )
            entries.isEmpty() && (backup.loadingLibrary || library.loadingServer) -> EmptyLibrary("Loading…", "", null) {}
            entries.isEmpty() -> EmptyLibrary("No Photos or Videos", "Pictures taken on this phone, and anything already backed up, will show up here.", null) {}
            showingAlbumList -> AlbumList(
                albums = library.albums,
                media = media,
                inset = PaddingValues(top = topInset, bottom = bottomInset),
                onOpen = { album -> if (LockedPictures.isLockedAlbum(album)) onOpenLocked(album) else library.showAlbum(album) },
            )
            zoom == LibraryZoom.YEARS || zoom == LibraryZoom.MONTHS -> PeriodGrid(
                periods = periods,
                media = media,
                state = gridState,
                jumpToId = library.jumpToId,
                inset = PaddingValues(top = topInset, bottom = bottomInset),
                onJumpHandled = library::jumpHandled,
                onTap = { period ->
                    library.zoomInto(period.entries.first(), if (zoom == LibraryZoom.YEARS) LibraryZoom.MONTHS else LibraryZoom.DAYS)
                },
            )
            else -> PictureGrid(
                rows = rows,
                columns = library.columns,
                library = library,
                media = media,
                state = gridState,
                inset = PaddingValues(top = topInset, bottom = bottomInset),
                onSettled = { library.columns = it },
            )
        }

        Column(Modifier.align(Alignment.TopCenter).onSizeChanged { headerHeightPx = it.height }) {
            LibraryHeader(
                title = when {
                    library.selecting && library.selectedIds.isEmpty() -> "Select Items"
                    library.selecting -> selectionTitle(library.selectedIds.size)
                    library.openAlbum != null -> library.openAlbum!!.name
                    showingAlbumList -> "Albums"
                    else -> "Library"
                },
                subtitle = when {
                    library.selecting -> ""
                    showingAlbumList -> if (library.albums.size == 1) "1 Album" else "${library.albums.size} Albums"
                    else -> subtitle
                },
                selecting = library.selecting,
                canSelect = entries.isNotEmpty() && !showingAlbumList,
                onBack = if (library.openAlbum != null && !library.selecting) library::leaveAlbum else null,
                onToggleSelect = { if (library.selecting) library.stopSelecting() else library.startSelecting() },
                onCleanUp = library::startCleanUp,
                onDeleteAlbum = onDeleteAlbum.takeIf { library.openAlbum?.let(CustomAlbums::isCustom) == true },
                onOpenSettings = onOpenSettings,
            )
            if (!library.selecting && !showingAlbumList && (entries.isNotEmpty() || library.filter.active)) {
                FilterBar(library.filter, onQuery = library::changeSearch, onToggleFavorites = library::toggleFavoritesOnly)
            }
            var hideOnThisDay by rememberSaveable { mutableStateOf(false) }
            val onThisDay = remember(entries) { OnThisDay.pictures(entries, LocalDate.now(zone), zone) }
            if (!hideOnThisDay && onThisDay.isNotEmpty() && !library.selecting && !library.filter.active && !showingAlbumList &&
                library.openAlbum == null
            ) {
                OnThisDayStrip(onThisDay, media, zone, onOpen = library::open, onHide = { hideOnThisDay = true })
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).onSizeChanged { footerHeightPx = it.height },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            (library.serverProblem ?: (backup.serverStatus as? ServerStatus.Failed)?.message)?.let {
                ServerProblemBanner(it, onClick = onOpenSettings)
            }
            backup.storageNudgeMessage?.let { message ->
                StorageNudgeCard(message, onFreeUp = onOpenSettings, onNotNow = backup::dismissStorageNudge)
            }
            BackupBanner(backup.uploadState, onClick = onOpenSettings, onFinishedShownLongEnough = backup::dismissResult)
            if (!library.selecting && entries.isNotEmpty()) {
                ZoomSegmentedControl(zoom, inAlbum = library.openAlbum != null) { library.zoom = it }
            }
            Box(Modifier.height(BottomClearance))
        }
    }
}

private fun selectionTitle(count: Int) = if (count == 1) "1 Item Selected" else "$count Items Selected"

/** The date range of the pictures in view, or the totals for the broad Years and Months views. */
private fun subtitleFor(
    zoom: LibraryZoom,
    entries: List<LibraryEntry>,
    rows: List<GridRow>,
    state: LazyGridState,
    zone: ZoneId,
    locale: Locale,
): String {
    if (entries.isEmpty()) return ""
    if (zoom == LibraryZoom.YEARS || zoom == LibraryZoom.MONTHS) return countsText(entries)
    val visible = state.layoutInfo.visibleItemsInfo.mapNotNull { (rows.getOrNull(it.index) as? GridRow.Tile)?.entry }
    val newest = visible.firstOrNull() ?: entries.first()
    val oldest = visible.lastOrNull() ?: entries.last()
    return dateRangeLabel(newest.takenAt, oldest.takenAt, zone, locale)
}

@Composable
private fun LibraryHeader(
    title: String,
    subtitle: String,
    selecting: Boolean,
    canSelect: Boolean,
    onBack: (() -> Unit)?,
    onToggleSelect: () -> Unit,
    onCleanUp: () -> Unit,
    onDeleteAlbum: (() -> Unit)?,
    onOpenSettings: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(ios.bar).statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (onBack != null) {
            Box(Modifier.clickable(onClick = onBack).padding(end = 4.dp, top = 6.dp, bottom = 6.dp).semantics { contentDescription = "Back to albums" }) {
                ChevronLeftIcon(ios.blue, 28.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            // "12 Items Selected" is much longer than "Library", so it is set smaller and kept on one line.
            Text(title, color = ios.label, fontSize = if (selecting) 24.sp else 34.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (subtitle.isNotEmpty()) Text(subtitle, color = ios.secondaryLabel, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        if (onDeleteAlbum != null && !selecting) {
            Text(
                "Delete album",
                color = ios.red,
                fontSize = 17.sp,
                modifier = Modifier.clickable(onClick = onDeleteAlbum).padding(horizontal = 8.dp, vertical = 10.dp),
            )
        } else if (canSelect && !selecting) {
            Text(
                "Clean up",
                color = ios.blue,
                fontSize = 17.sp,
                modifier = Modifier.clickable(onClick = onCleanUp).padding(horizontal = 8.dp, vertical = 10.dp),
            )
        }
        if (canSelect) {
            Text(
                if (selecting) "Cancel" else "Select",
                color = ios.blue,
                fontSize = 17.sp,
                fontWeight = if (selecting) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.clickable(onClick = onToggleSelect).padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
        if (!selecting) {
            Box(
                Modifier.clickable(onClick = onOpenSettings).padding(horizontal = 10.dp, vertical = 8.dp).semantics { contentDescription = "Settings" },
            ) {
                GearIcon(ios.blue, 26.dp)
            }
        }
    }
}

/** A row of pictures from today's date in earlier years, under the search box. */
@Composable
private fun OnThisDayStrip(
    pictures: List<LibraryEntry>,
    media: LibraryMedia,
    zone: ZoneId,
    onOpen: (LibraryEntry) -> Unit,
    onHide: () -> Unit,
) {
    val today = remember { LocalDate.now(zone) }
    Column(Modifier.fillMaxWidth().background(ios.bar).padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("On this day", color = ios.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                "✕",
                color = ios.secondaryLabel,
                fontSize = 15.sp,
                modifier = Modifier.clickable(onClick = onHide).padding(8.dp).semantics { contentDescription = "Hide On this day" },
            )
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(pictures, key = { it.id }) { entry ->
                Column(Modifier.clickable { onOpen(entry) }) {
                    Box(Modifier.size(84.dp).clip(RoundedCornerShape(8.dp)).background(ios.tilePlaceholder)) {
                        EntryThumbnail(entry, media, 256, Modifier.fillMaxSize())
                    }
                    Text(OnThisDay.yearsAgoLabel(entry, today, zone), color = ios.secondaryLabel, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

/** Shown when the phone is nearly full and backed-up pictures could make room; "Free up space" opens Settings. */
@Composable
private fun StorageNudgeCard(message: String, onFreeUp: () -> Unit, onNotNow: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ios.bar)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(message, color = ios.label, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("Free up space", color = ios.blue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onFreeUp))
            Text("Not now", color = ios.secondaryLabel, fontSize = 15.sp, modifier = Modifier.clickable(onClick = onNotNow))
        }
    }
}

/** The search box and the favorites heart, under the title. */
@Composable
private fun FilterBar(filter: LibraryFilter, onQuery: (String) -> Unit, onToggleFavorites: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(ios.bar).padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(ios.segmentedTrack).padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (filter.query.isEmpty()) {
                    Text("Search: June 2024, video, camera", color = ios.secondaryLabel, fontSize = 15.sp, maxLines = 1)
                }
                BasicTextField(
                    value = filter.query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(color = ios.label, fontSize = 15.sp),
                    cursorBrush = SolidColor(ios.blue),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search" },
                )
            }
            if (filter.query.isNotEmpty()) {
                Text(
                    "✕",
                    color = ios.secondaryLabel,
                    fontSize = 15.sp,
                    modifier = Modifier.clickable { onQuery("") }.padding(start = 8.dp).semantics { contentDescription = "Clear search" },
                )
            }
        }
        Box(
            Modifier
                .clickable(onClick = onToggleFavorites)
                .padding(6.dp)
                .semantics { contentDescription = if (filter.favoritesOnly) "Favorites only, on" else "Favorites only, off" },
        ) {
            HeartIcon(ios.blue, filter.favoritesOnly, 26.dp)
        }
    }
}

@Composable
private fun EmptyLibrary(title: String, message: String, action: String?, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = ios.label, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (message.isNotEmpty()) {
            Text(message, color = ios.secondaryLabel, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
        if (action != null) {
            Text(
                action,
                color = ios.blue,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 16.dp).clickable(onClick = onAction).padding(12.dp),
            )
        }
    }
}

/** The grid of pictures for the Days and All views. Spreading two fingers makes them bigger; pinching makes them smaller. */
@Composable
private fun PictureGrid(
    rows: List<GridRow>,
    columns: Int,
    library: LibraryViewModel,
    media: LibraryMedia,
    state: LazyGridState,
    inset: PaddingValues,
    onSettled: (Int) -> Unit,
) {
    // While two fingers are down the grid lays itself out in whole columns and is scaled so that the picture size
    // follows the fingers smoothly. On release it settles on a resting column count with a short animation.
    val restingColumns by rememberUpdatedState(columns)
    val settled by rememberUpdatedState(onSettled)
    var pinchZoom by remember { mutableFloatStateOf(1f) }
    var pinching by remember { mutableStateOf(false) }
    val settling = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val smoothColumns = columnsWhilePinching(columns, pinchZoom)
    val shownColumns = if (pinching) layoutColumns(smoothColumns) else columns
    val pixels = previewPixelsFor(shownColumns)
    LaunchedEffect(library.jumpToId, rows) {
        val target = library.jumpToId ?: return@LaunchedEffect
        val index = rows.indexOfFirst { it is GridRow.Tile && it.entry.id == target }
        if (index >= 0) state.scrollToItem(index)
        library.jumpHandled()
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(shownColumns),
        state = state,
        contentPadding = inset,
        horizontalArrangement = Arrangement.spacedBy(LocalAppearance.current.tileGapDp.dp),
        verticalArrangement = Arrangement.spacedBy(LocalAppearance.current.tileGapDp.dp),
        modifier = Modifier
            .fillMaxSize()
            .pinchToResize(
                onZoom = { zoom ->
                    pinchZoom = zoom
                    pinching = true
                },
                onEnd = {
                    val smooth = columnsWhilePinching(restingColumns, pinchZoom)
                    val resting = settleColumns(smooth)
                    pinching = false
                    pinchZoom = 1f
                    settled(resting)
                    scope.launch {
                        settling.snapTo(resting / smooth)
                        settling.animateTo(1f, tween(durationMillis = SETTLE_MILLISECONDS))
                    }
                },
            )
            .clipToBounds()
            .graphicsLayer {
                val scale = if (pinching) shownColumns / smoothColumns else settling.value
                scaleX = scale
                scaleY = scale
            },
    ) {
        items(
            items = rows,
            key = { it.key },
            span = { row -> if (row is GridRow.Tile) GridItemSpan(1) else GridItemSpan(maxLineSpan) },
        ) { row ->
            when (row) {
                is GridRow.Heading -> Text(
                    row.label,
                    color = ios.label,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                )
                is GridRow.Tile -> LibraryTile(
                    entry = row.entry,
                    media = media,
                    pixels = pixels,
                    selecting = library.selecting,
                    selected = row.entry.id in library.selectedIds,
                    tappable = canTapPictures(shownColumns),
                    showBadges = shownColumns <= MOST_COLUMNS_WITH_BADGES,
                    onClick = { if (library.selecting) library.toggleSelected(row.entry) else library.open(row.entry) },
                )
                is GridRow.Footer -> Text(
                    row.text,
                    color = ios.secondaryLabel,
                    fontSize = 17.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                )
            }
        }
    }
}

/**
 * Follows two fingers moving apart or together, without getting in the way of one-finger scrolling. [onZoom] is
 * called as the fingers move with how much they have spread since the pinch began; [onEnd] when they lift.
 */
private fun Modifier.pinchToResize(onZoom: (Float) -> Unit, onEnd: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var zoom = 1f
        var pinched = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                zoom *= event.calculateZoom()
                pinched = true
                onZoom(zoom)
                // Keep the grid from also scrolling while it is being resized.
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
        if (pinched) onEnd()
    }
}

/** Previews are loaded in a few sizes rather than one per column count, so a pinch does not reload everything. */
private fun previewPixelsFor(columns: Int): Int = when {
    columns >= 9 -> 128
    columns >= 5 -> 256
    columns >= 2 -> 384
    else -> 640
}

@Composable
private fun LibraryTile(
    entry: LibraryEntry,
    media: LibraryMedia,
    pixels: Int,
    selecting: Boolean,
    selected: Boolean,
    tappable: Boolean,
    showBadges: Boolean,
    onClick: () -> Unit,
) {
    val description = buildString {
        append(if (entry.isVideo) "Video" else "Photo")
        if (entry.isBackedUp) append(", backed up")
        if (selected) append(", selected")
    }
    Box(
        Modifier
            .aspectRatio(1f)
            .background(ios.tilePlaceholder)
            .semantics { contentDescription = description }
            .clickable(enabled = tappable, onClick = onClick),
    ) {
        EntryThumbnail(entry, media, pixels, Modifier.fillMaxSize())
        if (entry.isVideo && showBadges) {
            Text("▶", color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomStart).padding(6.dp), style = whiteGlyphStyle)
        }
        if (entry.isBackedUp && !selecting && showBadges) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { CloudCheckBadge(Color.White, 15.dp) }
        }
        if (selecting && tappable) {
            Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) { SelectionCircle(selected, ios.blue, 24.dp) }
        }
    }
}

private val whiteGlyphStyle = TextStyle(shadow = Shadow(Color(0x99000000), Offset(0f, 1f), 3f))

/** The Years and Months views: one big tile per period with its name written across the first picture. */
@Composable
private fun PeriodGrid(
    periods: List<Period>,
    media: LibraryMedia,
    state: LazyGridState,
    jumpToId: String?,
    inset: PaddingValues,
    onJumpHandled: () -> Unit,
    onTap: (Period) -> Unit,
) {
    val screenWidth = LocalContext.current.resources.displayMetrics.widthPixels
    LaunchedEffect(jumpToId, periods) {
        val target = jumpToId ?: return@LaunchedEffect
        val index = periods.indexOfFirst { period -> period.entries.any { it.id == target } }
        if (index >= 0) state.scrollToItem(index)
        onJumpHandled()
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = state,
        contentPadding = inset,
        horizontalArrangement = Arrangement.spacedBy(LocalAppearance.current.tileGapDp.dp),
        verticalArrangement = Arrangement.spacedBy(LocalAppearance.current.tileGapDp.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(periods, key = { it.label }) { period ->
            Box(Modifier.aspectRatio(0.78f).background(ios.tilePlaceholder).clickable { onTap(period) }) {
                EntryThumbnail(period.entries.first(), media, screenWidth / 2, Modifier.fillMaxSize())
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000))))
                        .padding(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 12.dp),
                ) {
                    Text(period.label, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, style = whiteGlyphStyle)
                }
            }
        }
    }
}

/** The "Years  Months  Days  All" switcher that floats above the tab bar. */
@Composable
private fun ZoomSegmentedControl(selected: LibraryZoom, inAlbum: Boolean, onSelect: (LibraryZoom) -> Unit) {
    Row(
        Modifier
            .padding(bottom = 8.dp)
            .shadow(6.dp, RoundedCornerShape(50), clip = false, ambientColor = Color(0x22000000), spotColor = Color(0x33000000))
            .clip(RoundedCornerShape(50))
            .background(ios.segmentedTrack)
            .padding(3.dp),
    ) {
        // Inside a folder the Albums button would only lead back out, so the arrow at the top does that instead.
        for (level in LibraryZoom.entries.filter { !inAlbum || it != LibraryZoom.ALBUMS }) {
            val isSelected = level == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) ios.segmentedSelected else Color.Transparent)
                    .clickable { onSelect(level) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    level.label,
                    color = ios.label,
                    fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}

/** The list of folders: a square cover (the newest picture in the folder), the folder's name and how many it holds. */
@Composable
private fun AlbumList(albums: List<Album>, media: LibraryMedia, inset: PaddingValues, onOpen: (Album) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = inset.calculateTopPadding() + 12.dp,
            bottom = inset.calculateBottomPadding() + 12.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(albums, key = { it.folder ?: "" }) { album ->
            Column(Modifier.clickable { onOpen(album) }) {
                if (LockedPictures.isLockedAlbum(album)) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(ios.tilePlaceholder),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("🔒", fontSize = 44.sp)
                    }
                } else {
                    EntryThumbnail(
                        album.entries.first(),
                        media,
                        384,
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)),
                    )
                }
                Text(
                    album.name,
                    color = ios.label,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(album.entries.size.toString(), color = ios.secondaryLabel, fontSize = 14.sp)
            }
        }
    }
}

/** Says why pictures that are only on the server are missing from the grid, instead of leaving them out silently. */
@Composable
private fun ServerProblemBanner(message: String, onClick: () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ios.bar)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text("Showing only what is on this phone", color = ios.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(message, color = ios.secondaryLabel, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** A slim strip along the bottom while a backup is running; tapping it opens Settings. */
@Composable
private fun BackupBanner(state: UploadState, onClick: () -> Unit, onFinishedShownLongEnough: () -> Unit) {
    LaunchedEffect(state) {
        // A backup that went well does not need to stay on screen; one with a problem does, until it is read.
        if (state is UploadState.Finished && state.problem == null) {
            delay(FINISHED_BANNER_MILLISECONDS)
            onFinishedShownLongEnough()
        }
    }
    val text = when (state) {
        is UploadState.Running -> if (state.total == 0) "Getting ready to back up…" else "Backing up ${state.done + 1} of ${state.total}"
        is UploadState.Waiting -> state.reason
        is UploadState.PreparingPreviews -> "Preparing previews…"
        is UploadState.Finished -> state.summary.text()
        UploadState.Idle -> return
    }
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ios.bar)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CloudUploadIcon(ios.blue, 18.dp)
            Text(text, color = ios.label, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp))
        }
        if (state is UploadState.Running && state.total > 0) {
            LinearProgressIndicator(
                progress = { BackupNotifications.permille(state.bytesDone, state.bytesTotal) / 1000f },
                color = ios.blue,
                trackColor = ios.separator,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
    }
}

/** The bar along the bottom while choosing pictures: two delete buttons above; share on the left, back up on the right. */
@Composable
fun SelectionToolbar(
    chosen: List<LibraryEntry>,
    canBackUp: Boolean,
    onShare: () -> Unit,
    onBackUp: () -> Unit,
    onDeleteLocally: () -> Unit,
    onDeleteOnServer: () -> Unit,
    onSaveToPhone: () -> Unit,
    onAddToAlbum: () -> Unit,
    onRemoveFromAlbum: (() -> Unit)?,
    lockLabel: String,
    onLock: () -> Unit,
) {
    val canShare = chosen.any { it.isOnPhone }
    val needBackup = chosen.count { it.isOnPhone && !it.isBackedUp }
    Column(Modifier.fillMaxWidth().background(ios.bar)) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(ios.separator))
        val canDeleteLocally = SelectionDelete.canDeleteLocally(chosen)
        val canDeleteOnServer = SelectionDelete.canDeleteOnServer(chosen)
        val canSave = SelectionSave.canSave(chosen)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Add to Album",
                color = if (chosen.isNotEmpty()) ios.blue else ios.separator,
                fontSize = 15.sp,
                modifier = Modifier.clickable(enabled = chosen.isNotEmpty(), onClick = onAddToAlbum).padding(8.dp),
            )
            if (onRemoveFromAlbum != null) {
                Text(
                    "Remove from Album",
                    color = if (chosen.isNotEmpty()) ios.blue else ios.separator,
                    fontSize = 15.sp,
                    modifier = Modifier.clickable(enabled = chosen.isNotEmpty(), onClick = onRemoveFromAlbum).padding(8.dp),
                )
            }
            Text(
                lockLabel,
                color = if (chosen.isNotEmpty()) ios.blue else ios.separator,
                fontSize = 15.sp,
                modifier = Modifier.clickable(enabled = chosen.isNotEmpty(), onClick = onLock).padding(8.dp),
            )
            Text(
                "Delete locally",
                color = if (canDeleteLocally) ios.red else ios.separator,
                fontSize = 15.sp,
                modifier = Modifier.clickable(enabled = canDeleteLocally, onClick = onDeleteLocally).padding(8.dp),
            )
            Text(
                "Save to Phone",
                color = if (canSave) ios.blue else ios.separator,
                fontSize = 15.sp,
                modifier = Modifier.clickable(enabled = canSave, onClick = onSaveToPhone).padding(8.dp),
            )
            Text(
                "Delete on server",
                color = if (canDeleteOnServer) ios.red else ios.separator,
                fontSize = 15.sp,
                modifier = Modifier.clickable(enabled = canDeleteOnServer, onClick = onDeleteOnServer).padding(8.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.clickable(enabled = canShare, onClick = onShare).padding(8.dp)) {
                ShareIcon(if (canShare) ios.blue else ios.separator, 26.dp)
            }
            // The count takes whatever room the two buttons leave, on one line, however many digits it has.
            Text(
                if (chosen.isEmpty()) "Select Items" else selectionTitle(chosen.size),
                color = ios.label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            val enabled = canBackUp && needBackup > 0
            Row(Modifier.clickable(enabled = enabled, onClick = onBackUp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CloudUploadIcon(if (enabled) ios.blue else ios.separator, 26.dp)
                Text("Back Up", color = if (enabled) ios.blue else ios.separator, fontSize = 15.sp, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}
