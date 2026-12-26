package net.littleclass.tv

import org.junit.Assert.*
import org.junit.Test
import android.view.KeyEvent

class RulesTest {
    @Test fun recentLessonStaysLeftUnlessTheRowWouldHaveEmptySlots() {
        for (count in 1..8) {
            for (recent in 0 until count) {
                val start=lessonRowStart(recent,recent,count)
                assertEquals(minOf(recent,(count-3).coerceAtLeast(0)),start)
            }
        }
        // Moving left past the first visible lesson reveals earlier lessons.
        assertEquals(3,lessonRowStart(anchor=5,selected=3,count=7))
        assertEquals(4,lessonRowStart(anchor=1,selected=6,count=7))
    }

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
        assertEquals(listOf("遥控器使用", "课程订阅"), books.filter { it.isGuide }.map { it.title })
        assertEquals("story0", books.last().id)
        assertEquals(44, books.single { !it.isGuide }.pages)
        assertEquals(books, builtInCourse().lessons)
        val folder = java.io.File("src/main/assets/lessons")
        val template = folder.resolve("../tv/guide.html").readText()
        assertEquals(books.map { it.id + ".html" }.toSet(), folder.list()?.toSet())
        for(lesson in books) {
            val content=folder.resolve(lesson.id + ".html").readText()
            val html=if (lesson.isGuide) template.replace("<!--pages-->",content) else content
            assertTrue(lesson.id,isPlayerDocument(html))
            assertNull(lesson.url)
            if (lesson.isGuide) {
                assertTrue(lesson.pages in 1..3)
                assertEquals(lesson.pages,Regex("<section\\b").findAll(html).count())
                val shots=Regex("""guide/[a-z-]+\.webp""").findAll(html).map { it.value }.toSet()
                assertEquals(lesson.pages,shots.size)
                shots.forEach { assertTrue(it,folder.parentFile.resolve(it).isFile) }
            }
        }
    }
}
