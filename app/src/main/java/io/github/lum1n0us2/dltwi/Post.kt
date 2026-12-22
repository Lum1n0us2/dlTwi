package io.github.lum1n0us2.dltwi

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

object Links {
    private val status = Regex(
        """(?i)(?:^|[\s(<\["'‘“])(?:https?://)?(?:(?:www|mobile|m)\.)?(?:x|twitter)\.com/([a-z0-9_]{1,15}|i/web)/status(?:es)?/([1-9]\d{0,19})(?=$|[/?#\s.,!;:)\]>"'’”])"""
    )

    fun id(text: String): String? = status.find(text.take(8192))?.groupValues?.get(2)

    fun canonical(text: String): String? {
        val match = status.find(text.take(8192)) ?: return null
        val account = match.groupValues[1].substringBefore('/')
        return "https://x.com/$account/status/${match.groupValues[2]}"
    }

    fun allowed(url: String, host: String): Boolean {
        if (url.length !in 1..4096 || !url.startsWith("https://$host/")) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.rawAuthority == host && uri.fragment == null && uri.path.length > 1
    }
}

data class Format(val url: String, val resolution: String, val bitrate: Long = 0,
                  val audio: String? = null, val hls: Boolean = false)
data class Item(
    val number: Int,
    val isPhoto: Boolean,
    val preview: String?,
    val formats: List<Format>,
    val durationSeconds: Int
)

data class Post(val id: String, val author: String, val items: List<Item>)

private fun JSONArray?.objects(): List<JSONObject> =
    (0 until (this?.length() ?: 0).coerceAtMost(32)).mapNotNull { this?.optJSONObject(it) }

object Metadata {
    private val dimensions = Regex("""/(\d{2,5})x(\d{2,5})/""")
    private val handle = Regex("""[a-zA-Z0-9_]{1,15}""")

    fun parse(id: String, json: String): Post {
        val root = JSONObject(json)
        val tweet = root.optJSONObject("tweet")
        val returnedId = tweet?.optString("id") ?: root.optString("tweetID")
        require(returnedId == id)
        val author = tweet?.optJSONObject("author")?.optString("screen_name")
            ?: root.optString("user_screen_name")
        val media = if (tweet != null) tweet.optJSONObject("media")?.optJSONArray("all")
            else root.optJSONArray("media_extended")
        val items = media.objects().take(4).mapIndexedNotNull { i, entry -> item(i + 1, entry) }
        return Post(id, author.takeIf(handle::matches).orEmpty(), items)
    }

    internal fun item(number: Int, entry: JSONObject): Item? {
        val type = entry.optString("type")
        val photo = type in listOf("photo", "image")
        if (!photo && type !in listOf("video", "gif", "animated_gif")) return null
        val size = entry.optJSONObject("size") ?: entry
        val width = size.optInt("width")
        val height = size.optInt("height")
        val resolution = if (width > 0 && height > 0) "$width × $height" else ""
        val url = entry.optString("url")
        val thumb = entry.optString("thumbnail_url").takeIf { Links.allowed(it, "pbs.twimg.com") }
        if (photo) {
            if (!Links.allowed(url, "pbs.twimg.com") || !url.startsWith("https://pbs.twimg.com/media/")) return null
            val original = url.replace(Regex("([?&])name=[^&]+"), "$1name=orig").let {
                if ("name=orig" in it) it else it + if ('?' in it) "&name=orig" else "?name=orig"
            }
            val small = original.replace("name=orig", "name=small")
            return Item(number, true, small, listOf(Format(original, resolution)), 0)
        }
        val variants = entry.optJSONArray("variants").objects() + entry.optJSONArray("formats").objects()
        val mp4s = variants.mapNotNull { variant ->
            val link = variant.optString("url")
            if (!mp4(link)) return@mapNotNull null
            Format(link, dimensions.find(link)?.groupValues?.drop(1)?.joinToString(" × ").orEmpty(),
                variant.optLong("bitrate"))
        }.sortedByDescending { it.bitrate }.distinctBy { it.url.substringBefore('?') }.toMutableList()
        if (mp4(url) && mp4s.none { it.url.substringBefore('?') == url.substringBefore('?') }) {
            mp4s.add(0, Format(url, resolution))
        }
        if (mp4s.isEmpty()) return null
        val seconds = entry.optInt("duration", entry.optInt("duration_millis") / 1000)
        return Item(number, false, thumb, mp4s, seconds.coerceIn(0, 86400))
    }

    private fun mp4(link: String) = Links.allowed(link, "video.twimg.com") &&
        link.substringBefore('?').endsWith(".mp4", true)
}
