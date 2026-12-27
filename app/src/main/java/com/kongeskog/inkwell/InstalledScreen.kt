package com.kongeskog.inkwell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.bottom_sheet.ModalBottomSheetMMD
import com.mudita.mmd.components.bottom_sheet.rememberModalBottomSheetMMDState
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.text.TextMMD

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun InstalledTab(
    listState: LazyListState,
    onOpenApp: (CatalogApp) -> Unit,
    onLinkPackageToCatalog: (InstalledAppInfo) -> Unit,
) {
    val context = LocalContext.current
    val catalogByKey = remember(Repo.catalog) { Repo.catalog.associateBy { it.appKey } }
    val bindings = Repo.bindings
    val updates = Repo.updates
    val installedApps = Repo.installedApps
    val showIcons = Repo.settings.showIconsInBrowse

    val appsWithUpdates = remember(catalogByKey, updates) {
        updates.values.mapNotNull { cand ->
            catalogByKey[cand.appKey]?.let { it to cand }
        }.sortedBy { it.first.name.lowercase() }
    }
    val upToDateApps = remember(catalogByKey, bindings, updates) {
        bindings.values
            .filter { it.appKey !in updates }
            .mapNotNull { b -> catalogByKey[b.appKey]?.let { it to b } }
            .sortedBy { it.first.name.lowercase() }
    }
    val boundPackages = remember(bindings) { bindings.values.map { it.packageName }.toSet() }
    val otherSideloaded = remember(installedApps, boundPackages) {
        installedApps.filter { it.packageName !in boundPackages }
    }

    var showOther by remember { mutableStateOf(true) }
    var selectedOther by remember { mutableStateOf<InstalledAppInfo?>(null) }

    Column(Modifier.fillMaxSize()) {
        // Explicit update check header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButtonMMD(
                onClick = { Repo.checkAllUpdates() },
                enabled = !Repo.checkingUpdates,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                border = BorderStroke(2.dp, Color.Black),
            ) {
                TextMMD(
                    text = if (Repo.checkingUpdates) Repo.updateCheckStatus.ifBlank { "Checking…" } else "Check for updates",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
            if (!Repo.checkingUpdates && Repo.updateCheckStatus.isNotBlank()) {
                TextMMD(
                    text = Repo.updateCheckStatus,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        SolidDivider(thickness = 1.dp)

        if (appsWithUpdates.isEmpty() && upToDateApps.isEmpty() && otherSideloaded.isEmpty()) {
            CenteredState(
                text = "No sideloaded apps detected yet.",
                modifier = Modifier.weight(1f),
                actionLabel = "Scan installed apps",
                onAction = { Repo.rescanInstalled() },
            )
        } else {
            ScrollList(Modifier.weight(1f), state = listState) {
                if (appsWithUpdates.isNotEmpty()) {
                    item(key = "hdr_updates") {
                        SectionHeader("Updates available (${appsWithUpdates.size})")
                    }
                    items(appsWithUpdates, key = { "upd_${it.first.appKey}" }) { (app, cand) ->
                        UpdateAppRow(
                            app = app,
                            candidate = cand,
                            showIcon = showIcons,
                            onOpen = { onOpenApp(app) },
                            onUpdate = {
                                Installer.startInstall(context, app, preResolved = cand.resolved)
                                onOpenApp(app)
                            },
                        )
                        DottedDivider(Modifier.padding(start = 16.dp))
                    }
                }

                if (upToDateApps.isNotEmpty()) {
                    item(key = "hdr_uptodate") {
                        SectionHeader("Matched & up to date (${upToDateApps.size})")
                    }
                    items(upToDateApps, key = { "ok_${it.first.appKey}" }) { (app, binding) ->
                        UpToDateRow(
                            app = app,
                            binding = binding,
                            showIcon = showIcons,
                            onClick = { onOpenApp(app) },
                        )
                        DottedDivider(Modifier.padding(start = 16.dp))
                    }
                }

                if (otherSideloaded.isNotEmpty()) {
                    item(key = "hdr_other") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clickable { showOther = !showOther }
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TextMMD(
                                text = "Other sideloaded apps (${otherSideloaded.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            TextMMD(
                                text = if (showOther) "Hide ▲" else "Show ▼",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        SolidDivider(Modifier.padding(start = 16.dp), thickness = 1.dp)
                    }
                    if (showOther) {
                        items(otherSideloaded, key = { "oth_${it.packageName}" }) { info ->
                            OtherInstalledRow(
                                info = info,
                                onClick = { selectedOther = info },
                            )
                            DottedDivider(Modifier.padding(start = 16.dp))
                        }
                    }
                }
            }
        }
    }

    val chosen = selectedOther
    if (chosen != null) {
        val perms = Installed.summarizePermissions(chosen.permissions)
        val sheetState = rememberModalBottomSheetMMDState(skipPartiallyExpanded = true)
        ModalBottomSheetMMD(onDismissRequest = { selectedOther = null }, sheetState = sheetState) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextMMD(
                    text = chosen.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                TextMMD(
                    text = "${formatVersionTag(chosen.versionName)} · ${chosen.packageName}",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (chosen.sha256.length >= 12) {
                    TextMMD(
                        text = "SHA-256: ${chosen.sha256.take(12)}…",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextMMD(
                    text = if (perms.isOffline) "Offline (no Internet permission)"
                    else "Permissions: ${perms.groups.joinToString(", ").ifBlank { "Standard" }}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButtonMMD(
                    onClick = {
                        selectedOther = null
                        Installer.launchApp(context, chosen.packageName)
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD("Open app", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButtonMMD(
                    onClick = {
                        selectedOther = null
                        onLinkPackageToCatalog(chosen)
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD("Link to catalog app", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButtonMMD(
                    onClick = {
                        selectedOther = null
                        Installer.launchUninstall(context, chosen.packageName)
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    border = BorderStroke(2.dp, Color.Black),
                ) {
                    TextMMD("Uninstall", style = MaterialTheme.typography.labelLarge)
                }
                ButtonMMD(
                    onClick = { selectedOther = null },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    TextMMD("Cancel", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp)) {
        TextMMD(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        SolidDivider(thickness = 1.dp)
    }
}

@Composable
private fun UpdateAppRow(
    app: CatalogApp,
    candidate: UpdateCandidate,
    showIcon: Boolean,
    onOpen: () -> Unit,
    onUpdate: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp)
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconBox(name = app.name, iconUrl = app.iconUrl, size = 44.dp, showRemoteIcon = showIcon)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TextMMD(
                text = app.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextMMD(
                text = "${formatVersionTag(candidate.installedVersion)} → ${formatVersionTag(candidate.availableVersion)}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            PillBadge(candidate.sourceLabel)
        }
        Spacer(Modifier.width(6.dp))
        ButtonMMD(
            onClick = onUpdate,
            modifier = Modifier.height(44.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        ) {
            TextMMD("Update", fontSize = 14.sp, maxLines = 1)
        }
    }
}

@Composable
private fun UpToDateRow(
    app: CatalogApp,
    binding: AppBinding,
    showIcon: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconBox(name = app.name, iconUrl = app.iconUrl, size = 44.dp, showRemoteIcon = showIcon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TextMMD(
                text = app.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextMMD(
                text = "${formatVersionTag(binding.installedVersionName)} · ${linkedByLabel(binding.linkedBy)}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
private fun OtherInstalledRow(
    info: InstalledAppInfo,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconBox(name = info.label, iconUrl = null, size = 40.dp, showRemoteIcon = false)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TextMMD(
                text = info.label,
                fontSize = 16.sp,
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
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = Color.Black,
            modifier = Modifier.size(22.dp),
        )
    }
}
