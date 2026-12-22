package io.github.lum1n0us2.dltwi

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException

class XPageTest {
    private val cdn = "https://video.twimg.com/ext_tw_video/123/pu"
    private val master = "$cdn/pl/abc.m3u8?tag=12"
    private val page = """{"page":"https://x.com/alice/status/42","author":"alice","media":[
        {"type":"photo","url":"https://pbs.twimg.com/media/test?format=jpg&name=small"},
        {"type":"video","thumbnail_url":"https://pbs.twimg.com/ext_tw_video_thumb/123/pu/img/thumb.jpg"}]}"""

    @Test fun acceptsOnlyTheSelectedStatusAndItsVisibleMedia() {
        val direct = "$cdn/vid/640x360/clip.mp4?tag=1"
        val json = XPage.attach("42", JSONObject(page), listOf(
            direct.replace("123", "456"), direct.replace("twimg.com", "example.org"),
            "$cdn/vid/0/0/640x360/init.mp4", "$cdn/pl/640x360/sub.m3u8", direct))
        val post = XPage.resolve("42", json) { error("No external lookup") }
        assertEquals(2, post.items.size)
        assertEquals("alice", post.author)
        assertTrue(post.items[0].formats.single().url.endsWith("name=orig"))
        assertEquals(direct, post.items[1].formats.single().url)
        assertThrows(IllegalArgumentException::class.java) { XPage.resolve("43", json) }
        for (url in listOf("https://x.com@other.com/a/status/42", "https://x.com.evil/a/status/42",
            "http://x.com/a/status/42", "javascript:alert(1)", "file:///status/42", "intent://x.com")) {
            assertFalse(XPage.navigable(url))
        }
        assertFalse(XPage.matches("https://x.com/i/flow/login", "42"))
        assertTrue(XPage.matches("https://x.com/i/status/42?test=1", "42"))
    }

    @Test fun matchesOnlyTheRightPlaylistAndRejectsForeignAudio() {
        val json = XPage.attach("42", JSONObject(page), listOf(master))
        val playlist = """#EXTM3U
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",URI="sound.m3u8"
#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=720x900,AUDIO="a"
720x900/clip.m3u8"""
        val post = XPage.resolve("42", json) {
            assertEquals(master, it)
            playlist
        }
        val format = post.items.last().formats.single()
        assertEquals("$cdn/pl/sound.m3u8", format.audio)
        assertEquals("$cdn/pl/720x900/clip.m3u8", format.url)
        for (url in listOf("https://example.com/file", master.replace("123","124"), "file:///file")) {
            assertThrows(IllegalArgumentException::class.java) {
                Hls.formats(master) { playlist.replace("sound.m3u8", url) }
            }
        }
    }

    @Test fun refusesEncryptedOrLiveStreamsAndSupportsCancellation() {
        val format = Format(master, "", hls = true)
        val vod = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:3.00,\n1.m4s\n#EXT-X-ENDLIST"
        for (bad in listOf(vod.substringBefore("#EXT-X-ENDLIST"),
            vod.replace("#EXTINF", "#EXT-X-KEY:METHOD=AES-128\n#EXTINF"),
            vod.replace("1.m4s", "https://unrelated.example/1.m4s"))) {
            assertThrows(IllegalArgumentException::class.java) {
                Hls.write(format, ByteArrayOutputStream(), { false }, { _, _ -> }, { bad }, { error("segment") })
            }
        }
        assertThrows(CancellationException::class.java) {
            Hls.write(format, ByteArrayOutputStream(), { true }, { _, _ -> }, { error("fetch") })
        }
        assertThrows(IllegalArgumentException::class.java) { FragmentedMp4.number(ByteArray(32), 1, 1) }
    }

    @Test fun muxPublicSampleWhenProvided() {
        val dir = System.getProperty("dltwi.hls")?.let(::File) ?: return
        val root = master.replace("123", "1577855447914409984")
        val option = Hls.formats(root) { File(dir, "master").readText() }.first()
        val media = mutableMapOf<String, File>()
        for (name in listOf("audio","video")) {
            val list = File(dir, name).readText()
            Regex("/ext_tw_video/[^\"\\n]+").findAll(list).forEachIndexed { i, m ->
                media["https://video.twimg.com" + m.value] = File(dir, name + i)
            }
        }
        val out = File(dir, "joined.mp4")
        val size = out.outputStream().use { stream ->
            Hls.write(option, stream, { false }, { _, _ -> },
                { File(dir, if (it == option.audio) "audio" else "video").readText() },
                { media.getValue(it).readBytes() })
        }
        assertTrue(size > 500000)
        assertEquals(size, out.length())
    }
}
