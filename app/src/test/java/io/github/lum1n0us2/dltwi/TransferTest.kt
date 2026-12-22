package io.github.lum1n0us2.dltwi

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

class TransferTest {
    private val vx = """{"tweetID":"123","user_screen_name":"bird","media_extended":[
        {"type":"video","url":"https://video.twimg.com/a.mp4","duration_millis":2000},
        {"type":"image","url":"https://pbs.twimg.com/media/a?format=png&name=large"},
        {"type":"gif","url":"https://video.twimg.com/b.mp4?tag=1"}
    ]}"""
    private val fx = """{"tweet":{"id":"123","author":{"screen_name":"bird"},"media":{"all":[
        {"type":"video","duration":1.5,"variants":[
            {"url":"https://video.twimg.com/200x120/a.mp4","bitrate":100},
            {"url":"https://video.twimg.com/b.m3u8","bitrate":500},
            {"url":"https://example.com/forged.mp4","bitrate":900},
            {"url":"https://video.twimg.com/400x240/c.mp4","bitrate":200}
        ]},
        {"type":"photo","url":"https://pbs.twimg.com/media/a.jpg"}
    ]}}}"""

    @Test fun readsOnlyPostId() {
        assertEquals("https://x.com/alice/status/123",
            Links.canonical("본문 https://mobile.twitter.com/alice/status/123/photo/1?s=20"))
        assertEquals("https://x.com/i/status/42", Links.canonical("https://x.com/i/web/status/42"))
        for (value in listOf("공유 https://x.com/name/status/123?s=2", "https://mobile.twitter.com/name/status/123/video/2",
            "x.com/i/web/status/123", "https://twitter.com/i/status/123", "(https://X.com/name/status/123)")) {
            assertEquals(value, "123", Links.id(value))
        }
        for (bad in listOf("https://notx.com/user/status/123", "https://x.com/name", "https://x.com/i/status/123xyz",
            "https://x.com@host/a/status/123", "https://foo.io/?x=x.com/i/status/123")) assertNull(Links.id(bad))
    }

    @Test fun restrictsDownloadHosts() {
        for (bad in listOf("http://video.twimg.com/a", "https://video.twimg.com:8080/a",
            "https://video.twimg.com@outside.org/a", "https://video.twimg.com.evil.org/a",
            "https://video.twimg.com\\@outside.org/a", "file:///a")) assertFalse(Links.allowed(bad, "video.twimg.com"))
    }

    @Test fun selectsBestMp4AndOriginalPhoto() {
        val post = Metadata.parse("123", fx)
        assertEquals(listOf(200L, 100L), post.items.first().formats.map { it.bitrate })
        assertEquals("400 × 240", post.items.first().formats.first().resolution)
        assertEquals("https://pbs.twimg.com/media/a.jpg?name=orig", post.items.last().formats.single().url)
    }

    @Test fun invalidResponseFallsBackWithoutSharingText() {
        val urls = mutableListOf<String>()
        val post = Lookup.resolve("123") {
            urls += it
            if (urls.size == 1) "<html>error</html>" else vx
        }
        assertEquals(listOf("https://api.fxtwitter.com/status/123", "https://api.vxtwitter.com/Twitter/status/123"), urls)
        assertEquals(listOf(false, true, false), post.items.map { it.isPhoto })
        assertEquals(2, post.items.first().durationSeconds)
        assertEquals("https://pbs.twimg.com/media/a?format=png&name=orig", post.items[1].formats.first().url)
    }

    @Test fun rejectsMismatchedPost() {
        assertThrows(LookupFailure::class.java) { Lookup.resolve("124") { vx } }
    }

    @Test fun onlyAnExactPublicEmbedAllowsExternalRequests() {
        for (body in listOf("{}", "<html>Sign in</html>",
            """{"type":"rich","url":"https://x.com/b/status/124"}""",
            """{"type":"rich","url":"https://x.com.invalid/b/status/123"}""",
            """{"type":"rich","url":"https://x.com/i/flow/login"}""")) {
            val calls = mutableListOf<String>()
            assertNull(Lookup.publicPost("123") { calls += it; body })
            assertEquals(listOf("https://publish.x.com/oembed?url=https%3A%2F%2Ftwitter.com%2Fi%2Fstatus%2F123"), calls)
        }
        val urls = mutableListOf<String>()
        val result = Lookup.publicPost("123") {
            urls += it
            if (urls.size == 1) """{"type":"rich","url":"https://x.com/bird/status/123"}""" else fx
        }
        assertEquals(listOf(false, true), result!!.items.map { it.isPhoto })
        assertEquals(2, urls.size)
        assertEquals("https://api.fxtwitter.com/status/123", urls.last())
    }

    @Test fun reportsUnavailableAndEmptyPosts() {
        assertThrows(LookupFailure::class.java) { Lookup.resolve("123") { throw IOException() } }
        val e = assertThrows(LookupFailure::class.java) {
            Lookup.resolve("123") { """{"tweetID":"123","media_extended":[]}""" }
        }
        assertTrue(e.message!!.contains("MP4"))
    }

    @Test fun rejectsPartialOrMislabeledContent() {
        val bytes = "not a real file".toByteArray()
        assertThrows(IOException::class.java) { FileType.inspect(bytes.inputStream(), false) }
        assertThrows(IOException::class.java) { FileType.inspect(bytes.inputStream(), true) }
        assertThrows(IOException::class.java) {
            copyMedia(bytes.inputStream(), ByteArrayOutputStream(), 99, { false }) {}
        }
        assertEquals(FileType.JPG, FileType.inspect(
            byteArrayOf(-1, -40, -1).plus(ByteArray(9)).inputStream(), true))
    }

    @Test fun cancelsBetweenChunks() {
        val out = ByteArrayOutputStream()
        assertThrows(CancellationException::class.java) {
            copyMedia(ByteArray(131072).inputStream(), out, -1, { out.size() > 0 }) {}
        }
        assertEquals(65536, out.size())
    }

    @Test fun streamingReportsExactByteCount() {
        val data = ByteArray(184397) { it.toByte() }
        val out = ByteArrayOutputStream()
        var reported = 0L
        copyMedia(data.inputStream(), out, -1, { false }) { reported = it }
        assertArrayEquals(data, out.toByteArray())
        assertEquals(data.size.toLong(), reported)
    }

    @Test fun optionalPublicPostSmokeTest() {
        val destination = System.getProperty("dltwi.smoke") ?: return
        File(destination).parentFile?.mkdirs()
        val post = requireNotNull(Lookup.publicPost("1349794411333394432"))
        val video = post.items.first { !it.isPhoto }
        Network.download(video.formats.first(), false) { type, stream, size ->
            assertEquals(FileType.MP4, type)
            val written = File(destination).outputStream().use { copyMedia(stream, it, size, { false }) {} }
            assertTrue(written > 100000L)
        }
    }
}
