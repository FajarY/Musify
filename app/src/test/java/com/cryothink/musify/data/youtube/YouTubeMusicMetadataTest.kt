package com.cryothink.musify.data.youtube

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Parses a trimmed real YouTube Music playlist response (src/test/resources). */
class YouTubeMusicMetadataTest {

    private fun parse(): Pair<Map<String, YouTubeMusicMetadata.Song>, List<String>> {
        val text = javaClass.classLoader!!.getResource("ytm_playlist_page.json")!!.readText()
        val songs = LinkedHashMap<String, YouTubeMusicMetadata.Song>()
        val tokens = mutableListOf<String>()
        YouTubeMusicMetadata.parsePage(JSONObject(text), songs, tokens)
        return songs to tokens
    }

    @Test
    fun readsTitleAndArtistsAsListed() {
        val songs = parse().first
        // Several artists are joined exactly as YouTube Music writes them.
        assertEquals(YouTubeMusicMetadata.Song("Petrunko (Slowed Remix)", "Sinny & 7vvch"), songs["xHUJCutOtTA"])
        assertEquals(YouTubeMusicMetadata.Song("Pharaoh", "VERVGE, Artcci"), songs["ZS29dKd7Ylw"])
    }

    @Test
    fun keepsTitlesUnparsed() {
        // A music video listed as "ERA - Ameno ..." by its channel stays exactly like that: no guessing.
        assertEquals(
            YouTubeMusicMetadata.Song("ERA - Ameno (Scott Rill Remix)", "Scott Rill"),
            parse().first["tqv88Jvt2js"],
        )
    }

    @Test
    fun ignoresTheAlbumColumn() {
        // Third column is the album; it must not end up in the artist.
        assertEquals("Emin Nilsen", parse().first["X6qfOJzvy40"]?.artist)
    }

    @Test
    fun onlyPlaylistRowsAndTheNextPageToken() {
        val (songs, tokens) = parse()
        // The suggestion row (no playlistItemData) is skipped.
        assertEquals(listOf("xHUJCutOtTA", "tqv88Jvt2js", "X6qfOJzvy40", "ZS29dKd7Ylw"), songs.keys.toList())
        assertEquals(listOf("NEXT_PAGE_TOKEN"), tokens)
        assertFalse(songs.values.any { it.title.isBlank() })
    }
}
