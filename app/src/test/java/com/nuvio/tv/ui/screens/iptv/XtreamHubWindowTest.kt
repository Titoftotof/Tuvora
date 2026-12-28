package com.nuvio.tv.ui.screens.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class XtreamHubWindowTest {
    @Test
    fun `indexed movies and series page without gaps or an extra request at exact boundaries`() {
        for (section in listOf(XtreamSection.MOVIES, XtreamSection.SERIES)) {
            for (size in listOf(0, 1, 79, 80, 81, 400, 479, 480, 481, 880, 881)) {
                val catalog = (0 until size).toList()
                val loaded = mutableListOf<Int>()
                do {
                    val offset = loaded.size
                    val window = IndexedHubWindow(section, offset)
                    assertEquals(if (offset == 0) 81 else 401, window.queryLimit)
                    val rows = catalog.drop(offset).take(window.queryLimit)
                    val (page, more) = window.split(rows)
                    assertEquals(minOf(size - offset, if (offset == 0) 80 else 400), page.size)
                    loaded.addAll(page)
                    assertEquals(loaded.size < size, more)
                } while (more)
                assertEquals(catalog, loaded)
            }
        }
    }

    @Test
    fun `indexed movies and series page cleanly with custom initial page size`() {
        val catalog = (0 until 650).toList()
        val loaded = mutableListOf<Int>()
        do {
            val offset = loaded.size
            val window = IndexedHubWindow(XtreamSection.MOVIES, offset, initialPageSize = 200)
            assertEquals(if (offset == 0) 201 else 401, window.queryLimit)
            val rows = catalog.drop(offset).take(window.queryLimit)
            val (page, more) = window.split(rows)
            loaded.addAll(page)
        } while (more)
        assertEquals(catalog, loaded)
    }

    @Test
    fun `indexed live keeps the original window including its lookahead`() {
        for (offset in listOf(0, 400)) {
            val window = IndexedHubWindow(XtreamSection.LIVE, offset)
            assertEquals(401, window.queryLimit)
            assertEquals((0 until 400).toList() to true, window.split((0..400).toList()))
        }
    }

    @Test
    fun `vod category counter displays exact total instead of loaded page plus`() {
        assertEquals(null, vodCategoryCounterLabel(focusedZeroBasedIndex = 0, loadedCount = 0, knownTotalCount = 1247, hasMore = true))
        assertEquals("1 / 1247", vodCategoryCounterLabel(focusedZeroBasedIndex = 0, loadedCount = 80, knownTotalCount = 1247, hasMore = true))
        assertEquals("81 / 1247", vodCategoryCounterLabel(focusedZeroBasedIndex = 80, loadedCount = 480, knownTotalCount = 1247, hasMore = true))
        assertEquals("12 / 400+", vodCategoryCounterLabel(focusedZeroBasedIndex = 11, loadedCount = 400, knownTotalCount = null, hasMore = true))
        assertEquals("5 / 42", vodCategoryCounterLabel(focusedZeroBasedIndex = 4, loadedCount = 42, knownTotalCount = null, hasMore = false))
        assertEquals("480 / 480", vodCategoryCounterLabel(focusedZeroBasedIndex = 999, loadedCount = 480, knownTotalCount = 400, hasMore = false))
    }
}
