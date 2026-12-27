package io.github.lum1n0us2.dltwi

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Only media attached to the selected, rendered post can enter the download queue. */
object XPage {
    private val postPath = Regex("""^/([a-zA-Z0-9_]{1,15}|i/web)/status/([1-9]\d{0,19})(?:/(?:video|photo)/[1-4])?/?$""")
    private val videoPath = Regex("""^/(ext_tw_video|amplify_video)(?:_thumb)?/(\d{1,22})/""")
    private val gifPath = Regex("""^/tweet_video(?:_thumb)?/([A-Za-z0-9_-]{1,100})\.""")
    private val masterPath = Regex("""/(?:pu/)?pl/[^/]+\.m3u8$""")

    fun navigable(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.rawAuthority in setOf("x.com", "twitter.com", "www.x.com", "mobile.x.com")
    }

    fun matches(url: String, id: String): Boolean {
        if (!navigable(url)) return false
        return postPath.matchEntire(URI(url).rawPath)?.groupValues?.get(2) == id
    }

    fun key(url: String): String? {
        if (!Links.allowed(url, "video.twimg.com") && !Links.allowed(url, "pbs.twimg.com")) return null
        val path = URI(url).rawPath
        if (path.contains('%') || path.contains("..")) return null
        val match = videoPath.find(path)
        if (match != null) return match.groupValues[1] + "/" + match.groupValues[2]
        return gifPath.find(path)?.let { "gif/" + it.groupValues[1] }
    }

    fun playable(link: String): Boolean {
        if (!Links.allowed(link, "video.twimg.com")) return false
        val path = URI(link).rawPath
        return masterPath.containsMatchIn(path) || (path.endsWith(".mp4") &&
            !path.contains("/aud/") && !Regex("""/vid/\d+/\d+/""").containsMatchIn(path))
    }

    fun attach(id: String, data: JSONObject, resources: Collection<String>): String {
        require(matches(data.optString("page"), id))
        val media = data.getJSONArray("media")
        require(media.length() in 1..4)
        for (i in 0 until media.length()) {
            val entry = media.getJSONObject(i)
            if (entry.getString("type") != "video") continue
            val poster = entry.optString("thumbnail_url")
            val identity = key(poster)
            val links = mutableSetOf<String>()
            val src = entry.optString("url")
            if (playable(src) && (identity == null || identity == key(src))) links.add(src)
            val streams = entry.remove("streams") as? JSONArray
            if (identity != null && Links.allowed(poster, "pbs.twimg.com")) {
                val extra = (0 until minOf(8, streams?.length() ?: 0)).map { streams!!.optString(it) }
                links.addAll((resources + extra).filter { playable(it) && key(it) == identity }.takeLast(8))
            }
            entry.put("links", JSONArray(links.toList()))
        }
        return data.toString().also { require(it.length < 120000) }
    }

    internal fun identities(media: JSONArray): List<String> = (0 until media.length()).map { index ->
        val item = media.getJSONObject(index)
        if (item.optString("type") == "photo") {
            "photo:" + item.optString("url").substringBefore('?')
        } else {
            val url = item.optJSONArray("links")?.optString(0).orEmpty()
            "video:" + (key(url) ?: url.substringBefore('?'))
        }
    }

    fun resolve(id: String, json: String, fetch: (String) -> String = Network::metadata): Post {
        val data = JSONObject(json)
        require(matches(data.getString("page"), id))
        val author = data.optString("author").takeIf { it.matches(Regex("[a-zA-Z0-9_]{1,15}")) }.orEmpty()
        val items = data.getJSONArray("media")
        require(items.length() in 1..4)
        val results = (0 until items.length()).mapNotNull { index ->
            val raw = items.getJSONObject(index)
            if (raw.optString("type") == "photo") return@mapNotNull Metadata.item(index + 1, raw)
            if (raw.optString("type") != "video") return@mapNotNull null
            val links = raw.getJSONArray("links")
            val preview = raw.optString("thumbnail_url").takeIf { Links.allowed(it, "pbs.twimg.com") }
            val urls = (0 until minOf(links.length(), 9)).map { links.getString(it) }.filter(::playable)
            val direct = JSONArray()
            urls.filter { URI(it).path.endsWith(".mp4") }.forEach { direct.put(JSONObject().put("url", it)) }
            val mp4 = Metadata.item(index + 1, raw.put("url", "").put("variants", direct))
            if (mp4 != null) return@mapNotNull mp4
            val playlist = urls.lastOrNull { URI(it).path.endsWith(".m3u8") } ?: return@mapNotNull null
            val options = runCatching { Hls.formats(playlist, fetch) }.getOrNull().orEmpty()
            if (options.isEmpty()) return@mapNotNull null
            Item(index + 1, false, preview, options, raw.optInt("duration").coerceIn(0, 86400))
        }
        if (results.isEmpty()) throw LookupFailure("저장 가능한 미디어가 없어요. X에서 동영상을 재생한 뒤 다시 찾아보세요.")
        return Post(id, author, results)
    }
}
