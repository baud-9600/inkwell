package com.kongeskog.inkwell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.cards.CardMMD
import com.mudita.mmd.components.switcher.SwitchMMD
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.text_field.TextFieldMMD

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenCustomRepos: () -> Unit,
    onOpenLegal: () -> Unit,
) {
    val context = LocalContext.current
    val settings = Repo.settings
    var tokenDialogOpen by remember { mutableStateOf(false) }
    var indexDialogOpen by remember { mutableStateOf(false) }
    var cacheBytes by remember { mutableLongStateOf(Repo.totalCacheBytes()) }

    Column(Modifier.fillMaxSize()) {
        InkAppBar(title = stringResource(R.string.settings), onBack = onBack)
        SolidDivider(thickness = 2.dp)

        ScrollList(Modifier.weight(1f)) {
            item(key = "catalog") {
                val updatedLabel = Repo.catalogFetchedAt?.let { formatAge(it) } ?: stringResource(R.string.never)
                val indexApps = Repo.catalog.filter { !it.isCustom }
                val curatedCount = indexApps.count { it.isCurated }
                val countSummary = if (curatedCount > 0) {
                    stringResource(R.string.apps_curated, indexApps.size, curatedCount)
                } else {
                    stringResource(R.string.apps_count, indexApps.size)
                }
                val srcPrefix = when (Repo.catalogSourceLabel) {
                    "GitHub index" -> stringResource(R.string.github_index)
                    "Mudita Forum" -> stringResource(R.string.mudita_forum)
                    "" -> if (settings.useGitHubIndex) stringResource(R.string.github_index) else stringResource(R.string.mudita_forum)
                    else -> Repo.catalogSourceLabel
                }
                SettingsActionRow(
                    title = if (Repo.catalogLoading) Repo.catalogProgress.ifBlank { stringResource(R.string.refreshing_catalog) } else stringResource(R.string.refresh_catalog_now),
                    subtitle = "$srcPrefix · $countSummary · $updatedLabel",
                    onClick = { Repo.refreshCatalog() },
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "catalog_source") {
                val srcSubtitle = if (settings.useGitHubIndex) {
                    if (settings.catalogIndexUrl.trim() == IndexApi.DEFAULT_INDEX_URL) {
                        stringResource(R.string.catalog_source_github_mirror)
                    } else {
                        stringResource(R.string.catalog_source_custom, shortIndexHost(settings.catalogIndexUrl))
                    }
                } else {
                    stringResource(R.string.catalog_source_forum)
                }
                SettingsActionRow(
                    title = stringResource(R.string.catalog_index_source),
                    subtitle = srcSubtitle,
                    showChevron = true,
                    onClick = { indexDialogOpen = true },
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "custom_repos") {
                SettingsActionRow(
                    title = stringResource(R.string.custom_sources),
                    subtitle = stringResource(R.string.custom_sources_subtitle, Repo.customRepos.size),
                    showChevron = true,
                    onClick = onOpenCustomRepos,
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "github_token") {
                SettingsActionRow(
                    title = stringResource(R.string.github_token_title),
                    subtitle = if (settings.githubToken.isBlank()) stringResource(R.string.token_not_set) else stringResource(R.string.token_configured),
                    showChevron = true,
                    onClick = { tokenDialogOpen = true },
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "check_github") {
                SettingsSwitchRow(
                    title = stringResource(R.string.check_github_directly),
                    subtitle = stringResource(R.string.check_github_subtitle),
                    checked = settings.checkGithubDirectly,
                    onCheckedChange = { v -> Repo.updateSettings { it.copy(checkGithubDirectly = v) } },
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "auto_update") {
                SettingsSwitchRow(
                    title = stringResource(R.string.auto_updates),
                    subtitle = stringResource(R.string.auto_updates_subtitle),
                    checked = settings.autoUpdate,
                    onCheckedChange = { v -> Repo.updateSettings { it.copy(autoUpdate = v) } },
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "delete_apk") {
                SettingsSwitchRow(
                    title = stringResource(R.string.delete_apk_after),
                    subtitle = stringResource(R.string.delete_apk_subtitle),
                    checked = settings.deleteApkAfterInstall,
                    onCheckedChange = { v -> Repo.updateSettings { it.copy(deleteApkAfterInstall = v) } },
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "show_icons") {
                SettingsSwitchRow(
                    title = stringResource(R.string.show_icons_home),
                    subtitle = stringResource(R.string.show_icons_subtitle),
                    checked = settings.showIconsInBrowse,
                    onCheckedChange = { v -> Repo.updateSettings { it.copy(showIconsInBrowse = v) } },
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "clear_cache") {
                SettingsActionRow(
                    title = stringResource(R.string.clear_cache),
                    subtitle = stringResource(R.string.clear_cache_subtitle, formatBytes(cacheBytes)),
                    onClick = {
                        Repo.clearAllCaches()
                        cacheBytes = Repo.totalCacheBytes()
                    },
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "self_update") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { Repo.checkSelfUpdate() }
                        .padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TextMMD(
                        text = stringResource(R.string.check_inkwell_update),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    TextMMD(
                        text = Repo.selfUpdateStatus ?: stringResource(R.string.current_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val selfRel = Repo.selfUpdateRelease
                    if (selfRel != null) {
                        Spacer(Modifier.height(4.dp))
                        ButtonMMD(
                            onClick = {
                                Installer.startDirectResolvedInstall(context, "self:inkwell", selfRel)
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            TextMMD(stringResource(R.string.install_inkwell_version, formatVersionTag(selfRel.versionName)), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "legal") {
                SettingsActionRow(
                    title = stringResource(R.string.privacy_terms),
                    subtitle = stringResource(R.string.privacy_terms_subtitle),
                    showChevron = true,
                    onClick = onOpenLegal,
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "about") {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp, bottom = 24.dp)) {
                    CardMMD(
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(2.dp, Color.Black),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextMMD(
                                text = stringResource(R.string.about_inkwell),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            TextMMD(
                                text = stringResource(R.string.about_inkwell_body, BuildConfig.VERSION_NAME),
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 20.sp,
                            )
                        }
                    }
                }
            }
        }
    }

    if (tokenDialogOpen) {
        var draft by remember { mutableStateOf(settings.githubToken) }
        EinkDialog(
            title = stringResource(R.string.github_token_dialog_title),
            onDismiss = { tokenDialogOpen = false },
            primaryLabel = stringResource(R.string.save),
            onPrimary = {
                Repo.updateSettings { it.copy(githubToken = draft.trim()) }
                tokenDialogOpen = false
            },
            secondaryLabel = if (settings.githubToken.isNotBlank()) stringResource(R.string.clear_token) else stringResource(R.string.cancel),
            onSecondary = {
                if (settings.githubToken.isNotBlank()) {
                    Repo.updateSettings { it.copy(githubToken = "") }
                }
                tokenDialogOpen = false
            },
        ) {
            TextMMD(
                text = stringResource(R.string.token_dialog_body),
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(10.dp))
            TextFieldMMD(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { TextMMD("github_pat_…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (indexDialogOpen) {
        var useIndexDraft by remember { mutableStateOf(settings.useGitHubIndex) }
        var urlDraft by remember { mutableStateOf(settings.catalogIndexUrl) }
        EinkDialog(
            title = stringResource(R.string.catalog_index_source),
            onDismiss = { indexDialogOpen = false },
            primaryLabel = stringResource(R.string.save_refresh),
            onPrimary = {
                indexDialogOpen = false
                Repo.setCatalogSource(useIndexDraft, urlDraft)
            },
            secondaryLabel = stringResource(R.string.cancel),
            onSecondary = { indexDialogOpen = false },
        ) {
            TextMMD(
                text = stringResource(R.string.index_dialog_body),
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { useIndexDraft = !useIndexDraft }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextMMD(
                    text = stringResource(R.string.use_github_index),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                SwitchMMD(checked = useIndexDraft, onCheckedChange = { useIndexDraft = it })
            }
            if (useIndexDraft) {
                Spacer(Modifier.height(8.dp))
                TextFieldMMD(
                    value = urlDraft,
                    onValueChange = { urlDraft = it },
                    placeholder = { TextMMD("https://raw.githubusercontent.com/…/index.json") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (urlDraft.trim() != IndexApi.DEFAULT_INDEX_URL) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButtonMMD(
                        onClick = { urlDraft = IndexApi.DEFAULT_INDEX_URL },
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        border = BorderStroke(2.dp, Color.Black),
                    ) {
                        TextMMD(stringResource(R.string.reset_default_index), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private fun shortIndexHost(url: String): String = try {
    val uri = java.net.URI(url.trim())
    val host = uri.host?.removePrefix("www.").orEmpty()
    val path = uri.path.orEmpty().trim('/').split('/').take(2).joinToString("/")
    if (host == "raw.githubusercontent.com" && path.isNotBlank()) path else host.ifBlank { url }
} catch (_: Exception) {
    url
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    showChevron: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TextMMD(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextMMD(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showChevron) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TextMMD(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
            )
            TextMMD(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.width(8.dp))
        SwitchMMD(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun CustomReposScreen(
    onBack: () -> Unit,
    onOpenApp: (CatalogApp) -> Unit,
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }

    val repos = Repo.customRepos
    val bindings = Repo.bindings

    Column(Modifier.fillMaxSize()) {
        InkAppBar(title = stringResource(R.string.custom_sources), onBack = onBack)
        SolidDivider(thickness = 2.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TextMMD(
                text = stringResource(R.string.custom_sources_desc),
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 20.sp,
            )
            TextFieldMMD(
                value = input,
                onValueChange = {
                    input = it
                    message = null
                },
                placeholder = { TextMMD(stringResource(R.string.owner_repo_fdroid_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            ButtonMMD(
                onClick = {
                    if (adding) return@ButtonMMD
                    adding = true
                    message = context.getString(R.string.adding_checking)
                    Repo.addCustomRepo(input) { res ->
                        adding = false
                        res.onSuccess { added ->
                            input = ""
                            message = context.getString(R.string.added_host, added.hostSubtitle)
                        }.onFailure { err ->
                            message = err.message ?: context.getString(R.string.invalid_source)
                        }
                    }
                },
                enabled = !adding && input.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                TextMMD(if (adding) stringResource(R.string.adding) else stringResource(R.string.add_source), style = MaterialTheme.typography.labelLarge)
            }
            if (!message.isNullOrBlank()) {
                TextMMD(message!!, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            }
        }

        SolidDivider(thickness = 1.dp)

        if (repos.isEmpty()) {
            CenteredState(
                text = stringResource(R.string.no_custom_sources),
                modifier = Modifier.weight(1f),
            )
        } else {
            ScrollList(Modifier.weight(1f)) {
                items(repos, key = { it.appKey }) { repo ->
                    val linked = repo.appKey in bindings
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(74.dp)
                            .clickable {
                                Repo.catalog.firstOrNull { it.appKey == repo.appKey }?.let(onOpenApp)
                            }
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TextMMD(
                                    text = repo.effectiveName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                PillBadge(repo.sourceType.label)
                            }
                            TextMMD(
                                text = repo.hostSubtitle + if (linked) stringResource(R.string.linked_suffix) else "",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { Repo.removeCustomRepo(repo) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.remove), tint = Color.Black)
                        }
                    }
                    DottedDivider(Modifier.padding(start = 16.dp))
                }
            }
        }
    }
}

@Composable
fun LinkInstalledAppScreen(
    app: CatalogApp,
    onBack: () -> Unit,
) {
    val selfPkg = LocalContext.current.packageName
    val installed = remember(Repo.installedApps, selfPkg) {
        Repo.installedApps.filter { it.packageName != selfPkg }
    }

    Column(Modifier.fillMaxSize()) {
        InkAppBar(title = stringResource(R.string.link_installed_title), onBack = onBack)
        SolidDivider(thickness = 2.dp)

        TextMMD(
            text = stringResource(R.string.pick_installed_app, app.name),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        SolidDivider(thickness = 1.dp)

        if (installed.isEmpty()) {
            CenteredState(
                text = stringResource(R.string.no_sideloaded_apps),
                modifier = Modifier.weight(1f),
                actionLabel = stringResource(R.string.go_back),
                onAction = onBack,
            )
        } else {
            ScrollList(Modifier.weight(1f)) {
                items(installed, key = { it.packageName }) { info ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(72.dp)
                            .clickable {
                                Repo.bindManually(app.appKey, info)
                                onBack()
                            }
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextMMD(
                                text = info.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextMMD(
                                text = "${formatVersionTag(info.versionName)} · ${info.packageName}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButtonMMD(
                            onClick = {
                                Repo.bindManually(app.appKey, info)
                                onBack()
                            },
                            modifier = Modifier.height(44.dp),
                            border = BorderStroke(2.dp, Color.Black),
                        ) {
                            TextMMD(stringResource(R.string.link), fontSize = 14.sp)
                        }
                    }
                    DottedDivider(Modifier.padding(start = 16.dp))
                }
            }
        }
    }
}

private const val PRIVACY_URL = "https://github.com/kongeskog/inkwell/blob/main/PRIVACY.md"
private const val TERMS_URL = "https://github.com/kongeskog/inkwell/blob/main/TERMS.md"

@Composable
fun LegalScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        InkAppBar(title = stringResource(R.string.privacy_terms), onBack = onBack)
        SolidDivider(thickness = 2.dp)

        ScrollList(Modifier.weight(1f)) {
            item(key = "unofficial") {
                LegalSection(
                    title = stringResource(R.string.legal_unofficial_title),
                    body = stringResource(R.string.legal_unofficial_body),
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "privacy") {
                LegalSection(
                    title = stringResource(R.string.legal_privacy_title),
                    body = stringResource(R.string.legal_privacy_body),
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "terms") {
                LegalSection(
                    title = stringResource(R.string.legal_terms_title),
                    body = stringResource(R.string.legal_terms_body),
                )
                DottedDivider(Modifier.padding(start = 16.dp))
            }

            item(key = "removal") {
                LegalSection(
                    title = stringResource(R.string.legal_removal_title),
                    body = stringResource(R.string.legal_removal_body),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButtonMMD(
                        onClick = { Installer.openExternalUrl(context, PRIVACY_URL) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        border = BorderStroke(2.dp, Color.Black),
                    ) {
                        TextMMD(stringResource(R.string.open_privacy), style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButtonMMD(
                        onClick = { Installer.openExternalUrl(context, TERMS_URL) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        border = BorderStroke(2.dp, Color.Black),
                    ) {
                        TextMMD(stringResource(R.string.open_terms), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun LegalSection(title: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TextMMD(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        TextMMD(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            lineHeight = 20.sp,
        )
    }
}
