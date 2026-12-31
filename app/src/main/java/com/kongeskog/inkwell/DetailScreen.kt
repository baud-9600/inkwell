package com.kongeskog.inkwell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.cards.CardMMD
import com.mudita.mmd.components.menus.DropdownMenuItemMMD
import com.mudita.mmd.components.menus.DropdownMenuMMD
import com.mudita.mmd.components.progress_indicator.LinearProgressIndicatorMMD
import com.mudita.mmd.components.text.TextMMD
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    appKey: String,
    onBack: () -> Unit,
    onOpenReviews: (CatalogApp) -> Unit,
    onOpenScreenshot: (CatalogApp, Int) -> Unit,
    onLinkInstalledApp: (CatalogApp) -> Unit,
) {
    val context = LocalContext.current
    val app = Repo.catalog.firstOrNull { it.appKey == appKey }
    if (app == null) {
        Column(Modifier.fillMaxSize()) {
            InkAppBar(stringResource(R.string.app_title), onBack = onBack)
            CenteredState(stringResource(R.string.app_not_in_catalog), actionLabel = stringResource(R.string.go_back), onAction = onBack)
        }
        return
    }

    val src = remember(app.apkLink) { app.source }
    val binding = Repo.bindings[app.appKey]
    val isSelfApp = binding?.packageName == context.packageName
    val update = Repo.updates[app.appKey]
    val resolved = Repo.resolvedReleases[app.appKey]
        ?: app.usableUpstreamRelease(Repo.settings.checkGithubDirectly)
    val permissions = Repo.permissionsFor(app.appKey)
    val topicDetail = app.topicId?.let { Repo.topicDetails[it] }
    val cachedText = app.topicId?.let { Repo.topicTexts[it] }
    val effectiveDesc = app.description.ifBlank {
        topicDetail?.description.orEmpty().ifBlank { cachedText?.description.orEmpty() }
    }
    val effectiveKnownIssues = app.knownIssues.ifBlank {
        topicDetail?.knownIssues.orEmpty().ifBlank { cachedText?.knownIssues.orEmpty() }
    }
    val installState = Installer.state
    val isThisAppInstalling = Installer.appKeyOf(installState) == app.appKey

    var menuOpen by remember { mutableStateOf(false) }
    var aboutExpanded by remember(app.appKey) { mutableStateOf(false) }
    var shotIndex by remember(app.appKey) { mutableIntStateOf(0) }
    var resolveNote by remember(app.appKey) { mutableStateOf<String?>(null) }
    var checkingUpstream by remember(app.appKey) { mutableStateOf(false) }
    var loadingTopic by remember(app.appKey) {
        mutableStateOf(app.topicId != null && Repo.topicDetails[app.topicId] == null)
    }
    var topicLoadFailed by remember(app.appKey) { mutableStateOf(false) }

    // Lazily load forum verification, description, known issues, and reviews from forum.mudita.com on open.
    LaunchedEffect(app.appKey) {
        app.topicId?.let { id ->
            if (Repo.topicDetails[id] == null) {
                loadingTopic = true
                topicLoadFailed = false
                Repo.loadTopicDetail(id) { res ->
                    loadingTopic = false
                    topicLoadFailed = res.isFailure
                }
            } else {
                loadingTopic = false
            }
        }
        if (resolved == null && (src is InstallSource.GitHubRelease || src is InstallSource.FDroidPackage || src is InstallSource.CodebergRelease)) {
            checkingUpstream = true
            Repo.resolveAppAsync(app, preferUpstreamLatest = true) { res, err ->
                checkingUpstream = false
                if (res == null && err != null) resolveNote = err
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        InkAppBar(
            title = app.name,
            onBack = onBack,
            actions = {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.more_options), tint = Color.Black)
                    }
                    DropdownMenuMMD(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (src.githubRepoSlug != null || src.codebergRepoSlug != null || src is InstallSource.FDroidPackage || (src is InstallSource.DirectApk && src.fdroidPackageId != null)) {
                            DropdownMenuItemMMD(
                                text = { TextMMD(stringResource(R.string.menu_check_latest)) },
                                onClick = {
                                    menuOpen = false
                                    checkingUpstream = true
                                    resolveNote = context.getString(R.string.checking_upstream)
                                    Repo.resolveAppAsync(app, preferUpstreamLatest = true) { res, err ->
                                        checkingUpstream = false
                                        resolveNote = if (res != null) {
                                            context.getString(R.string.latest_on_source, res.sourceLabel, formatVersionTag(res.versionName))
                                        } else {
                                            err ?: context.getString(R.string.no_newer_release)
                                        }
                                    }
                                },
                            )
                        }
                        if (binding != null && !isSelfApp) {
                            DropdownMenuItemMMD(
                                text = { TextMMD(stringResource(R.string.menu_unlink_installed)) },
                                onClick = {
                                    menuOpen = false
                                    Repo.unbind(app.appKey)
                                },
                            )
                        } else if (binding == null) {
                            DropdownMenuItemMMD(
                                text = { TextMMD(stringResource(R.string.menu_link_installed)) },
                                onClick = {
                                    menuOpen = false
                                    onLinkInstalledApp(app)
                                },
                            )
                        }
                        if (app.isCustom) {
                            DropdownMenuItemMMD(
                                text = { TextMMD(stringResource(R.string.menu_remove_custom)) },
                                onClick = {
                                    menuOpen = false
                                    Repo.removeCustomRepoByAppKey(app.appKey)
                                    onBack()
                                },
                            )
                        }
                        if (app.forumUrl != null) {
                            DropdownMenuItemMMD(
                                text = { TextMMD(stringResource(R.string.menu_open_forum)) },
                                onClick = {
                                    menuOpen = false
                                    Installer.openExternalUrl(context, app.forumUrl!!)
                                },
                            )
                        }
                        if (!app.inkappsUrl.isNullOrBlank()) {
                            DropdownMenuItemMMD(
                                text = { TextMMD(stringResource(R.string.menu_open_inkapps)) },
                                onClick = {
                                    menuOpen = false
                                    Installer.openExternalUrl(context, app.inkappsUrl)
                                },
                            )
                        }
                        if (!app.homepageUrl.isNullOrBlank()) {
                            DropdownMenuItemMMD(
                                text = { TextMMD(stringResource(R.string.menu_open_homepage)) },
                                onClick = {
                                    menuOpen = false
                                    Installer.openExternalUrl(context, app.homepageUrl)
                                },
                            )
                        }
                        if (app.apkLink.isNotBlank()) {
                            DropdownMenuItemMMD(
                                text = { TextMMD(stringResource(R.string.menu_copy_apk_url)) },
                                onClick = {
                                    menuOpen = false
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("APK URL", resolved?.downloadUrl ?: app.apkLink))
                                    resolveNote = context.getString(R.string.copied_apk_url)
                                },
                            )
                        }
                    }
                }
            },
        )
        SolidDivider(thickness = 2.dp)

        ScrollList(Modifier.weight(1f)) {
            item(key = "hero") {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        AppIconBox(
                            name = app.name,
                            iconUrl = app.iconUrl,
                            size = 72.dp,
                            installed = binding?.installedIcon,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextMMD(
                                text = categoryDisplayName(app.category) + if (app.username.isNotBlank()) stringResource(R.string.by_username, app.username) else "",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (app.mmdDedicated) PillBadge(stringResource(R.string.badge_mmd))
                                if (src.isOpenSource) PillBadge(stringResource(R.string.badge_open_source))
                                if (app.authorIsDeveloper) PillBadge(stringResource(R.string.badge_developer))
                                if (app.isOnInkApps) PillBadge(stringResource(R.string.badge_on_inkapps))
                                if (app.isCurated) PillBadge(stringResource(R.string.badge_curated))
                                if (app.isCustom) PillBadge(stringResource(R.string.badge_custom))
                            }
                            val showRating = !app.isCustom && (!app.isCurated || app.effectiveRating != null || app.communityCount > 0)
                            if (showRating) {
                                val avg = app.effectiveRating?.takeIf { it > 0.0 || app.communityCount > 0 }
                                val stars = avg?.let { formatStars(kotlin.math.round(it).toInt()) }.orEmpty()
                                val avgText = avg?.let { String.format(Locale.US, "%.1f", it) } ?: "–"
                                val countLabel = ratingCountLabel(app.communityCount)
                                TextMMD(
                                    text = if (avg != null) "$avgText $stars · $countLabel" else stringResource(R.string.no_community_ratings),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "actions") {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp)) {
                    ActionBlock(
                        app = app,
                        src = src,
                        binding = binding,
                        isSelfApp = isSelfApp,
                        update = update,
                        resolved = resolved,
                        checkingUpstream = checkingUpstream,
                        installState = if (isThisAppInstalling) installState else InstallState.Idle,
                    )
                    if (!resolveNote.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        TextMMD(
                            text = resolveNote!!,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            // Inline Framed Screenshot Pager (with explicit ← / → buttons & dotted page circles!)
            if (app.screenshotUrls.isNotEmpty()) {
                item(key = "screenshots") {
                    val safeIdx = shotIndex.coerceIn(0, app.screenshotUrls.lastIndex)
                    InlineScreenshotPager(
                        urls = app.screenshotUrls,
                        index = safeIdx,
                        onIndexChange = { shotIndex = it },
                        onExpand = { onOpenScreenshot(app, safeIdx) },
                    )
                }
            }

            // About App (18sp generous line height, collapsible when long)
            item(key = "about") {
                val displayVersion = resolved?.versionName?.ifBlank { null } ?: app.apkVersion
                val isLong = effectiveDesc.length > 280 || effectiveDesc.count { it == '\n' } > 4

                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 18.dp)) {
                    TextMMD(
                        text = stringResource(R.string.about_app),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (displayVersion.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        TextMMD(
                            text = stringResource(R.string.version_label, displayVersion),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    when {
                        effectiveDesc.isBlank() && loadingTopic -> {
                            TextMMD(
                                text = stringResource(R.string.loading_desc),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        effectiveDesc.isBlank() && topicLoadFailed && app.topicId != null -> {
                            TextMMD(
                                text = stringResource(R.string.could_not_load_desc),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButtonMMD(
                                onClick = {
                                    loadingTopic = true
                                    topicLoadFailed = false
                                    Repo.loadTopicDetail(app.topicId, force = true) { res ->
                                        loadingTopic = false
                                        topicLoadFailed = res.isFailure
                                    }
                                },
                                modifier = Modifier.height(48.dp),
                                border = BorderStroke(2.dp, Color.Black),
                            ) {
                                TextMMD(stringResource(R.string.retry), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        else -> {
                            TextMMD(
                                text = effectiveDesc.ifBlank { stringResource(R.string.no_desc) },
                                style = MaterialTheme.typography.bodyMedium,
                                lineHeight = 25.sp,
                                maxLines = if (aboutExpanded || !isLong) Int.MAX_VALUE else 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isLong) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedButtonMMD(
                                    onClick = { aboutExpanded = !aboutExpanded },
                                    modifier = Modifier.height(48.dp),
                                    border = BorderStroke(2.dp, Color.Black),
                                ) {
                                    TextMMD(
                                        text = if (aboutExpanded) stringResource(R.string.show_less) else stringResource(R.string.read_more),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Known Issues (only when non-blank, inside bordered CardMMD)
            if (effectiveKnownIssues.isNotBlank()) {
                item(key = "issues") {
                    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp)) {
                        CardMMD(
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(2.dp, Color.Black),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                TextMMD(
                                    text = stringResource(R.string.known_issues),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(6.dp))
                                TextMMD(
                                    text = effectiveKnownIssues,
                                    style = MaterialTheme.typography.bodyMedium,
                                    lineHeight = 24.sp,
                                )
                            }
                        }
                    }
                }
            }

            // Know Before You Install — Source, Permissions & Integrity Transparency Card
            item(key = "transparency") {
                TransparencyCard(
                    app = app,
                    src = src,
                    resolved = resolved,
                    permissions = permissions,
                    verification = topicDetail?.verification,
                    onCheckGitHub = if (src is InstallSource.DirectApk && src.githubRepo != null) {
                        {
                            checkingUpstream = true
                            resolveNote = context.getString(R.string.checking_github_repo, src.githubRepo)
                            Repo.resolveAppAsync(app, preferUpstreamLatest = true) { res, err ->
                                checkingUpstream = false
                                resolveNote = if (res != null) {
                                    context.getString(R.string.github_latest, formatVersionTag(res.versionName))
                                } else {
                                    err ?: context.getString(R.string.could_not_check_github)
                                }
                            }
                        }
                    } else {
                        null
                    },
                )
            }

            // Reviews link row (dotted divider above & below)
            if (app.topicId != null) {
                item(key = "reviews") {
                    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp)) {
                        DottedDivider(Modifier.padding(start = 16.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp)
                                .clickable { onOpenReviews(app) }
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                TextMMD(
                                    text = stringResource(R.string.reviews),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                val avgText = app.effectiveRating?.let { String.format(Locale.US, "%.1f/5", it) } ?: stringResource(R.string.unrated)
                                val postsText = if (app.postsCount > 0) stringResource(R.string.posts_suffix, app.postsCount) else ""
                                TextMMD(
                                    text = "$avgText · ${ratingCountLabel(app.communityCount)}$postsText",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.open_reviews),
                                tint = Color.Black,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        DottedDivider(Modifier.padding(start = 16.dp))
                        val attrLine = if (app.username.isNotBlank()) {
                            stringResource(R.string.attribution_by, app.username)
                        } else {
                            stringResource(R.string.attribution)
                        }
                        TextMMD(
                            text = attrLine,
                            style = MaterialTheme.typography.labelSmall,
                            lineHeight = 18.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { app.forumUrl?.let { Installer.openExternalUrl(context, it) } }
                                .padding(start = 16.dp, end = 8.dp, top = 12.dp),
                        )
                    }
                }
            } else {
                item(key = "bottom_pad") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun ActionBlock(
    app: CatalogApp,
    src: InstallSource,
    binding: AppBinding?,
    isSelfApp: Boolean,
    update: UpdateCandidate?,
    resolved: ResolvedApk?,
    checkingUpstream: Boolean,
    installState: InstallState,
) {
    val context = LocalContext.current

    when (installState) {
        is InstallState.Resolving -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextMMD(installState.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                OutlinedButtonMMD(
                    onClick = { Installer.cancelActive() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD(stringResource(R.string.cancel), style = MaterialTheme.typography.labelLarge)
                }
            }
            return
        }
        is InstallState.Downloading -> {
            val pct = installState.percent
            val downloadingPrefix = stringResource(R.string.downloading_prefix)
            val percentText = pct?.let { stringResource(R.string.downloading_percent, it) }.orEmpty()
            val statusLine = buildString {
                append(downloadingPrefix)
                append(formatBytes(installState.bytesRead))
                if (installState.totalBytes > 0L) {
                    append(" / ")
                    append(formatBytes(installState.totalBytes))
                }
                append(percentText)
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextMMD(statusLine, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                LinearProgressIndicatorMMD(
                    progress = { (pct ?: 0) / 100f },
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                )
                OutlinedButtonMMD(
                    onClick = { Installer.cancelActive() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD(stringResource(R.string.cancel_download), style = MaterialTheme.typography.labelLarge)
                }
            }
            return
        }
        is InstallState.Verifying -> {
            TextMMD(stringResource(R.string.verifying_sha), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            return
        }
        is InstallState.Installing -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextMMD(stringResource(R.string.confirm_install_prompt), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                OutlinedButtonMMD(
                    onClick = { Installer.cancelActive() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD(stringResource(R.string.cancel), style = MaterialTheme.typography.labelLarge)
                }
            }
            return
        }
        is InstallState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .border(2.dp, Color.Black, RoundedCornerShape(6.dp))
                        .padding(10.dp),
                ) {
                    TextMMD(installState.message, style = MaterialTheme.typography.bodySmall)
                }
                ButtonMMD(
                    onClick = {
                        Installer.resetIfFinished(app.appKey)
                        Installer.startInstall(context, app, preResolved = resolved)
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    TextMMD(stringResource(R.string.try_again), style = MaterialTheme.typography.labelLarge)
                }
            }
            return
        }
        else -> Unit
    }

    // Idle / Succeeded / Cancelled states
    if (installState is InstallState.Succeeded) {
        TextMMD(
            text = stringResource(R.string.installed_version, formatVersionTag(installState.versionName)),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
    } else if (installState is InstallState.Cancelled) {
        TextMMD(
            text = stringResource(R.string.install_cancelled),
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(6.dp))
    }

    when {
        binding != null && update != null -> {
            ButtonMMD(
                onClick = { Installer.startInstall(context, app, preResolved = update.resolved ?: resolved) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                TextMMD(
                    text = stringResource(R.string.update_to, formatVersionTag(update.availableVersion)),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isSelfApp) {
                    OutlinedButtonMMD(
                        onClick = { Installer.launchApp(context, binding.packageName) },
                        modifier = Modifier.weight(1f).height(48.dp),
                        border = BorderStroke(2.dp, Color.Black),
                    ) {
                        TextMMD(stringResource(R.string.open), style = MaterialTheme.typography.labelLarge)
                    }
                }
                OutlinedButtonMMD(
                    onClick = { Repo.ignoreUpdate(app.appKey, update.availableVersion) },
                    modifier = Modifier.weight(1f).height(48.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD(stringResource(R.string.ignore), style = MaterialTheme.typography.labelLarge)
                }
                if (isSelfApp) {
                    OutlinedButtonMMD(
                        onClick = { Installer.launchUninstall(context, binding.packageName) },
                        modifier = Modifier.weight(1f).height(48.dp),
                        border = BorderStroke(2.dp, Color.Black),
                    ) {
                        TextMMD(stringResource(R.string.uninstall), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            TextMMD(
                text = stringResource(R.string.installed_linked, formatVersionTag(binding.installedVersionName), linkedByLabel(binding.linkedBy)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        binding != null && isSelfApp -> {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButtonMMD(
                    onClick = { Repo.checkSelfUpdate() },
                    modifier = Modifier.weight(1f).height(50.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD(stringResource(R.string.check_update), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
                OutlinedButtonMMD(
                    onClick = { Installer.launchUninstall(context, binding.packageName) },
                    modifier = Modifier.weight(1f).height(50.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD(stringResource(R.string.uninstall), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
            Spacer(Modifier.height(6.dp))
            TextMMD(
                text = Repo.selfUpdateStatus ?: stringResource(R.string.installed_up_to_date_self, formatVersionTag(binding.installedVersionName)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        binding != null -> {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ButtonMMD(
                    onClick = { Installer.launchApp(context, binding.packageName) },
                    modifier = Modifier.weight(1f).height(50.dp),
                ) {
                    TextMMD(stringResource(R.string.open), style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButtonMMD(
                    onClick = { Installer.launchUninstall(context, binding.packageName) },
                    modifier = Modifier.weight(1f).height(50.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD(stringResource(R.string.uninstall), style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(6.dp))
            TextMMD(
                text = stringResource(R.string.installed_linked, formatVersionTag(binding.installedVersionName), linkedByLabel(binding.linkedBy)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        src.installableDirectly -> {
            val verLabel = resolved?.versionName?.ifBlank { null } ?: app.apkVersion
            val buttonLabel = when {
                checkingUpstream -> stringResource(R.string.checking_release)
                resolved != null -> stringResource(R.string.install_version, formatVersionTag(resolved.versionName)).trim()
                src is InstallSource.DirectApk -> stringResource(R.string.install_version, formatVersionTag(verLabel)).trim()
                else -> stringResource(R.string.resolve_install)
            }
            ButtonMMD(
                onClick = { Installer.startInstall(context, app, preResolved = resolved) },
                enabled = !checkingUpstream,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                TextMMD(buttonLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
        else -> {
            val playId = (src as? InstallSource.ExternalWeb)?.playPackageId
            if (playId != null && Repo.auroraInstalled) {
                ButtonMMD(
                    onClick = { Installer.openInAuroraStore(context, playId) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    TextMMD(stringResource(R.string.open_in_aurora), style = MaterialTheme.typography.labelLarge)
                }
            } else {
                ButtonMMD(
                    onClick = { Installer.openExternalUrl(context, app.apkLink) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    TextMMD(stringResource(R.string.open_source_link), style = MaterialTheme.typography.labelLarge)
                }
            }
            if (app.forumUrl != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButtonMMD(
                    onClick = { Installer.openExternalUrl(context, app.forumUrl!!) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD(stringResource(R.string.view_forum_thread), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/**
 * Inline framed monochrome screenshot pager with dotted indicators and explicit ← / → buttons
 * (obeying MMD Rule #1: always show visible UI controls alongside any tap action).
 */
@Composable
private fun InlineScreenshotPager(
    urls: List<String>,
    index: Int,
    onIndexChange: (Int) -> Unit,
    onExpand: () -> Unit,
) {
    val url = urls[index]
    val bmp by rememberEinkBitmap(url, ImageKind.SCREENSHOT)
    val frameShape = RoundedCornerShape(10.dp)
    val swipeThresholdPx = with(LocalDensity.current) { 40.dp.toPx() }

    // Prefetch adjacent screenshots so left/right swipes render immediately.
    LaunchedEffect(urls, index) {
        urls.getOrNull(index + 1)?.let { ImageCache.load(it, ImageKind.SCREENSHOT) }
        urls.getOrNull(index - 1)?.let { ImageCache.load(it, ImageKind.SCREENSHOT) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .clip(frameShape)
                .background(Color.White)
                .border(2.dp, Color.Black, frameShape)
                .clickable(onClick = onExpand)
                .then(
                    if (urls.size > 1) {
                        Modifier.pointerInput(urls, index) {
                            var dragDelta = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { dragDelta = 0f },
                                onDragCancel = { dragDelta = 0f },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    dragDelta += dragAmount
                                },
                                onDragEnd = {
                                    when {
                                        dragDelta < -swipeThresholdPx && index < urls.lastIndex ->
                                            onIndexChange(index + 1)
                                        dragDelta > swipeThresholdPx && index > 0 ->
                                            onIndexChange(index - 1)
                                    }
                                    dragDelta = 0f
                                },
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            val loaded = bmp
            if (loaded != null) {
                Image(
                    bitmap = loaded,
                    contentDescription = stringResource(R.string.screenshot_of, index + 1, urls.size),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                TextMMD(stringResource(R.string.loading_screenshot), style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (urls.size > 1) {
                PagerCircleButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    description = stringResource(R.string.previous_screenshot),
                    enabled = index > 0,
                    onClick = { if (index > 0) onIndexChange(index - 1) },
                )
            } else {
                Spacer(Modifier.size(48.dp))
            }

            // Dotted / circular pure-black page indicators
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                urls.indices.forEach { i ->
                    Box(
                        modifier = Modifier
                            .size(if (i == index) 10.dp else 8.dp)
                            .clip(CircleShape)
                            .background(if (i == index) Color.Black else Color.White)
                            .border(2.dp, Color.Black, CircleShape),
                    )
                }
            }

            if (urls.size > 1) {
                PagerCircleButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowForward,
                    description = stringResource(R.string.next_screenshot),
                    enabled = index < urls.lastIndex,
                    onClick = { if (index < urls.lastIndex) onIndexChange(index + 1) },
                )
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun PagerCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color.White)
            .border(if (enabled) 2.dp else 1.dp, Color.Black, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = Color.Black,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun TransparencyCard(
    app: CatalogApp,
    src: InstallSource,
    resolved: ResolvedApk?,
    permissions: List<String>?,
    verification: TopicVerification?,
    onCheckGitHub: (() -> Unit)?,
) {
    val sha = resolved?.sha256 ?: app.apkChecksum
    val permSummary = permissions?.let { Installed.summarizePermissions(it) }

    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp)) {
        CardMMD(
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(2.dp, Color.Black),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextMMD(
                    text = stringResource(R.string.know_before),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )

                val sourceKind = if (src.isOpenSource) stringResource(R.string.source_open) else stringResource(R.string.source_external)
                InfoLine(stringResource(R.string.source), stringResource(R.string.source_host_kind, src.hostLabel, sourceKind))

                if (app.isOnInkApps) {
                    InfoLine(stringResource(R.string.inkapps_store), stringResource(R.string.also_on_inkapps))
                }

                val permLine = when {
                    permSummary == null -> stringResource(R.string.inspected_before)
                    permSummary.isOffline && permSummary.groups.isEmpty() ->
                        stringResource(R.string.offline_no_sensitive)
                    permSummary.isOffline ->
                        stringResource(R.string.offline_with_groups, permSummary.groups.joinToString(", "))
                    permSummary.groups.isEmpty() ->
                        stringResource(R.string.no_special_perms)
                    else -> permSummary.groups.joinToString(", ")
                }
                InfoLine(stringResource(R.string.permissions), permLine)

                val shaPrefix = if (sha != null) sha.take(12) else ""
                val shaStatus = if (verification?.consistencyStatus == "consistent") {
                    stringResource(R.string.sha_verified_forum, shaPrefix)
                } else {
                    stringResource(R.string.sha_verified_download, shaPrefix)
                }
                val noChecksum = if (app.isCurated || app.isCustom) stringResource(R.string.no_checksum) else stringResource(R.string.no_checksum_forum)
                val checked = formatShortDate(verification?.lastCheckedAt ?: app.lastAccessDate)
                val checkedSuffix = if (checked.isNotEmpty()) stringResource(R.string.checked_on, checked) else ""
                val integrityLine = if (sha != null) shaStatus + checkedSuffix else noChecksum + checkedSuffix
                InfoLine(stringResource(R.string.integrity), integrityLine)

                if (onCheckGitHub != null) {
                    Spacer(Modifier.height(2.dp))
                    OutlinedButtonMMD(
                        onClick = onCheckGitHub,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        border = BorderStroke(2.dp, Color.Black),
                    ) {
                        TextMMD(stringResource(R.string.check_github_newer), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TextMMD(text = label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
        TextMMD(text = value, style = MaterialTheme.typography.bodySmall, lineHeight = 20.sp)
    }
}
