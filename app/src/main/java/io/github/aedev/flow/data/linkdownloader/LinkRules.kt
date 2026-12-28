package io.github.aedev.flow.data.linkdownloader

/** The plain rules of the link downloader, kept free of Android so they can be tested. */
object LinkRules {
    private val URL = Regex("""https?://[^\s"<>]+""", RegexOption.IGNORE_CASE)

    /** The first web link in [text]; shared text often carries a caption around it. */
    fun firstUrl(text: String): String? = URL.find(text)?.value?.trimEnd('.', ',', ')', ']', '!')

    /** The qualities on offer, largest first. A vertical video is named by its short side, as players do. */
    fun qualities(sizes: List<Pair<Int, Int>>): List<Int> =
        sizes
            .map { (width, height) -> if (width in 1 until height) width else height }
            .filter { it > 0 }
            .distinct()
            .sortedDescending()

    /** yt-dlp's sort order for [quality]; 0 asks for the best there is. H.264 and MP4 play everywhere. */
    fun sortOrder(quality: Int): String {
        val resolution = if (quality > 0) "res:$quality" else "res"
        return "$resolution,vcodec:h264,ext:mp4:m4a"
    }
}
