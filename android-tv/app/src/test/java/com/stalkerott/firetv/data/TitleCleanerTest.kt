package com.stalkerott.firetv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleCleanerTest {

    @Test
    fun cleanMediaTitle_stripsPipeLanguagePrefixAndEnclosedYear() {
        val (title, year) = TitleCleaner.cleanMediaTitle("EN | Inception (2010)")
        assertEquals("Inception", title)
        assertEquals(2010, year)
    }

    @Test
    fun cleanMediaTitle_stripsLeadingEnclosedTagRegionPrefixAndTrailingQuality() {
        val (title, year) = TitleCleaner.cleanMediaTitle("[4K] US: Dune 2021 FHD")
        assertEquals("Dune", title)
        assertEquals(2021, year)
    }

    @Test
    fun cleanMediaTitle_preservesFutureYearInBladeRunner2049() {
        val (titleWithoutReleaseYear, yearNull) = TitleCleaner.cleanMediaTitle("MULTI - Blade Runner 2049")
        assertEquals("Blade Runner 2049", titleWithoutReleaseYear)
        assertNull(yearNull)

        val (titleWithReleaseYear, year2017) = TitleCleaner.cleanMediaTitle("MULTI - Blade Runner 2049 (2017)")
        assertEquals("Blade Runner 2049", titleWithReleaseYear)
        assertEquals(2017, year2017)
    }

    @Test
    fun cleanMediaTitle_preservesLeadingYearInClassicTitle() {
        val (title, year) = TitleCleaner.cleanMediaTitle("2001: A Space Odyssey (1968)")
        assertEquals("2001: A Space Odyssey", title)
        assertEquals(1968, year)
    }

    @Test
    fun cleanMediaTitle_preservesYearOnlyMovieTitle() {
        val (bareTitle, bareYear) = TitleCleaner.cleanMediaTitle("1917")
        assertEquals("1917", bareTitle)
        assertNull(bareYear)

        val (withYearTitle, releaseYear) = TitleCleaner.cleanMediaTitle("1917 (2019)")
        assertEquals("1917", withYearTitle)
        assertEquals(2019, releaseYear)
    }

    @Test
    fun cleanMediaTitle_cleansDottedSceneNamesAndUnderscoreMetadataTags() {
        val (dottedTitle, dottedYear) = TitleCleaner.cleanMediaTitle("The.Matrix.1999.1080p.BluRay.x264")
        assertEquals("The Matrix", dottedTitle)
        assertEquals(1999, dottedYear)

        val (taggedTitle, taggedYear) = TitleCleaner.cleanMediaTitle(
            "UK/US | Interstellar_2014_[HDR10]_(DUAL AUDIO)"
        )
        assertEquals("Interstellar", taggedTitle)
        assertEquals(2014, taggedYear)
    }

    @Test
    fun cleanMediaTitle_handlesBlankInput() {
        assertEquals("" to null, TitleCleaner.cleanMediaTitle(""))
        assertEquals("" to null, TitleCleaner.cleanMediaTitle("   \t  "))
    }

    @Test
    fun isValidReleaseYear_checksBounds() {
        assertFalse(TitleCleaner.isValidReleaseYear(1899))
        assertTrue(TitleCleaner.isValidReleaseYear(1900))
        assertTrue(TitleCleaner.isValidReleaseYear(2026))
        assertTrue(TitleCleaner.isValidReleaseYear(2035))
        assertFalse(TitleCleaner.isValidReleaseYear(2049))
    }

    @Test
    fun sanitizeFtsQuery_handlesEmptyAndWhitespace() {
        assertEquals("", TitleCleaner.sanitizeFtsQuery(""))
        assertEquals("", TitleCleaner.sanitizeFtsQuery("    \t\n "))
    }

    @Test
    fun sanitizeFtsQuery_appendsPrefixWildcardForPartialToken() {
        assertEquals("inc*", TitleCleaner.sanitizeFtsQuery("inc"))
    }

    @Test
    fun sanitizeFtsQuery_stripsSpecialFtsOperatorsAndPunctuationSafely() {
        val sanitized = TitleCleaner.sanitizeFtsQuery("""foo"bar OR (baz)* -qux:1""")
        assertEquals("foo* bar* baz* qux* 1*", sanitized)
        assertFalse(sanitized.contains('"'))
        assertFalse(sanitized.contains('('))
        assertFalse(sanitized.contains(')'))
        assertFalse(sanitized.contains('-'))
        assertFalse(sanitized.contains(':'))
        assertFalse(sanitized.split(" ").any { it.equals("OR*", ignoreCase = true) })
    }

    @Test
    fun sanitizeFtsQuery_supportsMultiWordUnicodeAndReservedKeywordFiltering() {
        assertEquals("blade* runner* 2049*", TitleCleaner.sanitizeFtsQuery("blade runner 2049"))
        assertEquals("Amélie* café*", TitleCleaner.sanitizeFtsQuery("Amélie café"))
        assertEquals("", TitleCleaner.sanitizeFtsQuery("AND OR NOT NEAR"))
        assertEquals("", TitleCleaner.sanitizeFtsQuery("""*** "" () - :"""))
    }

    @Test
    fun sanitizeFtsQuery_capsTokenCount() {
        val input = (1..15).joinToString(" ") { "word$it" }
        val tokens = TitleCleaner.sanitizeFtsQuery(input).split(" ")
        assertEquals(12, tokens.size)
        assertEquals("word1*", tokens.first())
        assertEquals("word12*", tokens.last())
    }

    @Test
    fun buildContentKey_matchesMoviesAcrossProviderPrefixesAndQualityTags() {
        val (clean1, year1) = TitleCleaner.cleanMediaTitle("EN | Inception (2010) [4K]")
        val (clean2, year2) = TitleCleaner.cleanMediaTitle("[UHD] US: Inception 2010 FHD")
        val (clean3, year3) = TitleCleaner.cleanMediaTitle("Inception (2010)")

        val key1 = TitleCleaner.buildContentKey("movie", cleanTitle = clean1, year = year1)
        val key2 = TitleCleaner.buildContentKey("movie", cleanTitle = clean2, year = year2)
        val key3 = TitleCleaner.buildContentKey("movie", cleanTitle = clean3, year = year3)

        assertEquals("movie|inception|2010", key1)
        assertEquals(key1, key2)
        assertEquals(key1, key3)

        val tmdbKey = TitleCleaner.buildContentKey(
            itemType = "movie",
            cleanTitle = clean1,
            year = year1,
            tmdbId = 27205
        )
        assertEquals("tmdb:movie|27205", tmdbKey)
        assertEquals("movie|inception|2010", TitleCleaner.buildTitleContentKey("movie", clean1, year1))
    }

    @Test
    fun buildContentKey_matchesEpisodesAcrossPrefixesAndSxxExxFormats() {
        val (seriesClean, _) = TitleCleaner.cleanMediaTitle("[4K] UK/US | Breaking Bad")
        val keyFromNums = TitleCleaner.buildContentKey(
            itemType = "episode",
            cleanTitle = "Breakage",
            seriesTitle = seriesClean,
            seasonNum = 2,
            episodeNum = 5
        )
        val keyFromTitle = TitleCleaner.buildContentKey(
            itemType = "episode",
            cleanTitle = "Breaking Bad S02E05 - Breakage",
            seriesTitle = "EN | Breaking Bad (HD)"
        )
        assertEquals("episode|breaking-bad|s2e5", keyFromNums)
        assertEquals(keyFromNums, keyFromTitle)
    }

    @Test
    fun parseSeasonEpisode_extractsSxxExxAndSeasonEpisodePatterns() {
        assertEquals(2 to 7, TitleCleaner.parseSeasonEpisode("Show Name S02E07 1080p"))
        assertEquals(1 to 12, TitleCleaner.parseSeasonEpisode("Season 1 Episode 12"))
        assertEquals(3 to 4, TitleCleaner.parseSeasonEpisode("3x04 - Midseason"))
        assertNull(TitleCleaner.parseSeasonEpisode("Episode 09"))
    }
}
