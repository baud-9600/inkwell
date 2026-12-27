package com.kongeskog.inkwell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.bottom_sheet.ModalBottomSheetMMD
import com.mudita.mmd.components.bottom_sheet.rememberModalBottomSheetMMDState
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.chips.FilterChipMMD
import com.mudita.mmd.components.radio_button.RadioButtonMMD
import com.mudita.mmd.components.text.TextMMD

@Composable
fun BrowseTab(
    listState: LazyListState,
    filter: BrowseFilter,
    onFilterChange: (BrowseFilter) -> Unit,
    onOpenApp: (CatalogApp) -> Unit,
) {
    var sortSheetOpen by remember { mutableStateOf(false) }

    val allApps = Repo.catalog
    val bindings = Repo.bindings
    val updates = Repo.updates
    val showIcons = Repo.settings.showIconsInBrowse

    val filtered = remember(allApps, filter) {
        filterAndSort(allApps, "", filter, categoryFilter = null)
    }

    LaunchedEffect(filter) {
        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
            listState.scrollToItem(0)
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Single-line compact filter & sort bar (stable width, zero reflow).
        FilterBar(
            filter = filter,
            onFilterChange = onFilterChange,
            onOpenSort = { sortSheetOpen = true },
        )

        // Quiet offline or loading banner when catalog already exists on disk.
        val fetchedAt = Repo.catalogFetchedAt
        when {
            Repo.catalogLoading && allApps.isNotEmpty() -> {
                StatusStrip(Repo.catalogProgress.ifBlank { "Refreshing catalog…" })
            }
            Repo.offline && allApps.isNotEmpty() && fetchedAt != null -> {
                StatusStrip("Offline — cached catalog (${formatAge(fetchedAt)})")
            }
            Repo.catalogError != null && allApps.isNotEmpty() -> {
                StatusStrip("${Repo.catalogError} · showing cached catalog")
            }
        }

        SolidDivider(thickness = 1.dp)

        when {
            allApps.isEmpty() && Repo.catalogLoading -> {
                CenteredState(
                    text = Repo.catalogProgress.ifBlank { "Loading community catalog…" },
                    modifier = Modifier.weight(1f),
                    loading = true,
                )
            }
            allApps.isEmpty() && Repo.catalogError != null -> {
                CenteredState(
                    text = "Could not load catalog.\n${Repo.catalogError}",
                    modifier = Modifier.weight(1f),
                    actionLabel = "Retry",
                    onAction = { Repo.refreshCatalog() },
                )
            }
            filtered.isEmpty() -> {
                CenteredState(
                    text = "No apps match your filters",
                    modifier = Modifier.weight(1f),
                    actionLabel = if (filter.hasActiveToggle) "Clear filters" else null,
                    onAction = {
                        onFilterChange(filter.copy(mmdOnly = false, directOnly = false, ossOnly = false))
                    },
                )
            }
            else -> {
                ScrollList(Modifier.weight(1f), state = listState) {
                    items(filtered, key = { it.appKey }) { app ->
                        AppListRow(
                            app = app,
                            isInstalled = app.appKey in bindings,
                            hasUpdate = app.appKey in updates,
                            showIcon = showIcons,
                            onClick = { onOpenApp(app) },
                        )
                        DottedDivider(Modifier.padding(start = 16.dp))
                    }
                }
            }
        }
    }

    if (sortSheetOpen) {
        SortBottomSheet(
            selected = filter.sort,
            onSelect = {
                onFilterChange(filter.copy(sort = it))
                sortSheetOpen = false
            },
            onDismiss = { sortSheetOpen = false },
        )
    }
}

/**
 * Condensed E Ink search screen: replaces both TopAppBar and TabRow with a single 56dp
 * search header, tight 42dp filter strip, and 60dp equal-height 2-line result rows so
 * 4+ results remain visible even with the soft keyboard open on 480×800.
 */
@Composable
fun CondensedSearchScreen(
    listState: LazyListState,
    query: String,
    autoFocus: Boolean,
    onQueryChange: (String) -> Unit,
    filter: BrowseFilter,
    onFilterChange: (BrowseFilter) -> Unit,
    onClose: () -> Unit,
    onOpenApp: (CatalogApp) -> Unit,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var sortSheetOpen by remember { mutableStateOf(false) }

    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            try {
                focusRequester.requestFocus()
                keyboard?.show()
            } catch (_: Exception) {
            }
        }
    }

    val allApps = Repo.catalog
    val bindings = Repo.bindings
    val updates = Repo.updates
    val showIcons = Repo.settings.showIconsInBrowse

    val filtered = remember(allApps, query, filter) {
        filterAndSort(allApps, query, filter, categoryFilter = null)
    }

    LaunchedEffect(query, filter) {
        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
            listState.scrollToItem(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .imePadding(),
    ) {
        // Single 56dp search-focused top bar (replaces InkAppBar + InkTabRow)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .background(Color.White)
                .padding(start = 2.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    focus.clearFocus()
                    keyboard?.hide()
                    onClose()
                },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Close search",
                    tint = Color.Black,
                )
            }

            val pillShape = RoundedCornerShape(20.dp)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .background(Color.White, pillShape)
                    .border(2.dp, Color.Black, pillShape)
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        TextMMD(
                            text = "Search apps…",
                            fontSize = 15.sp,
                            color = Color.Black,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp,
                            color = Color.Black,
                            fontWeight = FontWeight.Medium,
                        ),
                        singleLine = true,
                        cursorBrush = SolidColor(Color.Black),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focus.clearFocus()
                                keyboard?.hide()
                            },
                        ),
                    )
                }
                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clickable { onQueryChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Clear,
                            contentDescription = "Clear search",
                            tint = Color.Black,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            TextMMD(
                text = filtered.size.toString(),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 8.dp),
            )
        }

        // Tight single-line monochrome filter + sort row (42dp)
        CompactFilterBar(
            filter = filter,
            onFilterChange = onFilterChange,
            onOpenSort = {
                focus.clearFocus()
                keyboard?.hide()
                sortSheetOpen = true
            },
        )

        SolidDivider(thickness = 1.dp)

        when {
            allApps.isEmpty() && Repo.catalogLoading -> {
                CenteredState(
                    text = Repo.catalogProgress.ifBlank { "Loading catalog…" },
                    modifier = Modifier.weight(1f),
                    loading = true,
                )
            }
            filtered.isEmpty() -> {
                CenteredState(
                    text = if (query.isNotBlank()) "No apps match \"$query\"" else "No apps match your filters",
                    modifier = Modifier.weight(1f),
                    actionLabel = if (filter.hasActiveToggle || query.isNotBlank()) "Clear search" else null,
                    onAction = {
                        onQueryChange("")
                        onFilterChange(filter.copy(mmdOnly = false, directOnly = false, ossOnly = false))
                    },
                )
            }
            else -> {
                ScrollList(Modifier.weight(1f), state = listState) {
                    items(filtered, key = { it.appKey }) { app ->
                        CompactAppRow(
                            app = app,
                            isInstalled = app.appKey in bindings,
                            hasUpdate = app.appKey in updates,
                            showIcon = showIcons,
                            onClick = {
                                focus.clearFocus()
                                keyboard?.hide()
                                onOpenApp(app)
                            },
                        )
                        DottedDivider(Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    }

    if (sortSheetOpen) {
        SortBottomSheet(
            selected = filter.sort,
            onSelect = {
                onFilterChange(filter.copy(sort = it))
                sortSheetOpen = false
            },
            onDismiss = { sortSheetOpen = false },
        )
    }
}

@Composable
private fun CompactFilterBar(
    filter: BrowseFilter,
    onFilterChange: (BrowseFilter) -> Unit,
    onOpenSort: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .background(Color.White)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompactFilterPill(
            label = "MMD",
            selected = filter.mmdOnly,
            onClick = { onFilterChange(filter.copy(mmdOnly = !filter.mmdOnly)) },
        )
        CompactFilterPill(
            label = "Direct",
            selected = filter.directOnly,
            onClick = { onFilterChange(filter.copy(directOnly = !filter.directOnly)) },
        )
        CompactFilterPill(
            label = "OSS",
            selected = filter.ossOnly,
            onClick = { onFilterChange(filter.copy(ossOnly = !filter.ossOnly)) },
        )
        Spacer(Modifier.weight(1f))
        val sortShape = RoundedCornerShape(8.dp)
        Row(
            modifier = Modifier
                .height(34.dp)
                .clip(sortShape)
                .background(Color.White)
                .border(2.dp, Color.Black, sortShape)
                .clickable(onClick = onOpenSort)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Sort,
                contentDescription = "Sort",
                tint = Color.Black,
                modifier = Modifier.size(15.dp),
            )
            TextMMD(
                text = "Sort",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun CompactFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(if (selected) Color.Black else Color.White)
            .border(2.dp, Color.Black, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextMMD(
            text = label,
            color = if (selected) Color.White else Color.Black,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Equal-height (60dp, Follow the lines) condensed 2-line row used in search results.
 */
@Composable
private fun CompactAppRow(
    app: CatalogApp,
    isInstalled: Boolean,
    hasUpdate: Boolean,
    showIcon: Boolean,
    onClick: () -> Unit,
) {
    val src = app.source
    val showRating = !app.isCustom && (!app.isCurated || app.effectiveRating != null || app.communityCount > 0)
    val metaLine = buildString {
        append(app.displayCategory)
        if (showRating) {
            append(" · ")
            append(formatRatingSummary(app.effectiveRating, app.communityCount))
        }
        val ver = formatVersionTag(app.apkVersion)
        if (ver.isNotEmpty()) {
            append(" · ")
            append(ver)
        }
        if (src.isOpenSource) append(" · OSS")
        else if (!src.installableDirectly) append(" · External")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showIcon) {
            AppIconBox(
                name = app.name,
                iconUrl = app.iconUrl,
                size = 36.dp,
                showRemoteIcon = true,
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                TextMMD(
                    text = app.name,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hasUpdate) {
                    PillBadge("UPD", filled = true)
                } else if (isInstalled) {
                    PillBadge("INST")
                }
                if (app.mmdDedicated) PillBadge("MMD")
                if (app.isCurated) PillBadge("CUR")
                else if (app.isCustom) PillBadge("REPO")
            }
            TextMMD(
                text = metaLine,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = Color.Black,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun CategoriesTab(
    listState: LazyListState,
    onOpenCategory: (String) -> Unit,
) {
    val allApps = Repo.catalog
    val counts = remember(allApps) {
        val grouped = allApps.groupingBy { it.category.lowercase() }.eachCount()
        val ordered = LinkedHashMap<String, Int>()
        CategoryMeta.orderedKeys.forEach { key ->
            val n = grouped[key] ?: 0
            if (n > 0) ordered[key] = n
        }
        grouped.forEach { (k, v) ->
            if (k !in ordered && v > 0) ordered[k] = v
        }
        ordered.entries.toList()
    }

    if (allApps.isEmpty() && Repo.catalogLoading) {
        CenteredState(
            text = Repo.catalogProgress.ifBlank { "Loading categories…" },
            loading = true,
        )
        return
    }
    if (counts.isEmpty()) {
        CenteredState(
            text = "No categories loaded yet.",
            actionLabel = "Refresh catalog",
            onAction = { Repo.refreshCatalog() },
        )
        return
    }

    ScrollList(Modifier.fillMaxSize(), state = listState) {
        items(counts, key = { it.key }) { (key, count) ->
            CategoryRow(
                categoryKey = key,
                label = CategoryMeta.displayName(key),
                count = count,
                onClick = { onOpenCategory(key) },
            )
            DottedDivider(Modifier.padding(start = 16.dp))
        }
    }
}

@Composable
fun CategoryDetailScreen(
    categoryKey: String,
    onBack: () -> Unit,
    onOpenApp: (CatalogApp) -> Unit,
) {
    var filter by remember(categoryKey) { mutableStateOf(BrowseFilter()) }
    var sortSheetOpen by remember { mutableStateOf(false) }
    val listState = remember(categoryKey) { LazyListState() }

    val allApps = Repo.catalog
    val bindings = Repo.bindings
    val updates = Repo.updates
    val showIcons = Repo.settings.showIconsInBrowse

    val filtered = remember(allApps, categoryKey, filter) {
        filterAndSort(allApps, "", filter, categoryFilter = categoryKey)
    }

    Column(Modifier.fillMaxSize()) {
        InkAppBar(
            title = "${CategoryMeta.displayName(categoryKey)} (${filtered.size})",
            onBack = onBack,
        )
        FilterBar(
            filter = filter,
            onFilterChange = { filter = it },
            onOpenSort = { sortSheetOpen = true },
        )
        SolidDivider(thickness = 1.dp)

        if (filtered.isEmpty()) {
            CenteredState(
                text = "No apps in this category match your filters.",
                modifier = Modifier.weight(1f),
                actionLabel = if (filter.hasActiveToggle) "Clear filters" else null,
                onAction = { filter = filter.copy(mmdOnly = false, directOnly = false, ossOnly = false) },
            )
        } else {
            ScrollList(Modifier.weight(1f), state = listState) {
                items(filtered, key = { it.appKey }) { app ->
                    AppListRow(
                        app = app,
                        isInstalled = app.appKey in bindings,
                        hasUpdate = app.appKey in updates,
                        showIcon = showIcons,
                        onClick = { onOpenApp(app) },
                    )
                    DottedDivider(Modifier.padding(start = 16.dp))
                }
            }
        }
    }

    if (sortSheetOpen) {
        SortBottomSheet(
            selected = filter.sort,
            onSelect = {
                filter = filter.copy(sort = it)
                sortSheetOpen = false
            },
            onDismiss = { sortSheetOpen = false },
        )
    }
}

@Composable
private fun FilterBar(
    filter: BrowseFilter,
    onFilterChange: (BrowseFilter) -> Unit,
    onOpenSort: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChipMMD(
            selected = filter.mmdOnly,
            onClick = { onFilterChange(filter.copy(mmdOnly = !filter.mmdOnly)) },
            label = { TextMMD("MMD", fontSize = 13.sp, maxLines = 1, softWrap = false) },
        )
        FilterChipMMD(
            selected = filter.directOnly,
            onClick = { onFilterChange(filter.copy(directOnly = !filter.directOnly)) },
            label = { TextMMD("Direct", fontSize = 13.sp, maxLines = 1, softWrap = false) },
        )
        FilterChipMMD(
            selected = filter.ossOnly,
            onClick = { onFilterChange(filter.copy(ossOnly = !filter.ossOnly)) },
            label = { TextMMD("OSS", fontSize = 13.sp, maxLines = 1, softWrap = false) },
        )
        Spacer(Modifier.weight(1f))
        OutlinedButtonMMD(
            onClick = onOpenSort,
            modifier = Modifier.height(40.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            border = BorderStroke(2.dp, Color.Black),
        ) {
            Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sort", modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            TextMMD("Sort", fontSize = 13.sp, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun StatusStrip(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .border(1.dp, Color.Black, RoundedCornerShape(4.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        TextMMD(text = text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Equal-height (88dp, Follow the lines) serene InkApps-style catalog row.
 */
@Composable
fun AppListRow(
    app: CatalogApp,
    isInstalled: Boolean,
    hasUpdate: Boolean,
    showIcon: Boolean,
    onClick: () -> Unit,
) {
    val src = app.source
    val showRating = !app.isCustom && (!app.isCurated || app.effectiveRating != null || app.communityCount > 0)
    val metaLine = buildString {
        append(app.displayCategory)
        if (showRating) {
            append(" · ")
            append(formatRatingSummary(app.effectiveRating, app.communityCount))
        }
        val ver = formatVersionTag(app.apkVersion)
        if (ver.isNotEmpty()) {
            append(" · ")
            append(ver)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(88.dp)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconBox(
            name = app.name,
            iconUrl = app.iconUrl,
            size = 48.dp,
            showRemoteIcon = showIcon,
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            TextMMD(
                text = app.name,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextMMD(
                text = metaLine,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasUpdate) {
                    PillBadge("UPDATE", filled = true)
                } else if (isInstalled) {
                    PillBadge("INSTALLED")
                }
                if (app.mmdDedicated) PillBadge("MMD")
                if (src.isOpenSource) PillBadge("OSS")
                if (!src.installableDirectly) PillBadge("EXTERNAL")
                if (app.isCurated) PillBadge("CURATED")
                if (app.isCustom) PillBadge("CUSTOM")
            }
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = Color.Black,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun CategoryRow(
    categoryKey: String,
    label: String,
    count: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = RoundedCornerShape(10.dp)
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(Color.White, shape)
                .border(2.dp, Color.Black, shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = categoryIcon(categoryKey),
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        TextMMD(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextMMD(
            text = count.toString(),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = Color.Black,
            modifier = Modifier.size(22.dp),
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SortBottomSheet(
    selected: SortOption,
    onSelect: (SortOption) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetMMDState(skipPartiallyExpanded = true)
    ModalBottomSheetMMD(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            TextMMD(
                text = "Sort apps",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            SortOption.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable { onSelect(option) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButtonMMD(
                        selected = option == selected,
                        onClick = { onSelect(option) },
                    )
                    Spacer(Modifier.width(12.dp))
                    TextMMD(
                        text = option.label,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (option == selected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            ButtonMMD(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                TextMMD("Cancel", style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

internal fun searchMatchRank(app: CatalogApp, queryLower: String): Int {
    val name = app.name.lowercase()
    return when {
        name == queryLower -> 0
        name.startsWith(queryLower) -> 1
        name.contains(queryLower) -> 2
        app.category.lowercase().contains(queryLower) ||
            app.username.lowercase().contains(queryLower) ||
            (app.packageNameHint?.lowercase()?.contains(queryLower) == true) -> 3
        app.description.lowercase().contains(queryLower) -> 4
        else -> -1
    }
}

internal fun filterAndSort(
    apps: List<CatalogApp>,
    query: String,
    filter: BrowseFilter,
    categoryFilter: String?,
): List<CatalogApp> {
    val q = query.trim().lowercase()
    val filtered = apps.filter { app ->
        if (categoryFilter != null && !app.category.equals(categoryFilter, ignoreCase = true)) {
            return@filter false
        }
        if (filter.mmdOnly && !app.mmdDedicated) return@filter false
        if (filter.directOnly && !app.source.installableDirectly) return@filter false
        if (filter.ossOnly && !app.source.isOpenSource) return@filter false
        if (q.isNotEmpty() && searchMatchRank(app, q) < 0) return@filter false
        true
    }

    val baseComparator: Comparator<CatalogApp> = when (filter.sort) {
        SortOption.TOP_RATED -> compareByDescending<CatalogApp> { it.communityAverage ?: -1.0 }
            .thenByDescending { it.communityCount }
            .thenByDescending { it.views }
            .thenBy { it.name.lowercase() }
        SortOption.NEWEST -> compareByDescending<CatalogApp> { it.versionUpdatedAt ?: it.updatedAt.ifBlank { it.createdAt } }
            .thenBy { it.name.lowercase() }
        SortOption.MOST_RATED -> compareByDescending<CatalogApp> { it.communityCount }
            .thenByDescending { it.communityAverage ?: -1.0 }
            .thenBy { it.name.lowercase() }
        SortOption.MOST_VIEWED -> compareByDescending<CatalogApp> { it.views }
            .thenBy { it.name.lowercase() }
        SortOption.NAME_AZ -> compareBy { it.name.lowercase() }
    }

    return if (q.isNotEmpty()) {
        filtered.sortedWith(compareBy<CatalogApp> { searchMatchRank(it, q) }.then(baseComparator))
    } else {
        filtered.sortedWith(baseComparator)
    }
}
