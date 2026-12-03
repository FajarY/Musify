package com.cryothink.musify.data.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleParserTest {

    private fun check(raw: String, uploader: String?, title: String, artist: String) {
        val parsed = TitleParser.parse(raw, uploader)
        assertEquals("title of \"$raw\"", title, parsed.title)
        assertEquals("artist of \"$raw\"", artist, parsed.artist)
    }

    @Test fun splitsArtistAndTitleAndDropsNoise() =
        check("Daft Punk - Get Lucky (Official Video)", "DaftPunkVEVO", "Get Lucky", "Daft Punk")

    @Test fun topicChannelKeepsTitle() =
        check("Blinding Lights", "The Weeknd - Topic", "Blinding Lights", "The Weeknd")

    @Test fun vevoSuffixRemovedFromChannel() =
        check("Someone Like You", "AdeleVEVO", "Someone Like You", "Adele")

    @Test fun squareBracketNoise() =
        check("Artist – Song [Official Music Video]", "x", "Song", "Artist")

    @Test fun bareLyricsWordBeforeBracket() =
        check("Evanescence - My Immortal Lyrics (Evanescence EP)", "u", "My Immortal (Evanescence EP)", "Evanescence")

    @Test fun keepsMeaningfulBrackets() =
        check("Song Name (feat. Someone)", "Singer", "Song Name (feat. Someone)", "Singer")

    @Test fun trailingPipeNoise() =
        check("Song Name | Official Audio", "Singer Official", "Song Name", "Singer")

    @Test fun noUploader() =
        check("Just a title", null, "Just a title", "Unknown artist")
}
