package com.nuvio.tv.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistMergeTest {
    private val simpsons = PlaylistItem("tt0096697", "series", "The Simpsons")
    private val futurama = PlaylistItem("tt0149460", "series", "Futurama")

    @Test
    fun `playlists that only exist here are kept`() {
        val here = Playlist("a", "Funnn", listOf(simpsons))
        val sent = Playlist("b", "Films", listOf(futurama))
        assertEquals(listOf(here, sent), listOf(here).mergedWith(listOf(sent)))
    }

    @Test
    fun `the same playlist is replaced in place`() {
        val old = Playlist("a", "Funnn", listOf(simpsons))
        val other = Playlist("c", "Autre")
        val sent = Playlist("a", "Cartoon", listOf(futurama))
        assertEquals(listOf(sent, other), listOf(old, other).mergedWith(listOf(sent)))
    }

    @Test
    fun `a playlist of the same name keeps the id known here, links included`() {
        val old = Playlist("a", "Funnn", listOf(simpsons))
        val holder = Playlist("h", "Tout", listOf(PlaylistItem.of(old)))
        val sent = Playlist("x", "funnn", listOf(futurama))
        val sentHolder = Playlist("y", "Soir", listOf(PlaylistItem.of(sent)))
        val merged = listOf(old, holder).mergedWith(listOf(sent, sentHolder))
        assertEquals(listOf("a", "h", "y"), merged.map { it.id })
        assertEquals(listOf(futurama), merged.titlesOf("h"))
        assertEquals(listOf(futurama), merged.titlesOf("y"))
    }
}
