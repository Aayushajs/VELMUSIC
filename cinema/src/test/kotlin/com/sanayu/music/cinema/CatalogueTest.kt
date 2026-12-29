package com.sanayu.music.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogueTest {
    @Test
    fun `only titles free to share are listed`() {
        val titles = ArchiveCatalogue.readTitles(
            """{"response":{"docs":[
            {"identifier":"his_girl_friday","title":"His Girl Friday","year":1940,"licenseurl":"http://creativecommons.org/licenses/publicdomain/","subject":["Comedy; Romance","comedy"]},
            {"identifier":"Sintel","title":"Sintel","year":"2010","creator":"Blender Foundation","licenseurl":"http://creativecommons.org/licenses/by/3.0/"},
            {"identifier":"new_film","title":"A New Film","licenseurl":"https://example.com/terms"},
            {"identifier":"no_licence","title":"Unknown"},
            {"identifier":"x","title":"Sex Madness","licenseurl":"http://creativecommons.org/licenses/publicdomain/"},
            {"identifier":"../etc","title":"Bad","licenseurl":"http://creativecommons.org/licenses/publicdomain/"}]}}""",
        )
        assertEquals(listOf("his_girl_friday", "Sintel"), titles.map { it.id })
        assertEquals(listOf("Public domain", "CC BY 3.0"), titles.map { it.licence })
        assertEquals(listOf("Comedy", "Romance"), titles[0].subjects)
        assertEquals(2010, titles[1].year)
    }

    private fun file(name: String, bytes: Long = 100_000_000, extra: String = "") = """{"name":"$name","size":"$bytes"$extra}"""

    private fun details(vararg files: String) = ArchiveCatalogue.readDetails(
        "item",
        """{"metadata":{"title":"T","year":"1950","licenseurl":"http://creativecommons.org/publicdomain/mark/1.0/","description":"<p>One &amp; two</p><br>three"},"files":[${files.joinToString()}]}""",
    )!!

    @Test
    fun `copies of one film are one thing to watch`() {
        val film = details(
            file("Film.mpeg", 3_000_000_000, ""","source":"original","length":"5400","height":"480""""),
            file("Film.mp4", 900_000_000, ""","source":"derivative","original":"Film.mpeg","length":"5400.1","height":"480""""),
            file("Film_512kb.mp4", 350_000_000, ""","source":"derivative","original":"Film.mpeg","length":"5400.1","height":"240""""),
            file("Film.ogv", 400_000_000, ""","source":"derivative","original":"Film.mpeg","length":"5400.1""""),
            file("trailer.mp4", 9_000_000, ""","length":"0:30""""),
            file("Film.en.srt", 40_000),
        )
        assertFalse(film.isSeries)
        assertEquals("One & two\n\nthree", film.description)
        val only = film.episodes.single()
        assertEquals(listOf(Quality.Standard, Quality.Low), only.files.map { it.quality })
        assertEquals("https://archive.org/download/item/Film.mp4", only.files[0].url)
        assertEquals("en", only.subtitles.single().language)
        assertTrue(only.files[0].bitrate in 1_300_000..1_350_000)
    }

    @Test
    fun `a series is put in order`() {
        val series = details(
            file("s01e10_Highheels.mp4"), file("s01e02_TheLoneRangerFightsOn.mp4"), file("s02e01 Back.mp4"), file("s01e02_TheLoneRangerFightsOn.ogv"),
        )
        assertTrue(series.isSeries)
        assertEquals(listOf(1 to 2, 1 to 10, 2 to 1), series.episodes.map { it.season to it.number })
        assertEquals("The Lone Ranger Fights On", series.episodes[0].name)
        assertEquals(series.episodes[1], series.after(series.episodes[0]))
        assertNull(series.after(series.episodes[2]))
    }

    @Test
    fun `parts without numbers keep their natural order`() {
        assertEquals(listOf("Part 2", "Part 10"), details(file("Part 10.mp4"), file("Part 2.mp4")).episodes.map { it.key })
        assertTrue(Episodes.natural("a2b", "a10") < 0)
    }

    @Test
    fun `names of episodes`() {
        assertEquals(EpisodeName("The Lost Mine", 3, 7), EpisodeName.of(null, "Show S03E07 The Lost Mine".removePrefix("Show ")))
        assertEquals(EpisodeName("Pilot", 1, 1), EpisodeName.of("Pilot", "1x01"))
        assertEquals(4, EpisodeName.of(null, "Flash_Gordon_Episode_4").number)
        assertNull(EpisodeName.of(null, "Metropolis1927").number)
    }

    @Test
    fun `the file fits the connection`() {
        val episode = Episode("e", "E", files = listOf(
            VideoFile("full", "", 4_000, 1080, bitrate = 6_000_000),
            VideoFile("high", "", 2_000, 720, bitrate = 2_500_000),
            VideoFile("small", "", 500, 360, bitrate = 600_000),
        ))
        assertEquals("full", episode.pick()?.name)
        assertEquals("high", episode.pick(Quality.High)?.name)
        assertEquals("high", episode.pick(downKbps = 5_000)?.name)
        assertEquals("small", episode.pick(downKbps = 1_000)?.name)
        assertEquals("small", episode.pick(downKbps = 100)?.name)
        assertEquals("small", episode.pick(Quality.Low)?.name)
        assertNull(Episode("e", "E").pick())
    }

    @Test
    fun `addresses and lengths`() {
        assertEquals("https://archive.org/download/a/dir/My%20Film%20%231.mp4", ArchiveCatalogue.fileUrl("a", "dir/My Film #1.mp4"))
        assertEquals(3723.0, ArchiveCatalogue.seconds("1:02:03"), 0.0)
        assertEquals(0.0, ArchiveCatalogue.seconds("?"), 0.0)
        assertNull(ArchiveCatalogue.licenceName("https://archive.org/terms"))
    }
}
