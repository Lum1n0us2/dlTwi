package io.github.lum1n0us2.dltwi

import java.io.OutputStream
import java.net.URI
import java.util.concurrent.CancellationException
import kotlin.math.abs

/** Clear, finite fragmented MP4 renditions from the video selected on X. */
object Hls {
    private val attribute = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]+)""")
    private fun attributes(line: String) = attribute.findAll(line.substringAfter(':')).associate {
        it.groupValues[1] to it.groupValues[2].trim('"')
    }

    private fun playlist(url: String, fetch: (String) -> String): List<String> {
        require(Links.allowed(url, "video.twimg.com") && URI(url).path.endsWith(".m3u8"))
        val lines = fetch(url).lineSequence().map { it.trim() }.filter { it.isNotBlank() }.take(20001).toList()
        require(lines.size < 20001 && lines.firstOrNull() == "#EXTM3U")
        require(lines.none { line -> listOf("#EXT-X-KEY", "#EXT-X-SESSION-KEY", "#EXT-X-BYTERANGE",
            "#EXT-X-DISCONTINUITY", "#EXT-X-GAP", "#EXT-X-I-FRAMES-ONLY").any { line.startsWith(it) } })
        return lines
    }

    private fun child(base: String, relative: String): String {
        val url = URI(base).resolve(relative).toString()
        require(Links.allowed(url, "video.twimg.com") && XPage.key(base) != null && XPage.key(base) == XPage.key(url))
        return url
    }

    fun formats(url: String, fetch: (String) -> String): List<Format> {
        val master = playlist(url, fetch)
        val audio = master.filter { it.startsWith("#EXT-X-MEDIA:") }.map(::attributes)
            .filter { it["TYPE"] == "AUDIO" && it["URI"] != null }
            .associate { it.getValue("GROUP-ID") to child(url, it.getValue("URI")) }
        return master.mapIndexedNotNull { index, line ->
            if (!line.startsWith("#EXT-X-STREAM-INF:")) return@mapIndexedNotNull null
            val tags = attributes(line)
            val size = tags["RESOLUTION"]?.takeIf { it.matches(Regex("""\d{2,5}x\d{2,5}""")) }
                ?: return@mapIndexedNotNull null
            val sound = tags["AUDIO"]?.let { audio[it] ?: return@mapIndexedNotNull null }
            if (sound == null && tags["CODECS"].orEmpty().contains("mp4a")) return@mapIndexedNotNull null
            Format(child(url, master[index + 1]), size.replace("x", " × "),
                tags["BANDWIDTH"]?.toLongOrNull() ?: 0, sound, true)
        }.sortedByDescending { it.bitrate }.distinctBy { it.resolution }.take(12)
    }

    private data class Part(val url: String, val at: Double, val track: Int)
    private data class Track(val init: String, val parts: List<Part>, val duration: Double)

    private fun track(url: String, index: Int, fetch: (String) -> String): Track {
        val lines = playlist(url, fetch)
        require(lines.last() == "#EXT-X-ENDLIST")
        val map = attributes(lines.single { it.startsWith("#EXT-X-MAP:") })
        require("BYTERANGE" !in map)
        val init = child(url, map.getValue("URI"))
        val parts = mutableListOf<Part>()
        var time = 0.0
        for ((i, line) in lines.withIndex()) {
            if (line.startsWith("#")) continue
            val info = lines[i-1]
            require(info.startsWith("#EXTINF:"))
            val seconds = info.substringAfter(':').substringBefore(',').toDouble()
            require(seconds > 0 && seconds <= 60 && time < 28800)
            parts.add(Part(child(url, line), time, index))
            time += seconds
        }
        require(parts.isNotEmpty() && parts.size == lines.count { it.startsWith("#EXTINF:") })
        return Track(init, parts, time)
    }

    fun write(format: Format, output: OutputStream, cancelled: () -> Boolean,
              progress: (Int, Int) -> Unit, fetch: (String) -> String = Network::metadata,
              segment: (String) -> ByteArray = { Network.segment(it, cancelled) }): Long {
        require(format.hls)
        fun checkActive() { if (cancelled()) throw CancellationException() }
        checkActive()
        val video = track(format.url, 1, fetch)
        val audio = format.audio?.let {
            require(XPage.key(format.url) == XPage.key(it))
            track(it, 2, fetch).also { sound -> require(abs(sound.duration - video.duration) < 1.0) }
        }
        val parts = (video.parts + audio?.parts.orEmpty()).sortedBy { it.at }
        checkActive()
        val header = FragmentedMp4.header(segment(video.init), audio?.let { segment(it.init) })
        output.write(header)
        var length = header.size.toLong()
        for ((i, part) in parts.withIndex()) {
            checkActive()
            val data = segment(part.url)
            FragmentedMp4.number(data, part.track, i + 1)
            output.write(data)
            length += data.size
            progress(i + 1, parts.size)
        }
        return length
    }
}
