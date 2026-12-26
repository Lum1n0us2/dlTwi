package io.github.lum1n0us2.dltwi

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException
import org.json.JSONObject

class LookupFailure(message: String) : IOException(message)

object Lookup {
    // Only a matching anonymous X embed permits sending this id to a public resolver.
    // Never forward pasted text, tracking parameters or any WebView session data.
    fun publicPost(id: String, fetch: (String) -> String = Network::quick): Post? {
        require(id.matches(Regex("[1-9][0-9]{0,19}")))
        val proof = try {
            JSONObject(fetch("https://publish.x.com/oembed?url=https%3A%2F%2Ftwitter.com%2Fi%2Fstatus%2F$id"))
        } catch (_: Exception) {
            return null
        }
        if (proof.optString("type") != "rich" || !XPage.matches(proof.optString("url"), id)) return null
        if (Thread.currentThread().isInterrupted) return null
        return resolve(id, fetch)
    }

    fun resolve(id: String, fetch: (String) -> String = Network::quick): Post {
        require(id.matches(Regex("[1-9][0-9]{0,19}")))
        var empty = false
        for (endpoint in listOf("https://api.fxtwitter.com/status/", "https://api.vxtwitter.com/Twitter/status/")) {
            if (Thread.currentThread().isInterrupted) throw CancellationException()
            val post = try {
                Metadata.parse(id, fetch(endpoint + id))
            } catch (_: Exception) {
                continue
            }
            if (post.items.isNotEmpty()) return post
            empty = true
        }
        throw LookupFailure(if (empty) "저장할 MP4 영상이나 사진이 없어요."
            else "게시물을 불러오지 못했어요. 인터넷 연결과 게시물 공개 여부를 확인해 주세요.")
    }
}

object Network {
    private fun <T> get(link: String, timeout: Int, block: (InputStream, Long) -> T): T {
        val connection = URL(link).openConnection() as HttpURLConnection
        try {
            connection.apply {
                connectTimeout = minOf(timeout, 8000)
                readTimeout = timeout
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "LumiTwiTake/2.0 (Android)")
            }
            if (connection.responseCode != 200) throw IOException("HTTP " + connection.responseCode)
            return connection.inputStream.buffered().use { block(it, connection.contentLengthLong) }
        } finally {
            connection.disconnect()
        }
    }

    private fun bytes(url: String, max: Int, timeout: Int = 14000): ByteArray = get(url, timeout) { source, size ->
        if (size > max) throw IOException("Response too large")
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            if (Thread.currentThread().isInterrupted) throw CancellationException()
            val n = source.read(buffer)
            if (n < 0) break
            if (output.size() + n > max) throw IOException("Response too large")
            output.write(buffer, 0, n)
        }
        output.toByteArray()
    }

    fun metadata(url: String): String = bytes(url, 2 * 1024 * 1024).toString(Charsets.UTF_8)

    fun quick(url: String): String = bytes(url, 2 * 1024 * 1024, 4500).toString(Charsets.UTF_8)

    fun segment(url: String, cancelled: () -> Boolean): ByteArray {
        require(Links.allowed(url, "video.twimg.com"))
        return get(url, 25000) { stream, size ->
            val limit = 16 * 1024 * 1024
            if (size > limit) throw IOException("Segment too large")
            val output = ByteArrayOutputStream()
            copyMedia(stream, output, size, cancelled) {
                if (it > limit) throw IOException("Segment too large")
            }
            output.toByteArray()
        }
    }

    fun thumbnail(url: String): ByteArray {
        require(Links.allowed(url, "pbs.twimg.com"))
        return bytes(url, 4 * 1024 * 1024)
    }

    fun <T> download(
        format: Format,
        photo: Boolean,
        save: (FileType, InputStream, Long) -> T
    ): T {
        require(!format.hls && Links.allowed(format.url, if (photo) "pbs.twimg.com" else "video.twimg.com"))
        return get(format.url, 25000) { stream, size ->
            save(FileType.inspect(stream, photo), stream, size)
        }
    }
}

enum class FileType(val ext: String, val mime: String) {
    MP4("mp4", "video/mp4"), JPG("jpg", "image/jpeg"), PNG("png", "image/png"), WEBP("webp", "image/webp");

    companion object {
        fun inspect(input: InputStream, photo: Boolean): FileType {
            input.mark(16)
            val head = ByteArray(12)
            java.io.DataInputStream(input).readFully(head)
            input.reset()
            val text = head.toString(Charsets.ISO_8859_1)
            return when {
                !photo && text.substring(4, 8) == "ftyp" -> MP4
                photo && text.startsWith("\u00ff\u00d8\u00ff") -> JPG
                photo && text.startsWith("\u0089PNG\r\n\u001a\n") -> PNG
                photo && text.startsWith("RIFF") && text.endsWith("WEBP") -> WEBP
                else -> throw IOException("Unsupported media")
            }
        }
    }
}

fun copyMedia(input: InputStream, out: OutputStream, size: Long, cancelled: () -> Boolean,
              progress: (Long) -> Unit): Long {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        if (cancelled()) throw CancellationException()
        val count = input.read(buffer)
        if (count == -1) break
        out.write(buffer, 0, count)
        total += count
        progress(total)
    }
    if (cancelled()) throw CancellationException()
    if (total < 12 || (size >= 0 && total != size)) throw IOException("Incomplete media")
    return total
}
