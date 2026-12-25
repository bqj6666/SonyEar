package io.github.bqj6666.sonyear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun parseStableTagParsesValidAndRejectsNonStable() {
        assertEquals(330 to "3.2.10", UpdateChecker.parseStableTag("330-3.2.10"))
        assertEquals(1 to "1.0.0", UpdateChecker.parseStableTag(" 1-1.0.0 "))
        assertNull(UpdateChecker.parseStableTag("ci-199"))
        assertNull(UpdateChecker.parseStableTag("12-"))
        assertNull(UpdateChecker.parseStableTag(""))
        assertNull(UpdateChecker.parseStableTag(null))
    }

    @Test
    fun extractCommitHandlesPlainAndEscapedHtml() {
        assertEquals("a1b2c3d", UpdateChecker.extractCommit("提交：<code>A1B2C3D</code>"))
        assertEquals(
            "deadbeef1234",
            UpdateChecker.extractCommit("commit: &lt;code&gt;deadbeef1234&lt;/code&gt;"),
        )
        val fullSha = "0123456789abcdef0123456789abcdef01234567"
        assertEquals(fullSha, UpdateChecker.extractCommit("Build notes $fullSha"))
        assertNull(UpdateChecker.extractCommit("No sha here"))
        assertNull(UpdateChecker.extractCommit(null))
    }

    @Test
    fun isCommitNewerIsConservativeAndMatchesPrefixes() {
        assertFalse(UpdateChecker.isCommitNewer(null, "abcdef1"))
        assertFalse(UpdateChecker.isCommitNewer("abcdef1", null))
        assertFalse(UpdateChecker.isCommitNewer("abcdef1", "ABCDEF1"))
        assertFalse(UpdateChecker.isCommitNewer("abcdef1234567", "abcdef1"))
        assertFalse(UpdateChecker.isCommitNewer("abcdef1", "abcdef1234567"))
        assertTrue(UpdateChecker.isCommitNewer("1234567", "abcdef1"))
    }

    @Test
    fun parseLatestJsonParsesValidRelease() {
        val r = UpdateChecker.parseLatestJson("""{"tag_name":"10-1.0.0","body":"notes"}""")
        assertEquals(UpdateChecker.RemoteRelease("10-1.0.0", "notes"), r)
        assertNull(UpdateChecker.parseLatestJson("""{"tag_name":""}"""))
        assertNull(UpdateChecker.parseLatestJson("not-json"))
        assertNull(UpdateChecker.parseLatestJson(null))
    }

    @Test
    fun parseListJsonSkipsDraftsAndFiltersByChannel() {
        val json = """
            [
              {"tag_name":"99-draft","draft":true,"prerelease":true,"body":""},
              {"tag_name":"ci-42","draft":false,"prerelease":true,"body":"commit: abc1234"},
              {"tag_name":"10-1.0.0","draft":false,"prerelease":false,"body":"stable"}
            ]
        """.trimIndent()
        assertEquals(
            UpdateChecker.RemoteRelease("ci-42", "commit: abc1234"),
            UpdateChecker.parseListJson(json, prerelease = true),
        )
        assertEquals(
            UpdateChecker.RemoteRelease("10-1.0.0", "stable"),
            UpdateChecker.parseListJson(json, prerelease = false),
        )
    }

    @Test
    fun parseAtomSelectsMatchingChannel() {
        val xml = """
            <feed>
              <entry>
                <id>tag:github.com,2008:Repository/12345/ci-9</id>
                <content type="html">&lt;p&gt;commit: abcdef1&lt;/p&gt;</content>
              </entry>
              <entry>
                <id>tag:github.com,2008:Repository/12345/10-1.0.0</id>
                <content type="html">&lt;h2&gt;Updates&lt;/h2&gt;&lt;ul&gt;&lt;li&gt;Fix bug&lt;/li&gt;&lt;/ul&gt;</content>
              </entry>
            </feed>
        """.trimIndent()
        val pre = UpdateChecker.parseAtom(xml, prerelease = true)
        assertEquals("ci-9", pre?.tag)
        assertEquals("commit: abcdef1", pre?.body)

        val stable = UpdateChecker.parseAtom(xml, prerelease = false)
        assertEquals("10-1.0.0", stable?.tag)
        assertTrue(stable?.body?.contains("## Updates") == true)
        assertTrue(stable?.body?.contains("- Fix bug") == true)
    }

    @Test
    fun downloadUrlEncodesTagSegment() {
        assertEquals(
            "https://github.com/bqj6666/SonyEar/releases/download/10-1.0.0%20beta/app-release.apk",
            UpdateChecker.downloadUrl("10-1.0.0 beta"),
        )
    }
}
