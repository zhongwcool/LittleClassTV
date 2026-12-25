package net.littleclass.tv

import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    @Test fun selectApkAssetMatchesPrefixAndSuffixIgnoringCase() {
        val assets = listOf(
            GitHubAsset("notes.txt", "https://example/notes.txt"),
            GitHubAsset("LittleClassTV-v2.0.1.aab", "https://example/aab"),
            GitHubAsset("littleclass-tv-v2.0.1.APK", "https://example/other"),
            GitHubAsset("LittleClassTV-v2.0.1.apk", "https://example/apk"),
        )
        assertEquals("LittleClassTV-v2.0.1.apk", selectApkAsset(assets, "LittleClassTV-")?.name)
    }

    @Test fun selectApkAssetReturnsNullWhenNothingMatches() {
        val assets = listOf(GitHubAsset("LittleClassTV-v2.0.1.aab", "https://example/aab"))
        assertNull(selectApkAsset(assets, "LittleClassTV-"))
    }

    @Test fun isNewerReleaseAcceptsTagWithOrWithoutV() {
        assertTrue(isNewerRelease("v2.0.1", "2.0.0"))
        assertTrue(isNewerRelease("2.0.1", "v2.0.0"))
    }

    @Test fun isNewerReleaseIsFalseWhenLocalIsEqualOrNewer() {
        assertFalse(isNewerRelease("v2.0.0", "2.0.0"))
        assertFalse(isNewerRelease("v2.0.0", "2.1.0"))
    }

    @Test fun isNewerReleaseIsFalseWhenVersionCannotBeParsed() {
        assertFalse(isNewerRelease("latest", "2.0.0"))
        assertFalse(isNewerRelease("v2.0.1", "beta"))
    }

    @Test fun parseReleaseNotesFormatsHeadingsAndBullets() {
        val notes = """
            ## 新功能

            - 启动时检查 GitHub 版本并提示更新。
            - 下载完成后打开系统安装界面。
        """.trimIndent()
        assertEquals(
            listOf("新功能", "启动时检查 GitHub 版本并提示更新。", "下载完成后打开系统安装界面。"),
            parseReleaseNotes(notes).map { it.text },
        )
    }
}
