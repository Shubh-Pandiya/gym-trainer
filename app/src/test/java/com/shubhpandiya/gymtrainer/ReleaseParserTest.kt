package com.shubhpandiya.gymtrainer

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReleaseParserTest {
    private val repo = "owner/gym-trainer"
    private val hash = "a".repeat(64)
    private val url = "https://github.com/$repo/releases/download/v1.2.0-build.7/gym-trainer-7.apk"

    private fun asset(name: String = "gym-trainer-7.apk", size: Long = 1234, digest: String = "sha256:$hash",
        download: String = url) = JSONObject().put("name", name).put("size", size).put("digest", digest)
        .put("browser_download_url", download)

    private fun release(tag: String = "v1.2.0-build.7", draft: Boolean = false, prerelease: Boolean = false,
        vararg assets: JSONObject = arrayOf(asset())) = JSONObject().put("tag_name", tag).put("draft", draft)
        .put("prerelease", prerelease).put("assets", JSONArray(assets.toList()))

    private fun parse(response: JSONObject, installed: Int = 6) = parseRelease(response, repo, installed, 10_000)

    @Test fun stableNewerReleaseYieldsTheVerifiedAsset() {
        assertEquals(Release("1.2.0", 7, url, 1234, hash),
            parse(release(assets = arrayOf(asset(name = "notes.txt"), asset()))))
    }

    @Test fun sameOrOlderBuildIsNotAnUpdate() {
        assertNull(parse(release(), installed = 7))
        assertNull(parse(release(), installed = 8))
    }

    @Test fun unstableOrUnsupportedReleasesAreRejected() {
        for (response in listOf(release(draft = true), release(prerelease = true), release(tag = "v1.2.0"),
            release(tag = "1.2.0-build.7")))
            assertThrows(IllegalStateException::class.java) { parse(response) }
    }

    @Test fun assetMustBeUniqueBoundedHashedAndFromTheConfiguredFeed() {
        val bad = listOf(
            release(assets = arrayOf()),
            release(assets = arrayOf(asset(), asset())),
            release(assets = arrayOf(asset(size = 0))),
            release(assets = arrayOf(asset(size = 10_001))),
            release(assets = arrayOf(asset(digest = ""))),
            release(assets = arrayOf(asset(digest = "sha256:" + "A".repeat(64)))),
            release(assets = arrayOf(asset(download = url.replace(repo, "evil/gym-trainer")))),
            release(assets = arrayOf(asset(download = url.replace("https:", "http:"))))
        )
        for (response in bad) assertThrows(IllegalStateException::class.java) { parse(response) }
    }
}
