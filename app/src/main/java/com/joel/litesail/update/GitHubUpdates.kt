package com.joel.litesail.update

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val REPOSITORY = "DvShu/LiteSail"
private const val REPOSITORY_API_URL = "https://api.github.com/repos/$REPOSITORY"
private const val RELEASE_DOWNLOADS = "https://github.com/$REPOSITORY/releases/download/"
private const val PROXY_URL = "https://gh-proxy.org/"
private const val REQUEST_TIMEOUT_MS = 4_000
private val versionNamePattern = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")
private val releaseTag = Regex("v${versionNamePattern.pattern}")
private val legacyDownloadTitle = Regex("""LiteSail-(${releaseTag.pattern})(?: \([1-9][0-9]*\))?\.apk""")

private fun apkFileName(tag: String) = "LiteSail-$tag.apk"

private fun compareVersions(first: String, second: String): Int {
    val firstParts = first.split('.')
    val secondParts = second.split('.')
    for (index in firstParts.indices) {
        val comparison = firstParts[index].toBigInteger().compareTo(secondParts[index].toBigInteger())
        if (comparison != 0) return comparison
    }
    return 0
}

internal class AppUpdate private constructor(val tag: String, val releaseNotes: String?) {
    val versionName = tag.removePrefix("v")
    val fileName = apkFileName(tag)
    val downloadUrl = "$PROXY_URL$RELEASE_DOWNLOADS$tag/$fileName"

    companion object {
        fun trackedTag(savedTag: String?, source: String?, title: String?): String? =
            savedTag?.takeIf(releaseTag::matches) ?: tagFromDownloadUrl(source)
                ?: title?.let { legacyDownloadTitle.matchEntire(it)?.groupValues?.get(1) }

        fun tagFromDownloadUrl(url: String?): String? {
            val source = url?.removePrefix(PROXY_URL) ?: return null
            val tag = source.removePrefix(RELEASE_DOWNLOADS).substringBefore('/')
            return tag.takeIf { releaseTag.matches(it) && source == "$RELEASE_DOWNLOADS$it/${apkFileName(it)}" }
        }

        fun fromTag(
            tag: String,
            currentVersion: String,
            loadReleaseNotes: (String) -> String? = { null }
        ): AppUpdate? {
            val installedVersion = currentVersion.removePrefix("v")
            if (!releaseTag.matches(tag) || !versionNamePattern.matches(installedVersion)) return null
            if (compareVersions(tag.removePrefix("v"), installedVersion) <= 0) return null
            return AppUpdate(tag, loadReleaseNotes(tag))
        }
    }
}

internal object GitHubUpdates {
    sealed interface Result {
        data class Available(val update: AppUpdate) : Result
        data object UpToDate : Result
        data object Unavailable : Result
    }

    fun check(currentVersion: String): Result {
        val release = fetchJson("$REPOSITORY_API_URL/releases/latest", ::JSONObject) ?: return Result.Unavailable
        val assets = release.optJSONArray("assets")
        val uploadedAssets = buildSet {
            if (assets != null) {
                for (index in 0 until assets.length()) {
                    val asset = assets.optJSONObject(index) ?: continue
                    if (asset.optString("state") == "uploaded") add(asset.optString("name"))
                }
            }
        }
        return evaluateRelease(
            tag = release.optString("tag_name"),
            currentVersion = currentVersion,
            published = !release.optBoolean("draft", true) && !release.optBoolean("prerelease", true) &&
                (release.opt("published_at") as? String)?.isNotBlank() == true,
            uploadedAssets = uploadedAssets,
            releaseNotes = (release.opt("body") as? String)?.trim()?.takeIf(String::isNotEmpty)
        )
    }

    fun evaluateRelease(
        tag: String, currentVersion: String, published: Boolean, uploadedAssets: Set<String>, releaseNotes: String?
    ): Result {
        if (!published || !releaseTag.matches(tag) || apkFileName(tag) !in uploadedAssets) return Result.Unavailable
        val update = AppUpdate.fromTag(tag, currentVersion) { releaseNotes }
        return if (update == null) Result.UpToDate else Result.Available(update)
    }

    private fun <T> fetchJson(url: String, parse: (String) -> T): T? =
        fetchJsonResponse(url, parse) ?: fetchJsonResponse(PROXY_URL + url, parse)

    private fun <T> fetchJsonResponse(url: String, parse: (String) -> T): T? {
        val connection = URL(url).openConnection() as HttpsURLConnection
        return try {
            connection.connectTimeout = REQUEST_TIMEOUT_MS
            connection.readTimeout = REQUEST_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "LiteSail")
            if (connection.responseCode != HttpsURLConnection.HTTP_OK) return null
            connection.inputStream.bufferedReader().use { parse(it.readText()) }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
