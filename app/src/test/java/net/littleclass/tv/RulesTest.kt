package net.littleclass.tv

import org.junit.Assert.*
import org.junit.Test
import android.view.KeyEvent

class RulesTest {
    @Test fun remote() {
        assertEquals(Key.LEFT,mapRemote(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(Key.RIGHT,mapRemote(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(Key.OK,mapRemote(KeyEvent.KEYCODE_ENTER))
        assertEquals(Key.OK,mapRemote(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull(mapRemote(KeyEvent.KEYCODE_VOLUME_UP))
        assertNull(mapRemote(KeyEvent.KEYCODE_HOME))
    }
    @Test fun origins() {
        assertEquals("https://demo.invalid:8443",normalizeAddress("  demo.invalid:8443/ "))
        for (url in listOf("file:///data","http://example.org","https://u:p@foo.org","https://example.org/path")) {
            assertTrue(runCatching{ normalizeAddress(url) }.isFailure)
        }
    }
    @Test fun resume() {
        assertEquals(11,Bookmark(11,44).resume)
        assertEquals(0,Bookmark(43,44).resume)
    }

    @Test fun builtInCatalogMatchesAssets() {
        val books = builtInLessons()
        assertEquals(listOf("story0", "story1", "story2"), books.map { it.id })
        assertEquals(122, books.sumOf { it.pages })
        val folder = java.io.File("src/main/assets/lessons")
        assertEquals(books.map { it.id + ".html" }.toSet(), folder.list()?.toSet())
        for(lesson in books) {
            val html=folder.resolve(lesson.id + ".html").readText()
            assertTrue(lesson.id,isPlayerDocument(html))
            assertTrue(lesson.id,html.contains("window.lessonPlayerReady.then(LessonPlayer=>{"))
        }
    }
}
