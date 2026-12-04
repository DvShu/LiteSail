package com.joel.litesail.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AppUpdateTest {
    @Test
    fun followsTrackedVersionAcrossRenamesAndPermanentRedirects() {
        val source = "https://cdn.example/download/314159"
        val update = requireNotNull(AppUpdate.fromTag("v1.2.3", "1.2.2"))
        assertEquals(update.tag, AppUpdate.trackedTag(update.tag, source, "other.apk"))
        assertEquals(update.tag, AppUpdate.trackedTag(null, update.downloadUrl, "other.apk"))
        assertEquals(update.tag, AppUpdate.trackedTag(null, source, "LiteSail-v1.2.3 (2).apk"))
        assertEquals(update.tag, AppUpdate.trackedTag(null, source, update.fileName))
        assertNull(AppUpdate.trackedTag(null, source, "other.apk"))
        assertNull(AppUpdate.trackedTag(null, source, "LiteSail-v1.2.3.apk.zip"))
    }

    @Test
    fun tracksTheReleaseFromTheOriginalDownloadRequest() {
        val update = requireNotNull(AppUpdate.fromTag("v1.2.3", "1.2.2"))
        assertEquals(update.tag, AppUpdate.tagFromDownloadUrl(update.downloadUrl))
        assertEquals(update.tag, AppUpdate.tagFromDownloadUrl(update.downloadUrl.removePrefix("https://gh-proxy.org/")))
        assertNull(AppUpdate.tagFromDownloadUrl(update.downloadUrl.replace("v1.2.3/", "v1.2.2/")))
        assertNull(AppUpdate.tagFromDownloadUrl("LiteSail-v1.2.3 (1).apk"))
    }

    @Test
    fun publishedReleaseWithTheMatchingApkOffersUpdate() {
        val result = GitHubUpdates.evaluateRelease("v0.11.0", "0.10.0", true, setOf("LiteSail-v0.11.0.apk"), "更新说明")

        val update = (result as GitHubUpdates.Result.Available).update
        assertEquals("0.11.0", update.versionName)
        assertEquals("更新说明", update.releaseNotes)
    }

    @Test
    fun releaseMustBePublishedAndHaveTheMatchingApk() {
        val tag = "v0.11.0"
        val installed = "0.10.0"
        assertSame(GitHubUpdates.Result.Unavailable,
            GitHubUpdates.evaluateRelease(tag, installed, false, setOf("LiteSail-v0.11.0.apk"), null))
        assertSame(GitHubUpdates.Result.Unavailable,
            GitHubUpdates.evaluateRelease(tag, installed, true, setOf("LiteSail-v0.10.0.apk"), null))
    }

    @Test
    fun olderPublishedReleaseWithAnApkIsUpToDate() {
        assertSame(GitHubUpdates.Result.UpToDate,
            GitHubUpdates.evaluateRelease("v0.9.2", "0.10.0", true, setOf("LiteSail-v0.9.2.apk"), null))
    }

    @Test
    fun matchingVersionDoesNotOfferUpdate() {
        assertNull(AppUpdate.fromTag("v0.3.0", "0.3.0") { error("Matching version should not load release notes") })
        assertNull(AppUpdate.fromTag("v0.3.0", "v0.3.0"))
    }

    @Test
    fun olderVersionDoesNotOfferUpdate() {
        assertNull(AppUpdate.fromTag("v0.9.1", "0.10.0") { error("Older version should not load release notes") })
    }

    @Test
    fun newerVersionOffersUpdate() {
        assertNotNull(AppUpdate.fromTag("v0.10.0", "0.9.1"))
        assertNotNull(AppUpdate.fromTag("v1.0.0", "0.10.0"))
    }

    @Test
    fun unsupportedCurrentVersionDoesNotOfferUpdate() {
        assertNull(AppUpdate.fromTag("v0.3.1", "0.3.0-dev"))
    }

    @Test
    fun updateUsesProxiedApkForTheExactTag() {
        val update = requireNotNull(AppUpdate.fromTag("v0.3.1", "0.3.0") { tag ->
            assertEquals("v0.3.1", tag)
            "更新说明"
        })
        assertEquals("0.3.1", update.versionName)
        assertEquals("更新说明", update.releaseNotes)
        assertEquals("LiteSail-v0.3.1.apk", update.fileName)
        assertEquals(
            "https://gh-proxy.org/https://github.com/DvShu/LiteSail/releases/download/v0.3.1/LiteSail-v0.3.1.apk",
            update.downloadUrl
        )
    }

    @Test
    fun unsupportedTagDoesNotBecomeAnApkUrl() {
        assertNull(AppUpdate.fromTag("nightly", "0.3.0"))
        assertNull(AppUpdate.fromTag("v0.3.1/other", "0.3.0"))
    }
}
