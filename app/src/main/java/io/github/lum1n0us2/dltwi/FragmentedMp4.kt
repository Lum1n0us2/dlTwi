package io.github.lum1n0us2.dltwi

import java.nio.ByteBuffer

/** A single initialization section followed by interleaved, self-relative CMAF fragments. */
internal object FragmentedMp4 {
    private class Box(val bytes: ByteArray, val start: Int, val end: Int) {
        val name get() = String(bytes, start + 4, 4, Charsets.US_ASCII)
        fun copy() = bytes.copyOfRange(start, end)
        fun children() = boxes(bytes, start + 8, end)
        fun get(offset: Int): Int {
            require(offset >= 8 && end - start >= offset + 4)
            return ByteBuffer.wrap(bytes).getInt(start + offset)
        }
        fun put(offset: Int, value: Int) {
            require(offset >= 8 && end - start >= offset + 4)
            ByteBuffer.wrap(bytes).putInt(start + offset, value)
        }
    }

    private fun boxes(data: ByteArray, from: Int = 0, end: Int = data.size): List<Box> {
        val result = mutableListOf<Box>()
        var p = from
        val buffer = ByteBuffer.wrap(data)
        while (p < end) {
            require(end - p >= 8 && result.size < 256)
            val n = buffer.getInt(p)
            require(n in 8..(end - p))
            result.add(Box(data, p, p + n))
            p += n
        }
        return result
    }

    private fun List<Box>.one(name: String) = single { it.name == name }
    private fun join(name: String, parts: List<ByteArray>): ByteArray {
        val out = ByteBuffer.allocate(8 + parts.sumOf { it.size })
        out.putInt(out.capacity()).put(name.toByteArray(Charsets.US_ASCII))
        parts.forEach { out.put(it) }
        return out.array()
    }

    private fun inspect(input: ByteArray, index: Int): List<Box> {
        require(input.size <= 1024 * 1024)
        val children = boxes(input).one("moov").children()
        require(children.none { it.name == "pssh" })
        val track = children.one("trak").children()
        val handler = track.one("mdia").children().one("hdlr").get(16)
        require(handler == if (index == 1) 0x76696465 else 0x736f756e) // vide or soun
        val header = track.one("tkhd")
        val version = header.get(8) ushr 24
        require(version in 0..1)
        header.put(if (version == 1) 28 else 20, index)
        children.one("mvex").children().one("trex").put(12, index)
        return children
    }

    fun header(video: ByteArray, audio: ByteArray?): ByteArray {
        val main = inspect(video, 1)
        val sound = audio?.let { inspect(it, 2) }
        val movie = main.one("mvhd")
        movie.put(movie.end - movie.start - 4, if (sound == null) 2 else 3)
        if (sound != null) {
            fun scale(box: Box) = box.get(if (box.get(8) ushr 24 == 1) 28 else 20)
            require(scale(movie) == scale(sound.one("mvhd")))
        }
        val tracks = listOfNotNull(main, sound)
        val extensions = main.one("mvex").children().filter { it.name == "mehd" }.map { it.copy() } +
            tracks.map { it.one("mvex").children().one("trex").copy() }
        val moov = join("moov", listOf(movie.copy()) + tracks.map { it.one("trak").copy() } +
            listOf(join("mvex", extensions)))
        return boxes(video).one("ftyp").copy() + moov
    }

    fun number(fragment: ByteArray, track: Int, sequence: Int) {
        val top = boxes(fragment)
        require(top.all { it.name in listOf("styp", "moof", "mdat", "sidx", "free") })
        val movie = top.one("moof")
        val data = top.one("mdat")
        require(data.start >= movie.end && data.end - data.start > 8)
        val body = movie.children()
        body.one("mfhd").put(12, sequence)
        val entries = body.one("traf").children()
        require(entries.none { it.name in listOf("senc", "saiz", "saio") })
        val header = entries.one("tfhd")
        // No absolute offsets. Keeping moof and mdat intact preserves relative trun offsets.
        require(header.get(8) and 1 == 0)
        require(entries.one("trun").get(12) > 0)
        header.put(12, track)
    }
}
