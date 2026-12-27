package com.kongeskog.inkwell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class MatchingTest {

    private fun fakeApp(
        topicId: Int,
        name: String,
        apkLink: String,
        version: String = "1.0.0",
        checksum: String? = null,
    ) = CatalogApp(
        appKey = "forum:$topicId",
        topicId = topicId,
        reviewId = topicId,
        slug = name.lowercase(),
        name = name,
        category = "utilities",
        apkLink = apkLink,
        apkVersion = version,
        apkChecksum = checksum,
        description = "Test app",
        knownIssues = "",
        screenshotUrls = emptyList(),
        iconUrl = null,
        inkappsUrl = null,
        username = "tester",
        authorRating = 5,
        communityAverage = 4.8,
        communityPlainAverage = 4.8,
        communityCount = 10,
        authorIsDeveloper = true,
        mmdDedicated = true,
        views = 100,
        postsCount = 5,
        likeCount = 10,
        createdAt = "2026-10-01T00:00:00Z",
        updatedAt = "2026-10-01T00:00:00Z",
        versionUpdatedAt = null,
        lastAccessDate = null,
    )

    @Test
    fun matchesPreExistingAppsBySha256FdroidIdAndLabel() {
        val shaA = "a".repeat(64)
        val shaB = "b".repeat(64)
        val shaC = "c".repeat(64)

        val catalog = listOf(
            fakeApp(1, "Calm Car", "https://github.com/kongeskog/calm-car/releases/download/v1.5.1/car.apk", "1.5.1", shaA),
            fakeApp(2, "SchildiChat Legacy - WhatsApp & More", "https://f-droid.org/packages/de.spiritcroc.riotx/", "1.6.0", null),
            fakeApp(3, "Katapult", "https://github.com/gezimos/Katapult/releases", "1.4.0", null),
        )
        val installed = listOf(
            InstalledAppInfo("com.kongeskog.car", "Car Remote", "1.5.1", 15, "/a.apk", 100L, shaA, emptyList()),
            InstalledAppInfo("de.spiritcroc.riotx", "SchildiChat", "1.5.0", 150, "/b.apk", 100L, shaB, emptyList()),
            InstalledAppInfo("com.gezimos.katapult", "Katapult", "1.3.0", 13, "/c.apk", 100L, shaC, emptyList()),
        )

        val bindings = Installed.matchBindings(catalog, installed, emptyMap())
        assertEquals(3, bindings.size)
        assertEquals("sha256", bindings["forum:1"]?.linkedBy)
        assertEquals("com.kongeskog.car", bindings["forum:1"]?.packageName)
        assertEquals("fdroid_id", bindings["forum:2"]?.linkedBy)
        assertEquals("label", bindings["forum:3"]?.linkedBy)
    }

    @Test
    fun skipsAmbiguousLabelMatches() {
        val catalog = listOf(fakeApp(50, "Notes", "https://example.com/notes.apk"))
        val installed = listOf(
            InstalledAppInfo("com.a.notes", "Notes", "1.0", 1, "/a.apk", 1L, "d".repeat(64), emptyList()),
            InstalledAppInfo("com.b.notes", "Notes", "2.0", 2, "/b.apk", 1L, "e".repeat(64), emptyList()),
        )
        val bindings = Installed.matchBindings(catalog, installed, emptyMap())
        assertTrue(bindings.isEmpty())
    }

    @Test
    fun detectsChecksumUpdateAndPreventsFalseDowngrade() {
        val oldSha = "1".repeat(64)
        val newSha = "2".repeat(64)

        // Newer forum version + different SHA -> UpdateAvailable
        val appNewer = fakeApp(10, "Ferry", "https://github.com/kongeskog/ferry/releases/download/v1.2.0/ferry.apk", "1.2.0", newSha)
        val bindingOld = AppBinding("forum:10", "com.kongeskog.ferry", "1.1.0", 11, oldSha, "sha256")
        val upd = Installed.checkAppUpdate(appNewer, bindingOld, null)
        assertNotNull(upd)
        assertEquals("1.2.0", upd!!.availableVersion)

        // User already installed 1.3.0 directly from GitHub while forum still has 1.2.0 -> NO false downgrade!
        val bindingAhead = AppBinding("forum:10", "com.kongeskog.ferry", "1.3.0", 13, oldSha, "install")
        assertNull(Installed.checkAppUpdate(appNewer, bindingAhead, null))

        // Ignored version suppresses prompt
        val bindingIgnored = bindingOld.copy(ignoredVersion = "1.2.0")
        assertNull(Installed.checkAppUpdate(appNewer, bindingIgnored, null))

        // Label-matched local build at same version (different signing/API keys) must NOT false-prompt
        val bindingLocalSameVer = AppBinding("forum:10", "com.kongeskog.ferry", "1.2.0", 12, oldSha, "label")
        assertNull(Installed.checkAppUpdate(appNewer, bindingLocalSameVer, null))

        // Install/sha256-matched app at same version with new SHA-256 DOES detect hotfix rebuild
        val bindingInstalledHotfix = AppBinding("forum:10", "com.kongeskog.ferry", "1.2.0", 12, oldSha, "install")
        assertNotNull(Installed.checkAppUpdate(appNewer, bindingInstalledHotfix, null))
    }

    @Test
    fun detectsGitHubAndFDroidResolvedUpdates() {
        val ghApp = fakeApp(20, "Katapult", "https://github.com/gezimos/Katapult/releases", "1.3.0")
        val ghBinding = AppBinding("forum:20", "com.gezimos.katapult", "1.3.0", 13, "a".repeat(64), "label")
        val ghResolved = ResolvedApk("https://example.com/k.apk", "1.4.0", sourceLabel = "GitHub")
        val ghUpdate = Installed.checkAppUpdate(ghApp, ghBinding, ghResolved)
        assertNotNull(ghUpdate)
        assertEquals("GitHub", ghUpdate!!.sourceLabel)
        assertEquals("1.4.0", ghUpdate.availableVersion)

        // Label-matched local build at same version with differing GitHub SHA must NOT false-prompt
        val ghSameVerDiffSha = ResolvedApk("https://example.com/k.apk", "1.3.0", sha256 = "f".repeat(64), sourceLabel = "GitHub")
        assertNull(Installed.checkAppUpdate(ghApp, ghBinding, ghSameVerDiffSha))

        // Install-matched app at same version with new GitHub SHA DOES detect hotfix rebuild
        assertNotNull(Installed.checkAppUpdate(ghApp, ghBinding.copy(linkedBy = "install"), ghSameVerDiffSha))

        val fdApp = fakeApp(21, "Notes", "https://f-droid.org/packages/org.fossify.notes/", "1.6.0")
        val fdBinding = AppBinding("forum:21", "org.fossify.notes", "1.6.0", 12L, "b".repeat(64), "fdroid_id")
        val fdResolved = ResolvedApk("https://f-droid.org/repo/org.fossify.notes_13.apk", "1.7.0", versionCode = 13L, sourceLabel = "F-Droid")
        val fdUpdate = Installed.checkAppUpdate(fdApp, fdBinding, fdResolved)
        assertNotNull(fdUpdate)
        assertEquals("F-Droid", fdUpdate!!.sourceLabel)
    }

    @Test
    fun summarizesOfflineAndNetworkedPermissions() {
        val offline = Installed.summarizePermissions(listOf("android.permission.CAMERA"))
        assertTrue(offline.isOffline)
        assertEquals(listOf("Camera"), offline.groups)

        val online = Installed.summarizePermissions(
            listOf("android.permission.INTERNET", "android.permission.ACCESS_FINE_LOCATION"),
        )
        assertFalse(online.isOffline)
        assertEquals(listOf("Internet", "Location"), online.groups)
    }

    @Test
    fun storePersistsCatalogBindingsAndEtagsAtomically() {
        val dir = Files.createTempDirectory("inkwell-store-test").toFile()
        try {
            val store = Store(dir)
            val app = fakeApp(42, "Calm QR", "https://github.com/kongeskog/calm-qr/releases/download/v1.0/a.apk", "1.0.0", "f".repeat(64))
            store.writeCatalog(listOf(app), fetchedAt = 123456L)
            val loaded = store.readCatalog()
            assertNotNull(loaded)
            assertEquals(123456L, loaded!!.fetchedAt)
            assertEquals(1, loaded.apps.size)
            assertEquals("Calm QR", loaded.apps[0].name)

            store.writeBindings(listOf(AppBinding("forum:42", "com.kongeskog.qr", "1.0.0", 1L, "f".repeat(64), "sha256")))
            assertEquals("com.kongeskog.qr", store.readBindings()["forum:42"]?.packageName)

            store.put("https://api.github.com/repos/a/b/releases/latest", "\"etag-1\"", "{\"tag_name\":\"v1.0\"}", 999L)
            assertEquals("\"etag-1\"", store.get("https://api.github.com/repos/a/b/releases/latest")?.etag)
        } finally {
            dir.deleteRecursively()
        }
    }
}
