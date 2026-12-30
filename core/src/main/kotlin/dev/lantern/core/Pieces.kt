package dev.lantern.core

/** Maps byte positions inside one file of a torrent to torrent pieces. */
data class PieceMap(val fileOffset: Long, val fileSize: Long, val pieceLength: Int) {
    fun pieceAt(position: Long) = ((fileOffset + position) / pieceLength).toInt()

    val lastPiece get() = pieceAt((fileSize - 1).coerceAtLeast(0))

    /** Bytes readable from [position] without leaving its piece or the file. */
    fun readable(position: Long): Int {
        if (position >= fileSize) return 0
        val pieceEnd = (pieceAt(position) + 1L) * pieceLength - fileOffset
        return (minOf(pieceEnd, fileSize) - position).toInt()
    }

    /** Pieces to fetch first when playback is at [position]. */
    fun window(position: Long, count: Int): IntRange {
        val first = pieceAt(position)
        return first..minOf(first + count - 1, lastPiece)
    }
}

private val VIDEO = setOf("mp4", "mkv", "webm", "m4v", "mov", "ts", "avi")

/** Picks [preferred] if valid, otherwise the largest video file. Returns null if there is no video. */
fun pickVideo(files: List<Pair<String, Long>>, preferred: Int? = null): Int? {
    if (preferred != null && preferred in files.indices) return preferred
    return files.indices
        .filter { files[it].first.substringAfterLast('.').lowercase() in VIDEO }
        .maxByOrNull { files[it].second }
}
