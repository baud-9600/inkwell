package com.kongeskog.inkwell

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

/** Persistent ETag cache abstraction so Resolver can run on JVM tests and Android Store alike. */
interface EtagStore {
    data class Entry(val etag: String?, val body: String, val fetchedAt: Long)

    fun get(url: String): Entry?
    fun put(url: String, etag: String?, body: String, fetchedAt: Long = System.currentTimeMillis())
}

/**
 * Classifies forum / user app links and resolves GitHub Releases, F-Droid, and Codeberg
 * URLs to concrete `arm64-v8a` / universal APK downloads.
 */
object Resolver {

    data class ReleaseAsset(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long? = null,
        val sha256: String? = null,
    )

    private val GITHUB_RESERVED = setOf(
        "topics", "explore", "orgs", "users", "search", "settings",
        "marketplace", "sponsors", "features", "pricing", "enterprise", "about",
    )

    private val FDROID_PACKAGE_RE = Regex("^/(?:[a-zA-Z_-]+/)?packages/([A-Za-z0-9._]+)/?$")
    private val FDROID_REPO_APK_RE = Regex("^/repo/([A-Za-z0-9._]+)_(\\d+)\\.apk$", RegexOption.IGNORE_CASE)

    /** Pure, deterministic URL classification. */
    fun classify(rawUrl: String): InstallSource {
        val url = rawUrl.trim()
        if (url.isEmpty()) return InstallSource.ExternalWeb("")

        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return InstallSource.ExternalWeb(url)
        }

        val host = uri.host?.lowercase()?.removePrefix("www.").orEmpty()
        val path = uri.path.orEmpty()
        val segments = path.split('/').filter { it.isNotEmpty() }

        // 1. Direct .apk URL (still extract upstream GitHub/Codeberg/F-Droid metadata when present!)
        if (path.endsWith(".apk", ignoreCase = true)) {
            val ghRepo = if (host == "github.com" && segments.size >= 4 && segments[2].equals("releases", ignoreCase = true)) {
                "${segments[0]}/${segments[1].removeSuffix(".git")}"
            } else {
                null
            }
            val cbRepo = if (host == "codeberg.org" && segments.size >= 4 && segments[2].equals("releases", ignoreCase = true)) {
                "${segments[0]}/${segments[1].removeSuffix(".git")}"
            } else {
                null
            }
            val fdroidPkg = if (host == "f-droid.org") {
                FDROID_REPO_APK_RE.find(path)?.groupValues?.get(1)
            } else {
                null
            }
            return InstallSource.DirectApk(
                url = url,
                githubRepo = ghRepo,
                codebergRepo = cbRepo,
                fdroidPackageId = fdroidPkg,
            )
        }

        // 2. GitHub repo or release page
        if (host == "github.com" && segments.size >= 2) {
            val owner = segments[0]
            val repo = segments[1].removeSuffix(".git")
            if (owner.lowercase() !in GITHUB_RESERVED && repo.isNotBlank()) {
                val tagHint = if (segments.size >= 5 && segments[2] == "releases" && segments[3] == "tag") {
                    segments[4]
                } else {
                    null
                }
                return InstallSource.GitHubRelease(owner, repo, tagHint)
            }
        }

        // 3. F-Droid package page (with optional locale prefix such as /pl/packages/...)
        if (host == "f-droid.org") {
            val m = FDROID_PACKAGE_RE.find(path)
            if (m != null) {
                return InstallSource.FDroidPackage(m.groupValues[1])
            }
        }

        // 4. Codeberg repo or release page
        if (host == "codeberg.org" && segments.size >= 2) {
            val owner = segments[0]
            val repo = segments[1].removeSuffix(".git")
            if (repo.isNotBlank()) {
                val tagHint = if (segments.size >= 5 && segments[2] == "releases" && segments[3] == "tag") {
                    segments[4]
                } else {
                    null
                }
                return InstallSource.CodebergRelease(owner, repo, tagHint)
            }
        }

        // 5. Google Play Store link (extract package ID for Aurora Store handoff & matching)
        if (host == "play.google.com") {
            val pkgId = queryParam(uri.rawQuery, "id")
            return InstallSource.ExternalWeb(url, playPackageId = pkgId)
        }

        return InstallSource.ExternalWeb(url)
    }

    /**
     * Parses a user-entered custom GitHub repository string:
     * accepts `owner/repo` or `https://github.com/owner/repo/...`.
     */
    fun parseCustomGitHubInput(input: String): Pair<String, String>? {
        val trimmed = input.trim().removeSuffix("/")
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            val src = classify(trimmed)
            return when (src) {
                is InstallSource.GitHubRelease -> src.owner to src.repo
                is InstallSource.DirectApk -> src.githubRepo?.split("/")?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
                else -> null
            }
        }
        val clean = trimmed.removePrefix("github.com/").removePrefix("www.github.com/")
        val parts = clean.split('/').filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1].removeSuffix(".git")
        val valid = Regex("^[A-Za-z0-9._-]+$")
        if (!valid.matches(owner) || !valid.matches(repo)) return null
        return owner to repo
    }

    /**
     * Deterministic APK asset selector optimized for Mudita Kompakt (`arm64-v8a`, Android 12).
     * Excludes non-ARM64 incompatible binaries (`x86`, `x86_64`, `androidTest`, `wear`, `tv`).
     * Preference order:
     *  1. Explicit `arm64-v8a` / `arm64` / `aarch64` release APK
     *  2. Universal / ABI-neutral release APK
     *  3. `armeabi-v7a` / `armv7` release APK (last-resort ARM fallback)
     *  4. Debug ARM64/universal APK (only if no release APK exists)
     */
    fun pickBestApkAsset(assets: List<ReleaseAsset>): ReleaseAsset? {
        val apks = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank()
        }
        if (apks.isEmpty()) return null

        val compatible = apks.filterNot { asset ->
            val n = asset.name.lowercase()
            isIncompatibleAbi(n) || isExcludedVariant(n)
        }
        if (compatible.isEmpty()) return null

        return compatible.minWithOrNull(
            compareBy<ReleaseAsset>(
                { scoreAssetTier(it.name.lowercase()) },
                { scoreAssetFlavor(it.name.lowercase()) },
                { it.name.length },
                { it.name.lowercase() },
            ),
        )
    }

    private fun isIncompatibleAbi(n: String): Boolean {
        val hasArm64 = n.contains("arm64") || n.contains("aarch64")
        if (hasArm64) return false
        return n.contains("x86_64") || n.contains("x86-64") || n.contains("amd64") ||
            Regex("(^|[-_.])x86([-_.]|$)").containsMatchIn(n) ||
            n.contains("mips")
    }

    private fun isExcludedVariant(n: String): Boolean =
        n.contains("androidtest") ||
            Regex("(^|[-_.])(wear|wearos|watch|androidtv|tv|automotive)([-_.]|$)").containsMatchIn(n)

    private fun isDebugBuild(n: String): Boolean =
        Regex("(^|[-_.])debug([-_.]|$)").containsMatchIn(n)

    private fun isArm32Only(n: String): Boolean {
        if (n.contains("arm64") || n.contains("aarch64") || n.contains("universal")) return false
        return n.contains("armeabi") || n.contains("armv7") || n.contains("arm32") ||
            Regex("(^|[-_.])v7a([-_.]|$)").containsMatchIn(n)
    }

    private fun scoreAssetTier(n: String): Int {
        val debug = isDebugBuild(n)
        val arm64 = n.contains("arm64") || n.contains("aarch64")
        val arm32 = isArm32Only(n)
        return when {
            !debug && arm64 -> 0
            !debug && !arm32 -> 1 // universal / no ABI suffix
            !debug && arm32 -> 2
            debug && arm64 -> 3
            debug && !arm32 -> 4
            else -> 5
        }
    }

    private fun scoreAssetFlavor(n: String): Int = when {
        n.contains("foss") || n.contains("fdroid") || n.contains("github") || n.contains("nokey") -> 0
        n.contains("release") || n.contains("signed") || n.contains("universal") -> 1
        n.contains("gms") || n.contains("play") -> 3
        else -> 2
    }

    // ---- Pure JSON parsers (unit-tested on JVM) ----

    fun parseGitHubRelease(json: String, sourceLabel: String = "GitHub"): ResolvedApk? {
        val o = JSONObject(json)
        if (o.optBoolean("draft", false)) return null
        val tag = o.optString("tag_name", "").trim()
        val notes = o.optString("body", "").trim()
        val assets = parseAssetsArray(o.optJSONArray("assets"))
        val best = pickBestApkAsset(assets) ?: return null
        val version = VersionCompare.normalize(tag).ifBlank { tag }
        return ResolvedApk(
            downloadUrl = best.downloadUrl,
            versionName = version,
            sha256 = best.sha256,
            sizeBytes = best.sizeBytes,
            releaseNotes = notes,
            sourceLabel = sourceLabel,
            assetName = best.name,
        )
    }

    fun parseGitHubReleasesList(json: String, sourceLabel: String = "GitHub"): ResolvedApk? {
        val arr = JSONArray(json)
        var prereleaseFallback: ResolvedApk? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("draft", false)) continue
            val parsed = parseGitHubRelease(o.toString(), sourceLabel) ?: continue
            if (!o.optBoolean("prerelease", false)) return parsed
            if (prereleaseFallback == null) prereleaseFallback = parsed
        }
        return prereleaseFallback
    }

    fun parseFDroidPackage(packageId: String, json: String): ResolvedApk? {
        val o = JSONObject(json)
        val suggested = o.optLong("suggestedVersionCode", -1L)
        if (suggested <= 0L) return null
        var versionName = suggested.toString()
        val pkgs = o.optJSONArray("packages")
        if (pkgs != null) {
            for (i in 0 until pkgs.length()) {
                val p = pkgs.optJSONObject(i) ?: continue
                if (p.optLong("versionCode", -1L) == suggested) {
                    val vn = p.optString("versionName", "").trim()
                    if (vn.isNotEmpty()) versionName = vn
                    break
                }
            }
        }
        return ResolvedApk(
            downloadUrl = "https://f-droid.org/repo/${packageId}_${suggested}.apk",
            versionName = versionName,
            versionCode = suggested,
            sourceLabel = "F-Droid",
            packageNameHint = packageId,
            assetName = "${packageId}_${suggested}.apk",
        )
    }

    fun parseCodebergRelease(json: String): ResolvedApk? =
        parseGitHubRelease(json, sourceLabel = "Codeberg")

    fun parseCodebergReleasesList(json: String): ResolvedApk? =
        parseGitHubReleasesList(json, sourceLabel = "Codeberg")

    private fun parseAssetsArray(arr: JSONArray?): List<ReleaseAsset> {
        if (arr == null) return emptyList()
        val out = ArrayList<ReleaseAsset>(arr.length())
        for (i in 0 until arr.length()) {
            val a = arr.optJSONObject(i) ?: continue
            val name = a.optString("name", "").trim()
            val url = a.optString("browser_download_url", "").trim()
            val size = if (a.has("size") && !a.isNull("size")) a.optLong("size", -1L).takeIf { it > 0 } else null
            val digest = parseSha256Digest(a.optString("digest", ""))
            if (name.isNotEmpty() && url.isNotEmpty()) {
                out += ReleaseAsset(name, url, size, digest)
            }
        }
        return out
    }

    private fun parseSha256Digest(raw: String): String? {
        val s = raw.trim().lowercase()
        if (!s.startsWith("sha256:")) return null
        val hex = s.removePrefix("sha256:")
        return if (hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }) hex else null
    }

    // ---- Network resolution with ETag caching ----

    fun resolve(
        app: CatalogApp,
        etagStore: EtagStore,
        githubToken: String = "",
        preferUpstreamLatest: Boolean = false,
    ): ResolvedApk? {
        val src = app.source
        return when (src) {
            is InstallSource.DirectApk -> {
                if (preferUpstreamLatest) {
                    if (src.githubRepo != null) {
                        val (owner, repo) = src.githubRepo.split("/")
                        val latest = resolveGitHub(owner, repo, null, etagStore, githubToken)
                        if (latest != null) return latest
                    } else if (src.codebergRepo != null) {
                        val (owner, repo) = src.codebergRepo.split("/")
                        val latest = resolveCodeberg(owner, repo, etagStore)
                        if (latest != null) return latest
                    } else if (src.fdroidPackageId != null) {
                        val latest = resolveFDroid(src.fdroidPackageId, etagStore)
                        if (latest != null) return latest
                    }
                }
                ResolvedApk(
                    downloadUrl = src.url,
                    versionName = app.apkVersion,
                    sha256 = app.apkChecksum,
                    sourceLabel = when {
                        app.isCustom -> "GitHub"
                        app.isCurated -> "Index"
                        else -> "Forum"
                    },
                    packageNameHint = app.packageNameHint ?: src.fdroidPackageId,
                    assetName = src.url.substringAfterLast('/').substringBefore('?'),
                )
            }
            is InstallSource.GitHubRelease ->
                resolveGitHub(src.owner, src.repo, src.tagHint, etagStore, githubToken)
            is InstallSource.FDroidPackage ->
                resolveFDroid(src.packageId, etagStore)
            is InstallSource.CodebergRelease ->
                resolveCodeberg(src.owner, src.repo, etagStore)
            is InstallSource.ExternalWeb -> null
        }
    }

    fun resolveGitHub(
        owner: String,
        repo: String,
        tagHint: String?,
        etagStore: EtagStore,
        githubToken: String = "",
    ): ResolvedApk? {
        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/vnd.github+json"
        if (githubToken.isNotBlank()) {
            headers["Authorization"] = "Bearer ${githubToken.trim()}"
        }

        // 1. Try /releases/latest first (always gets latest stable release).
        val latestUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
        fetchCached(latestUrl, headers, etagStore)?.let { body ->
            parseGitHubRelease(body)?.let { return it }
        }

        // 2. If a specific tag was linked and /latest had no APK or 404'd, try that tag.
        if (!tagHint.isNullOrBlank()) {
            val tagUrl = "https://api.github.com/repos/$owner/$repo/releases/tags/$tagHint"
            fetchCached(tagUrl, headers, etagStore)?.let { body ->
                parseGitHubRelease(body)?.let { return it }
            }
        }

        // 3. Fallback to /releases?per_page=5 (catches repos that only publish prereleases!).
        val listUrl = "https://api.github.com/repos/$owner/$repo/releases?per_page=5"
        fetchCached(listUrl, headers, etagStore)?.let { body ->
            parseGitHubReleasesList(body)?.let { return it }
        }
        return null
    }

    fun resolveFDroid(packageId: String, etagStore: EtagStore): ResolvedApk? {
        val url = "https://f-droid.org/api/v1/packages/$packageId"
        val body = fetchCached(url, emptyMap(), etagStore) ?: return null
        return parseFDroidPackage(packageId, body)
    }

    fun resolveCodeberg(owner: String, repo: String, etagStore: EtagStore): ResolvedApk? {
        val latestUrl = "https://codeberg.org/api/v1/repos/$owner/$repo/releases/latest"
        fetchCached(latestUrl, emptyMap(), etagStore)?.let { body ->
            parseCodebergRelease(body)?.let { return it }
        }
        val listUrl = "https://codeberg.org/api/v1/repos/$owner/$repo/releases?limit=5"
        fetchCached(listUrl, emptyMap(), etagStore)?.let { body ->
            parseCodebergReleasesList(body)?.let { return it }
        }
        return null
    }

    private fun fetchCached(
        url: String,
        headers: Map<String, String>,
        etagStore: EtagStore,
    ): String? {
        val cached = etagStore.get(url)
        return try {
            val resp = Net.get(url, headers = headers, etag = cached?.etag)
            if (resp.code == 304) {
                cached?.body
            } else {
                etagStore.put(url, resp.etag, resp.body)
                resp.body
            }
        } catch (e: HttpError) {
            if (e.code == 404) null else cached?.body
        } catch (_: Exception) {
            cached?.body
        }
    }

    private fun queryParam(rawQuery: String?, key: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        for (pair in rawQuery.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val k = pair.substring(0, idx)
            if (k == key) {
                return URLDecoder.decode(pair.substring(idx + 1), "UTF-8").trim().ifBlank { null }
            }
        }
        return null
    }
}
