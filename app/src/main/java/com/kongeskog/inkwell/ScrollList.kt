package com.kongeskog.inkwell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val Overlap = 32.dp
private val MinThumb = 28.dp
private val MinThumbTravel = 6.dp

private data class ScrollMetrics(
    val progress: Float,
    val thumbFraction: Float,
)

/**
 * E Ink list with natural momentum scrolling (no overscroll stretch) and a visible proportional
 * scrollbar (up/down page chevrons + 8dp outlined track with proportional thumb + tap/drag scrub).
 * Adapted from kompakt-stocks/ScrollList.kt.
 */
@Composable
fun ScrollList(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val overlap = with(LocalDensity.current) { Overlap.toPx() }
    val scrollable by remember(state) { derivedStateOf { state.canScrollForward || state.canScrollBackward } }
    fun page(direction: Int) = scope.launch {
        val info = state.layoutInfo
        val height = info.viewportEndOffset - info.viewportStartOffset
        if (height > 0) state.scrollBy(direction * (height - overlap).coerceAtLeast(1f))
    }

    Row(modifier) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            NoOverscroll {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                    content = content,
                )
            }
        }
        // Keep the 40dp rail reserved so content never shifts sideways when scrollability toggles.
        Column(
            Modifier.fillMaxHeight().width(40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!scrollable) return@Column
            Chevron(
                if (state.canScrollBackward) com.mudita.mmd.R.drawable.chevron_filled_up
                else com.mudita.mmd.R.drawable.chevron_dotted_up,
                stringResource(R.string.page_up),
                state.canScrollBackward,
            ) { page(-1) }
            Track(state, Modifier.weight(1f)) { f -> scope.launch { jump(state, f) } }
            Chevron(
                if (state.canScrollForward) com.mudita.mmd.R.drawable.chevron_filled_down
                else com.mudita.mmd.R.drawable.chevron_dotted_down,
                stringResource(R.string.page_down),
                state.canScrollForward,
            ) { page(1) }
        }
    }
}

@Composable
private fun Chevron(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    // 24dp icon with 16dp vertical padding -> 56dp tall tappable target, matching MMD.
    Icon(
        painterResource(icon),
        label,
        Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 16.dp)
            .size(24.dp),
        tint = Color.Black,
    )
}

@Composable
private fun Track(state: LazyListState, modifier: Modifier, onScrub: (Float) -> Unit) {
    val metrics by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            val visible = info.visibleItemsInfo
            val first = visible.firstOrNull()
            val total = info.totalItemsCount
            val viewport = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
            if (first == null || total == 0) {
                ScrollMetrics(progress = 0f, thumbFraction = 1f)
            } else {
                // Estimate total content height cleanly: if every item is visible, sum exact sizes;
                // otherwise use visible average so heterogeneous detail/settings items stay proportional.
                val totalContentHeight = if (visible.size >= total) {
                    val last = visible.last()
                    ((last.offset + last.size) - first.offset).toFloat().coerceAtLeast(viewport.toFloat())
                } else {
                    val average = visible.sumOf { it.size }.toFloat() / visible.size
                    (average * total).coerceAtLeast(viewport.toFloat())
                }

                val thumbFraction = (viewport.toFloat() / totalContentHeight).coerceIn(0f, 1f)
                val range = totalContentHeight - viewport
                val progress = when {
                    !state.canScrollBackward -> 0f
                    !state.canScrollForward -> 1f
                    range <= 0f -> 0f
                    else -> {
                        val average = totalContentHeight / total
                        val scrolled = first.index * average - (first.offset - info.viewportStartOffset)
                        (scrolled / range).coerceIn(0f, 1f)
                    }
                }
                ScrollMetrics(progress = progress, thumbFraction = thumbFraction)
            }
        }
    }

    val density = LocalDensity.current
    val minThumbPx = with(density) { MinThumb.toPx() }
    val minTravelPx = with(density) { MinThumbTravel.toPx() }

    fun thumbHeightFor(trackHeight: Float): Float {
        if (trackHeight <= 0f) return 0f
        val maxThumb = (trackHeight - minTravelPx).coerceAtLeast(minOf(minThumbPx, trackHeight))
        return (trackHeight * metrics.thumbFraction).coerceIn(minOf(minThumbPx, maxThumb), maxThumb)
    }

    fun yToFraction(y: Float, trackHeight: Float): Float {
        val h = thumbHeightFor(trackHeight)
        val travel = (trackHeight - h).coerceAtLeast(1f)
        return ((y - h / 2f) / travel).coerceIn(0f, 1f)
    }

    Box(
        modifier
            .width(40.dp)
            .pointerInput(state) {
                detectTapGestures { offset ->
                    onScrub(yToFraction(offset.y, size.height.toFloat()))
                }
            }
            .pointerInput(state) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    onScrub(yToFraction(change.position.y, size.height.toFloat()))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            Modifier
                .fillMaxHeight()
                .width(8.dp)
                .border(1.dp, Color.Black, RoundedCornerShape(4.dp)),
        ) {
            val h = thumbHeightFor(size.height)
            val top = (size.height - h) * metrics.progress
            drawRoundRect(
                Color.Black,
                topLeft = Offset(0f, top),
                size = Size(size.width, h),
                cornerRadius = CornerRadius(size.width / 2),
            )
        }
    }
}

/** Jumps immediately (no animation) to the requested share of the scrollable distance. */
private suspend fun jump(state: LazyListState, fraction: Float) {
    val total = state.layoutInfo.totalItemsCount
    if (total == 0) return
    when {
        fraction <= 0.02f -> state.scrollToItem(0)
        fraction >= 0.98f -> {
            state.scrollToItem(total - 1)
            state.scrollBy(Float.MAX_VALUE / 4)
        }
        else -> {
            val info = state.layoutInfo
            val shown = info.visibleItemsInfo
            if (shown.isEmpty()) return
            val viewport = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
            val average = shown.sumOf { it.size }.toFloat() / shown.size
            val range = (average * total - viewport).coerceAtLeast(0f)
            val target = (fraction * range).coerceAtLeast(0f)
            val index = (target / average).toInt().coerceIn(0, total - 1)
            state.scrollToItem(index, (target - index * average).toInt())
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoOverscroll(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalOverscrollConfiguration provides null, content = content)
