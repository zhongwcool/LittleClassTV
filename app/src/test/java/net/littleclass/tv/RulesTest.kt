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
        val examples=books.filter { it.isExample }
        assertEquals(listOf("story0" to 44, "butterfly" to 3), examples.map { it.id to it.pages })
        assertEquals(books.filterNot { it.isGuide }, examples)
        assertEquals("新课件技术预览", books.single { it.id=="butterfly" }.title)
        assertEquals(books, builtInCourse().lessons)
        val folder = java.io.File("src/main/assets/lessons")
        val explorer = books.single { it.id == "story0" }
        assertEquals("小小探险家", explorer.title)
        val story = folder.resolve("story0.html").readText()
        assertTrue(story.contains("<title>${explorer.title} · ${explorer.english}"))
        assertTrue(story.contains("""const LESSON_CONTENT = {"title":"${explorer.title}""""))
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
