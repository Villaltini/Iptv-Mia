package com.example

import com.example.data.parser.M3uParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {

    @Test
    fun parsesStandardM3uPlaylistWithAttributes() {
        val sample = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ch1" tvg-name="Canal Uno" tvg-logo="https://example.com/logo1.png" group-title="Noticias, Vivo",Canal Uno HD
            #EXTVLCOPT:http-user-agent=CustomAgent/2.0
            https://stream.example.com/live/ch1.m3u8
            #EXTINF:-1 group-title="Deportes",Deportes Plus
            http://stream.example.com/deportes/playlist.m3u8
        """.trimIndent()

        val channels = M3uParser.parse(sample)

        assertEquals(2, channels.size)
        assertEquals("Canal Uno HD", channels[0].name)
        assertEquals("https://example.com/logo1.png", channels[0].logoUrl)
        assertEquals("Noticias, Vivo", channels[0].groupTitle)
        assertEquals("CustomAgent/2.0", channels[0].userAgent)
        assertEquals("https://stream.example.com/live/ch1.m3u8", channels[0].streamUrl)

        assertEquals("Deportes Plus", channels[1].name)
        assertEquals("Deportes", channels[1].groupTitle)
    }

    @Test
    fun detectsDirectHlsManifestAsPlayableChannel() {
        val hlsManifest = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1280000,RESOLUTION=1280x720
            chunklist_720p.m3u8
        """.trimIndent()

        val channels = M3uParser.parse(
            rawText = hlsManifest,
            sourceUrl = "https://cdn.example.com/live/mi_canal.m3u8"
        )

        assertEquals(1, channels.size)
        assertEquals("https://cdn.example.com/live/mi_canal.m3u8", channels[0].streamUrl)
        assertTrue(channels[0].name.contains("Mi canal", ignoreCase = true))
    }
}
