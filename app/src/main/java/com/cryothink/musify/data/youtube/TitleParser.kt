package com.cryothink.musify.data.youtube

/**
 * Turns YouTube video titles into something that reads like a music library:
 * "Artist - Song (Official Video)" by "ArtistVEVO" becomes title "Song", artist "Artist".
 */
object TitleParser {
    private val NOISE_WORDS =
        "official|music|lyrics?|audio|video|visuali[sz]er|mv|m/v|hd|hq|4k|explicit|full|clip|videoclip|color coded"
    private val BRACKET_NOISE =
        Regex("""\s*[(\[]\s*(?:(?:$NOISE_WORDS)[\s.]*)+[)\]]""", RegexOption.IGNORE_CASE)
    private val TRAILING_NOISE =
        Regex("""\s*[|/]\s*(?:(?:$NOISE_WORDS)[\s.]*)+$""", RegexOption.IGNORE_CASE)
    /** A bare "Lyrics" right before a bracket or the end: "Song Lyrics (EP)" -> "Song (EP)". */
    private val BARE_LYRICS = Regex("""\s+lyrics?(?=\s*(?:[(\[]|$))""", RegexOption.IGNORE_CASE)
    private val SEPARATORS = listOf(" - ", " – ", " — ", " ~ ")

    data class Parsed(val title: String, val artist: String)

    fun parse(rawTitle: String, uploader: String?): Parsed {
        val channel = cleanChannel(uploader)
        val cleaned = clean(rawTitle)

        // Auto-generated "Artist - Topic" channels already have a clean title.
        if (uploader?.endsWith(" - Topic") == true) {
            return Parsed(cleaned.ifBlank { rawTitle }, channel)
        }

        for (sep in SEPARATORS) {
            val idx = cleaned.indexOf(sep)
            if (idx > 0) {
                val artist = cleaned.substring(0, idx).trim()
                val title = cleaned.substring(idx + sep.length).trim().trim('"', '\'', '“', '”')
                if (artist.isNotEmpty() && title.isNotEmpty()) return Parsed(title, artist)
            }
        }
        return Parsed(cleaned.ifBlank { rawTitle }, channel)
    }

    private fun clean(title: String): String =
        title.replace(BRACKET_NOISE, "").replace(TRAILING_NOISE, "").replace(BARE_LYRICS, "")
            .replace(Regex("\\s{2,}"), " ").trim()

    private fun cleanChannel(uploader: String?): String {
        if (uploader.isNullOrBlank()) return "Unknown artist"
        return uploader
            .removeSuffix(" - Topic")
            .replace(Regex("VEVO$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*(Official|Music)\\s*$", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { uploader }
    }
}
