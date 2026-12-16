package com.shamle.chemphotojournal.ui.compare

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.compare.CompareLayout
import com.shamle.chemphotojournal.core.model.describe
import com.shamle.chemphotojournal.data.repo.PhotoDetails
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.ZoomState
import com.shamle.chemphotojournal.ui.components.ZoomableImage
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CompareViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val photos: PhotoRepository,
) : ViewModel() {
    /** Photo ids in display order. Starts from the `compare/{ids}` route argument. */
    val ids = MutableStateFlow(CompareLayout.parseIds(savedState.get<String>("ids")))

    /** Live details for each compared photo (so the star updates immediately); missing photos are dropped. */
    val panes = ids.flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptyList())
        else combine(list.map { photos.observeDetails(it) }) { arr -> arr.filterNotNull() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggleFavorite(d: PhotoDetails) {
        viewModelScope.launch { photos.setFavorite(d.photo.id, !d.photo.favorite) }
    }

    fun remove(id: Long) = ids.update { if (it.size > CompareLayout.MIN_PHOTOS) it - id else it }

    fun move(id: Long, delta: Int) = ids.update { list ->
        val i = list.indexOf(id)
        val j = i + delta
        if (i < 0 || j !in list.indices) list else list.toMutableList().also { it[i] = list[j]; it[j] = list[i] }
    }

    fun reverse() = ids.update { it.reversed() }
}

private val OnDark = Color.White
private val Scrim = Color(0x99000000)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CompareScreen(onBack: () -> Unit, vm: CompareViewModel = hiltViewModel()) {
    val panes by vm.panes.collectAsStateWithLifecycle()
    var sync by rememberSaveable { mutableStateOf(false) }
    var info by rememberSaveable { mutableStateOf(false) }
    var fullscreen by rememberSaveable { mutableStateOf<Long?>(null) }
    val sharedZoom = remember { ZoomState() }
    val paneZoom = remember { HashMap<Long, ZoomState>() }
    fun zoomFor(id: Long): ZoomState = if (sync) sharedZoom else paneZoom.getOrPut(id) { ZoomState() }

    BackHandler(enabled = fullscreen != null) { fullscreen = null }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("Compare${panes?.let { " (${it.size})" }.orEmpty()}") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if ((panes?.size ?: 0) == 2) {
                        IconButton(onClick = vm::reverse) { Icon(Icons.Outlined.SwapHoriz, "Swap photos") }
                    }
                    IconButton(onClick = { sharedZoom.reset(); paneZoom.values.forEach { it.reset() } }) {
                        Icon(Icons.Outlined.FitScreen, "Reset zoom")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black, titleContentColor = OnDark,
                    navigationIconContentColor = OnDark, actionIconContentColor = OnDark,
                ),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleChip("Sync zoom", Icons.Outlined.Link, sync) {
                    sync = it
                    if (it) sharedZoom.reset()
                }
                ToggleChip("Info", Icons.Outlined.Info, info) { info = it }
            }
            val list = panes
            when {
                list == null -> Unit
                list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("These photos are no longer available.", color = OnDark.copy(alpha = 0.7f))
                }
                else -> BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(8.dp).navigationBarsPadding()) {
                    val layout = CompareLayout.forCount(list.size, landscape = maxWidth > maxHeight)
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        var next = 0
                        layout.rows.forEachIndexed { r, count ->
                            Row(Modifier.weight(layout.rowWeights[r]).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                repeat(count) {
                                    val idx = next++
                                    val d = list.getOrNull(idx)
                                    if (d != null) {
                                        Pane(
                                            d = d, index = idx, count = list.size, showInfo = info,
                                            zoom = zoomFor(d.photo.id), modifier = Modifier.weight(1f).fillMaxSize(),
                                            onFavorite = { vm.toggleFavorite(d) },
                                            onExpand = { fullscreen = d.photo.id },
                                            onMove = { vm.move(d.photo.id, it) },
                                            onRemove = { vm.remove(d.photo.id) },
                                        )
                                    } else Box(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
        val list = panes
        val start = list?.indexOfFirst { it.photo.id == fullscreen } ?: -1
        if (list != null && start >= 0) FullScreenViewer(list, start, vm::toggleFavorite) { fullscreen = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToggleChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onChange: (Boolean) -> Unit) {
    FilterChip(
        selected = selected, onClick = { onChange(!selected) }, label = { Text(label) },
        leadingIcon = { Icon(icon, null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color(0xFF1E1E1E), labelColor = OnDark, iconColor = OnDark,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Pane(
    d: PhotoDetails,
    index: Int,
    count: Int,
    showInfo: Boolean,
    zoom: ZoomState,
    modifier: Modifier,
    onFavorite: () -> Unit,
    onExpand: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFF111111))) {
        ZoomableImage(d.photo.mediaStoreUri, d.photo.localDisplayName, Modifier.fillMaxSize(), state = zoom)

        // Header: title (tap to expand), best star and the overflow menu.
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = CircleShape, color = Scrim, contentColor = OnDark,
                modifier = Modifier.weight(1f, fill = false).clip(CircleShape).clickable(onClick = onExpand),
            ) {
                Row(Modifier.padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${'A' + index}  ${d.code.ifBlank { d.compound?.displayName ?: "Photo" }}",
                        style = CodeTextStyle.copy(fontSize = MaterialTheme.typography.labelLarge.fontSize),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(Icons.Outlined.Fullscreen, "Full screen", modifier = Modifier.padding(start = 6.dp).size(18.dp))
                }
            }
            Box(Modifier.weight(1f))
            PaneButton(onClick = onFavorite) {
                Icon(
                    if (d.photo.favorite) Icons.Filled.Star else Icons.Outlined.StarOutline, "Best photo",
                    tint = if (d.photo.favorite) MaterialTheme.colorScheme.tertiary else OnDark,
                )
            }
            Box {
                PaneButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Move earlier") }, enabled = index > 0, onClick = { menu = false; onMove(-1) })
                    DropdownMenuItem(text = { Text("Move later") }, enabled = index < count - 1, onClick = { menu = false; onMove(1) })
                    DropdownMenuItem(text = { Text("Remove from comparison") }, enabled = count > CompareLayout.MIN_PHOTOS, onClick = { menu = false; onRemove() })
                }
            }
        }

        if (showInfo) InfoOverlay(d, Modifier.align(Alignment.BottomStart).padding(6.dp))
    }
}

@Composable
private fun PaneButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.padding(start = 4.dp).size(44.dp).clip(CircleShape).background(Scrim).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfoOverlay(d: PhotoDetails, modifier: Modifier = Modifier) {
    val byId = d.values.associateBy { it.fieldId }
    val pills = d.fields.filter { it.active }.mapNotNull { f -> byId[f.id]?.describe(f)?.takeIf { it.isNotBlank() } }.take(6)
    Surface(shape = RoundedCornerShape(12.dp), color = Scrim, contentColor = OnDark, modifier = modifier) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(d.code.ifBlank { "—" }, style = CodeTextStyle.copy(fontSize = MaterialTheme.typography.labelLarge.fontSize), maxLines = 1, overflow = TextOverflow.Ellipsis)
            d.compound?.let { Text(it.displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(Formats.dateTime(d.photo.capturedAt), style = MaterialTheme.typography.labelSmall, color = OnDark.copy(alpha = 0.75f), maxLines = 1)
            if (pills.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                pills.forEach { p ->
                    Surface(shape = CircleShape, color = Color(0x33FFFFFF)) {
                        Text(p, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                }
            }
        }
    }
}

/** Single-photo viewer over the comparison: pinch/double-tap zoom, swipe between the compared photos. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullScreenViewer(list: List<PhotoDetails>, startIndex: Int, onFavorite: (PhotoDetails) -> Unit, onClose: () -> Unit) {
    val pager = rememberPagerState(initialPage = startIndex) { list.size }
    val zooms = remember { HashMap<Long, ZoomState>() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { list[it].photo.id }) { page ->
            val d = list[page]
            ZoomableImage(d.photo.mediaStoreUri, d.photo.localDisplayName, Modifier.fillMaxSize(), state = zooms.getOrPut(d.photo.id) { ZoomState() })
        }
        val current = list.getOrNull(pager.currentPage)
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PaneButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Close", tint = OnDark) }
            Surface(shape = CircleShape, color = Scrim, contentColor = OnDark, modifier = Modifier.padding(start = 8.dp)) {
                Text(
                    "${pager.currentPage + 1}/${list.size}  ${current?.code.orEmpty()}",
                    style = CodeTextStyle.copy(fontSize = MaterialTheme.typography.labelLarge.fontSize),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), maxLines = 1,
                )
            }
            Box(Modifier.weight(1f))
            if (current != null) PaneButton(onClick = { onFavorite(current) }) {
                Icon(
                    if (current.photo.favorite) Icons.Filled.Star else Icons.Outlined.StarOutline, "Best photo",
                    tint = if (current.photo.favorite) MaterialTheme.colorScheme.tertiary else OnDark,
                )
            }
        }
    }
}
