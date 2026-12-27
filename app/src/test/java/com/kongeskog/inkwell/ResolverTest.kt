package com.kongeskog.inkwell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolverTest {

    @Test
    fun classifiesAllRealForumLinkPatterns() {
        // Direct GitHub APK (extracts upstream repo too)
        val ghDirect = Resolver.classify("https://github.com/kongeskog/calm-car/releases/download/v1.6.0/Calm-Car-1.6.0.apk")
        assertTrue(ghDirect is InstallSource.DirectApk)
        assertEquals("kongeskog/calm-car", (ghDirect as InstallSource.DirectApk).githubRepo)
        assertTrue(ghDirect.isOpenSource)
        assertTrue(ghDirect.installableDirectly)

        // GitHub releases page, repo root, tree/main, tag with query string
        val katapult = Resolver.classify("https://github.com/gezimos/Katapult/releases")
        assertEquals(InstallSource.GitHubRelease("gezimos", "Katapult", null), katapult)

        val operator = Resolver.classify("https://github.com/OperatorChat/Operator/tree/main")
        assertEquals(InstallSource.GitHubRelease("OperatorChat", "Operator", null), operator)

        val tagWithUtm = Resolver.classify("https://github.com/MOIIZEZ/Manager/releases/tag/v1.3.0?utm_source=chatgpt.com")
        assertEquals(InstallSource.GitHubRelease("MOIIZEZ", "Manager", "v1.3.0"), tagWithUtm)

        // F-Droid package pages (with and without locale prefix) & direct F-Droid repo APK
        val schildi = Resolver.classify("https://f-droid.org/packages/de.spiritcroc.riotx/")
        assertEquals(InstallSource.FDroidPackage("de.spiritcroc.riotx"), schildi)

        val ddgPl = Resolver.classify("https://f-droid.org/pl/packages/com.duckduckgo.mobile.android/")
        assertEquals(InstallSource.FDroidPackage("com.duckduckgo.mobile.android"), ddgPl)

        val btDirect = Resolver.classify("https://f-droid.org/repo/com.atharok.btremote_27.apk")
        assertTrue(btDirect is InstallSource.DirectApk)
        assertEquals("com.atharok.btremote", btDirect.knownPackageId)
        assertTrue(btDirect.isOpenSource)

        // Codeberg direct APK & repo page
        val cbDirect = Resolver.classify("https://codeberg.org/jtaekman/sidespot/releases/download/v0.2.1/sidespot-v0.2.1.apk")
        assertTrue(cbDirect is InstallSource.DirectApk)
        assertEquals("jtaekman/sidespot", (cbDirect as InstallSource.DirectApk).codebergRepo)

        val cbPage = Resolver.classify("https://codeberg.org/davidanderlohr/KompaktCalendar/releases")
        assertEquals(InstallSource.CodebergRelease("davidanderlohr", "KompaktCalendar", null), cbPage)

        // Play Store with and without package id
        val play = Resolver.classify("https://play.google.com/store/apps/details?id=gov.la.omv.lawallet&hl=en_US")
        assertTrue(play is InstallSource.ExternalWeb)
        assertFalse(play.installableDirectly)
        assertFalse(play.isOpenSource)
        assertEquals("gov.la.omv.lawallet", play.knownPackageId)

        val barePlay = Resolver.classify("https://play.google.com")
        assertTrue(barePlay is InstallSource.ExternalWeb)
        assertNull(barePlay.knownPackageId)
    }

    @Test
    fun picksArm64OverUniversalAndExcludesX86AndDebug() {
        val assets = listOf(
            Resolver.ReleaseAsset("app-x86_64-release.apk", "https://example.com/x86_64.apk"),
            Resolver.ReleaseAsset("app-armeabi-v7a-release.apk", "https://example.com/v7a.apk"),
            Resolver.ReleaseAsset("app-arm64-v8a-debug.apk", "https://example.com/arm64-debug.apk"),
            Resolver.ReleaseAsset("app-universal-release.apk", "https://example.com/universal.apk"),
            Resolver.ReleaseAsset("app-arm64-v8a-release.apk", "https://example.com/arm64.apk"),
            Resolver.ReleaseAsset("checksums.txt", "https://example.com/checksums.txt"),
        )
        val picked = Resolver.pickBestApkAsset(assets)
        assertNotNull(picked)
        assertEquals("app-arm64-v8a-release.apk", picked!!.name)
    }

    @Test
    fun fallsBackToUniversalWhenNoArm64SpecificAsset() {
        val assets = listOf(
            Resolver.ReleaseAsset("Katapult-x86_64.apk", "https://example.com/x86.apk"),
            Resolver.ReleaseAsset("Katapult-wear.apk", "https://example.com/wear.apk"),
            Resolver.ReleaseAsset("Katapult-v1.4.apk", "https://example.com/katapult.apk"),
        )
        val picked = Resolver.pickBestApkAsset(assets)
        assertEquals("Katapult-v1.4.apk", picked?.name)
    }

    @Test
    fun rejectsOnlyIncompatibleX86AndTestApks() {
        val assets = listOf(
            Resolver.ReleaseAsset("app-x86.apk", "https://example.com/x86.apk"),
            Resolver.ReleaseAsset("app-androidTest.apk", "https://example.com/test.apk"),
        )
        assertNull(Resolver.pickBestApkAsset(assets))
    }

    @Test
    fun parsesGitHubReleaseIncludingSha256Digest() {
        val sha = "1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef"
        val json = """
            {
              "tag_name": "v1.4.2",
              "draft": false,
              "prerelease": false,
              "body": "Bug fixes for Kompakt.",
              "assets": [
                {
                  "name": "Katapult-arm64-v8a.apk",
                  "size": 4194304,
                  "digest": "sha256:$sha",
                  "browser_download_url": "https://github.com/gezimos/Katapult/releases/download/v1.4.2/Katapult-arm64-v8a.apk"
                }
              ]
            }
        """.trimIndent()

        val resolved = Resolver.parseGitHubRelease(json)
        assertNotNull(resolved)
        assertEquals("1.4.2", resolved!!.versionName)
        assertEquals(sha, resolved.sha256)
        assertEquals(4194304L, resolved.sizeBytes)
        assertEquals("GitHub", resolved.sourceLabel)
    }

    @Test
    fun parsesFDroidApiV1Package() {
        val json = """
            {
              "packageName": "org.fossify.notes",
              "suggestedVersionCode": 13,
              "packages": [
                {"versionName": "1.7.0", "versionCode": 13},
                {"versionName": "1.6.0", "versionCode": 12}
              ]
            }
        """.trimIndent()
        val resolved = Resolver.parseFDroidPackage("org.fossify.notes", json)
        assertNotNull(resolved)
        assertEquals("https://f-droid.org/repo/org.fossify.notes_13.apk", resolved!!.downloadUrl)
        assertEquals("1.7.0", resolved.versionName)
        assertEquals(13L, resolved.versionCode)
        assertEquals("org.fossify.notes", resolved.packageNameHint)
    }

    @Test
    fun parsesCodebergReleaseAndGitHubPrereleaseFallback() {
        val cbJson = """
            {
              "tag_name": "v1.1.1",
              "draft": false,
              "prerelease": false,
              "body": "Codeberg build",
              "assets": [
                {"name": "KompaktCalendar.apk", "size": 2100000, "browser_download_url": "https://codeberg.org/davidanderlohr/KompaktCalendar/releases/download/v1.1.1/KompaktCalendar.apk"}
              ]
            }
        """.trimIndent()
        val cb = Resolver.parseCodebergRelease(cbJson)
        assertNotNull(cb)
        assertEquals("Codeberg", cb!!.sourceLabel)
        assertEquals("1.1.1", cb.versionName)

        val preListJson = """
            [
              {"tag_name": "v0.4.0-draft", "draft": true, "prerelease": false, "assets": [{"name": "a.apk", "browser_download_url": "https://x/a.apk"}]},
              {"tag_name": "v0.3.4-beta", "draft": false, "prerelease": true, "assets": [{"name": "op-arm64.apk", "browser_download_url": "https://x/op-arm64.apk"}]}
            ]
        """.trimIndent()
        val pre = Resolver.parseGitHubReleasesList(preListJson)
        assertNotNull(pre)
        assertEquals("0.3.4-beta", pre!!.versionName)
    }

    @Test
    fun parsesCustomGitHubInputs() {
        assertEquals("kongeskog" to "inkwell", Resolver.parseCustomGitHubInput("kongeskog/inkwell"))
        assertEquals("gezimos" to "Katapult", Resolver.parseCustomGitHubInput("https://github.com/gezimos/Katapult/releases"))
        assertEquals("owner" to "repo", Resolver.parseCustomGitHubInput("github.com/owner/repo.git"))
        assertNull(Resolver.parseCustomGitHubInput("not-a-repo"))
    }
}
