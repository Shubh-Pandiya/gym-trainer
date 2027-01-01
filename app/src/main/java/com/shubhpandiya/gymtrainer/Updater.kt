package com.shubhpandiya.gymtrainer

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

data class Release(val name: String, val code: Int, val url: String, val size: Long, val hash: String)

internal fun parseRelease(response: JSONObject, repo: String, installedCode: Int, maxApk: Long): Release? {
    check(!response.getBoolean("draft") && !response.getBoolean("prerelease")) { "The feed did not return a stable release." }
    val tagName = response.getString("tag_name")
    val tag = UpdateTag.parse(tagName) ?: error("The published release uses an unsupported version tag.")
    if (!tag.isNewerThan(installedCode)) return null
    val assets = response.getJSONArray("assets")
    val asset = (0 until assets.length()).map(assets::getJSONObject).singleOrNull { it.getString("name") == tag.assetName }
        ?: error("The latest release does not include its expected APK.")
    val size = asset.getLong("size")
    check(size in 1..maxApk) { "The APK size is outside the permitted range." }
    val digest = asset.optString("digest")
    check(digest.matches(Regex("sha256:[0-9a-f]{64}"))) { "GitHub did not provide a valid SHA-256 digest for the APK." }
    val expectedUrl = "https://github.com/$repo/releases/download/$tagName/${tag.assetName}"
    check(asset.getString("browser_download_url") == expectedUrl) { "The APK URL does not match the configured feed." }
    return Release(tag.name, tag.code, expectedUrl, size, digest.removePrefix("sha256:"))
}

class Updater(private val context: Context) {
    private val repo = BuildConfig.UPDATE_REPO
    private val maxApk = 100L * 1024 * 1024

    fun check(): Release? {
        check(repo.isNotEmpty()) { "No public release feed is configured." }
        val bytes = request(URL("https://api.github.com/repos/$repo/releases/latest"), false) { conn ->
            conn.inputStream.use {
                val bytes = java.io.ByteArrayOutputStream()
                copyBounded(it, bytes, 1024 * 1024)
                bytes.toByteArray()
            }
        }
        return parseRelease(JSONObject(bytes.toString(Charsets.UTF_8)), repo, BuildConfig.VERSION_CODE, maxApk)
    }

    fun download(release: Release) {
        val temp = File.createTempFile("gym-download-", ".apk", context.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val size = request(URL(release.url), true) { conn ->
                conn.inputStream.use { input ->
                    temp.outputStream().use { output -> copyBounded(input, output, release.size, digest) }
                }
            }
            check(size == release.size && digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == release.hash) {
                "The downloaded APK did not match its published hash and size."
            }
            verify(temp, release)
            check(temp.renameTo(ApkProvider.file(context))) { "Could not save the verified APK for installation." }
        } finally {
            if (temp.exists() && !temp.delete()) android.util.Log.w("GymTrainer", "Could not clean up update staging file")
        }
    }

    private fun verify(apk: File, release: Release) {
        val manager = context.packageManager
        val infoFlag = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val installed = manager.getPackageInfo(context.packageName, infoFlag)
        val incoming = manager.getPackageArchiveInfo(apk.absolutePath, infoFlag) ?: error("Android could not read the APK.")
        fun signers(info: PackageInfo) = info.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        check(incoming.packageName == context.packageName && incoming.longVersionCode == release.code.toLong() &&
            incoming.longVersionCode > installed.longVersionCode && incoming.versionName == release.name) {
            "The APK package or version did not match the release."
        }
        val installedSigners = signers(installed)
        check(installedSigners.isNotEmpty() && signers(incoming) == installedSigners) {
            "The APK was not signed with the same key as this installation."
        }
    }

    private fun <T> request(url: URL, apk: Boolean, read: (HttpsURLConnection) -> T): T {
        var target = url
        repeat(5) {
            val hosts = if (apk) setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
                else setOf("api.github.com")
            check(target.protocol == "https" && target.host in hosts && target.userInfo == null && target.port in listOf(-1, 443)) {
                "GitHub redirected outside the permitted HTTPS hosts."
            }
            val conn = target.openConnection() as HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 15000; conn.readTimeout = 20000
                conn.setRequestProperty("User-Agent", "GymTrainer/${BuildConfig.VERSION_NAME}")
                if (!apk) {
                    conn.setRequestProperty("Accept", "application/vnd.github+json")
                    conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                }
                when (val status = conn.responseCode) {
                    200 -> return read(conn)
                    301, 302, 303, 307, 308 -> target = URL(target, conn.getHeaderField("Location") ?: error("Missing redirect URL."))
                    404 -> throw IOException("Release not found. Private repositories require a signed-in browser.")
                    403, 429 -> throw IOException("GitHub refused or rate-limited the request. Try again later.")
                    else -> throw IOException("GitHub returned HTTP $status.")
                }
            } finally {
                conn.disconnect()
            }
        }
        error("GitHub redirected too many times.")
    }

    private fun copyBounded(input: java.io.InputStream, output: java.io.OutputStream, limit: Long, digest: MessageDigest? = null): Long {
        var size = 0L
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) return size
            size += count
            check(size <= limit) { "The transfer exceeded the permitted size." }
            digest?.update(buffer, 0, count)
            output.write(buffer, 0, count)
        }
    }
}

class ApkProvider : ContentProvider() {
    companion object {
        private const val filename = "verified-update.apk"
        fun file(context: Context) = File(context.cacheDir, filename)
        fun uri(context: Context): Uri = Uri.parse("content://${context.packageName}.updates/$filename")
    }

    override fun onCreate() = true
    private fun checked(uri: Uri): File {
        val ctx = requireNotNull(context)
        if (uri != uri(ctx)) throw FileNotFoundException("No APK at this URI")
        return file(ctx)
    }
    override fun getType(uri: Uri): String { checked(uri); return "application/vnd.android.package-archive" }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("APK is read-only")
        return ParcelFileDescriptor.open(checked(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val apk = checked(uri)
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            addRow(columns.map {
                when (it) { OpenableColumns.DISPLAY_NAME -> filename; OpenableColumns.SIZE -> apk.length(); else -> null }
            })
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = throw UnsupportedOperationException()
}
