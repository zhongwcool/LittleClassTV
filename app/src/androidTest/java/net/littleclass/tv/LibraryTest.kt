package net.littleclass.tv

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

internal fun Context.sampleLesson(index: Int = 0) =
    Library(this).stream(builtInLessons()[index]).use { it.readBytes() }

@RunWith(AndroidJUnit4::class)
class LibraryTest {
    @Test fun manualCompletionAndRecentLessonSurviveRestart() = runBlocking {
        val bucket="test-progress-"+System.nanoTime()
        val ctx=object:ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getSharedPreferences(name:String,mode:Int)=baseContext.getSharedPreferences(bucket,mode)
        }
        val lib=Library(ctx)
        val course=builtInCourse()
        val lesson=course.lessons.single { it.id=="story0" }
        lib.save(lesson,7,lesson.pages)
        lib.recordStudy(course,lesson)
        fun restart()=CourseHub(Library(ctx),this,{_,_->},{})
        val hub=restart()
        assertEquals(2,hub.index(course))
        assertEquals(1,hub.firstVisible(course))
        hub.toggleCompleted(course,2)
        assertTrue(lib.bookmark(lesson).done)
        assertEquals(7,lib.bookmark(lesson).index)
        assertEquals(0,lib.bookmark(lesson).resume)
        hub.key(Key.LEFT,ctx)
        assertEquals(1,hub.index(course))
        assertEquals(1,hub.firstVisible(course))
        hub.key(Key.LEFT,ctx)
        assertEquals(0,hub.firstVisible(course))
        assertEquals(lesson.id,lib.recentId(course))
        lib.last="another-course"
        val again=restart()
        assertEquals(2,again.index(course))
        assertEquals(1,again.firstVisible(course))
        again.toggleCompleted(course,2)
        assertEquals(7,again.library.bookmark(lesson).resume)
        lib.save(lesson,43,44)
        assertTrue(lib.bookmark(lesson).done)
        lib.setCompleted(lesson,false)
        lib.save(lesson,43,44)
        assertFalse(Library(ctx).bookmark(lesson).done)
        lib.save(lesson,42,44)
        lib.save(lesson,43,44)
        assertTrue(lib.bookmark(lesson).done)
        for (pages in 0..1) {
            val single=lesson.copy(id="single$pages",pages=pages)
            lib.setCompleted(single,true)
            if (pages==1) lib.save(single,0,1)
            assertTrue(Library(ctx).bookmark(single).done)
        }
    }

    @Test fun downloadAndOfflineRetry() {
        val testContext=object:ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getFilesDir()=File(cacheDir,"mock-feed").apply { mkdirs() }
            override fun getSharedPreferences(name:String,mode:Int)=
                baseContext.getSharedPreferences("test-$name",Context.MODE_PRIVATE)
        }
        val expected=testContext.sampleLesson()
        var state="ready"
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            if(state=="offline")throw IOException("offline")
            check(request.url.host=="demo.invalid")
            val bytes=when(request.url.encodedPath) {
                "/api/courses" -> """{"success":true,"courses":[{"code":"abc","title":"TV","lessons":[{"code":"def","title":"Picnic"}]}]}""".toByteArray()
                "/api/courses/abc/lessons/def" -> if(state=="ready")expected else "<html>error".toByteArray()
                else -> error(request.url.encodedPath)
            }
            Response.Builder().request(request).code(200).protocol(Protocol.HTTP_1_1)
                .message("OK").body(bytes.toResponseBody()).build()
        }.build()
        runBlocking {
            val lib=Library(testContext,http)
            val lesson=lib.syncCourses("demo.invalid").single().lessons.single()
            lib.download(lesson)
            assertTrue(lib.cached(lesson))
            state="broken"
            assertTrue(runCatching{lib.download(lesson)}.isFailure)
            state="offline"
            assertTrue(runCatching{lib.syncCourses("demo.invalid")}.isFailure)
            val restarted=Library(testContext,http)
            assertEquals(lesson,restarted.offlineCourses().single().lessons.single())
            assertArrayEquals(expected,restarted.stream(lesson).use {it.readBytes()})
        }
    }

    @Test fun subscriptionsSurviveRestartAndOfflineUpdate() = runBlocking {
        val bucket = "test-market-" + System.nanoTime()
        val context=object:ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getFilesDir()=File(cacheDir,bucket).apply { mkdirs() }
            override fun getSharedPreferences(name:String,mode:Int)=
                baseContext.getSharedPreferences(bucket,Context.MODE_PRIVATE)
        }
        var revision=1
        var removed=false
        var downloads=0
        var offline=false
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            check(request.method=="GET" && request.header("Authorization")==null)
            if(offline) throw IOException("offline")
            val bytes=when(request.url.encodedPath) {
                "/images/one.webp" -> throw IOException("missing image")
                "/api/courses" -> if(removed) """{"courses":[]}""".toByteArray() else """{"courses":[
                    {"code":"aaa","title":"观察自然","subject":"科学","lessons":[
                    {"code":"one","cover":"/images/one.webp","title":"四季","revision":$revision,"pageCount":30},
                    {"code":"two","title":"花园"}]},
                    {"code":"bbb","title":"数字启蒙","subject":"数学","lessons":[{"code":"one","title":"数一数"}]}]}""".toByteArray()
                "/api/courses/aaa/lessons/one" -> {
                    downloads++
                    context.sampleLesson()
                }
                "/api/courses/aaa/lessons/two" -> context.sampleLesson(1)
                else -> error(request.url.encodedPath)
            }
            Response.Builder().request(request).code(200).protocol(Protocol.HTTP_1_1)
                .message("OK").body(bytes.toResponseBody()).build()
        }.build()
        val lib=Library(context,http)
        val course=lib.syncCourses("demo.invalid").first()
        assertEquals("https://demo.invalid/images/one.webp",course.cover)
        val lesson=course.lessons.first()
        val hub=CourseHub(lib,this,{_,_->},{})
        val guide=builtInCourse()
        val remote=guide.lessons.first()
        lib.save(remote,4,6)
        assertEquals(Bookmark(0,3),lib.bookmark(remote))
        assertEquals(listOf(guide),hub.rows)
        assertEquals(listOf("进入课程"),hub.actions(guide))
        assertFalse(hub.subscribed(guide))
        hub.navigate(Tab.MARKET)
        hub.chooseFilter(hub.filters.indexOf(course.subject))
        assertEquals(listOf(course),hub.market)
        hub.detail(0)
        hub.doAction(0)
        assertEquals(0,hub.row)
        assertEquals(listOf(course,guide),hub.rows)
        hub.key(Key.RIGHT,context)
        hub.key(Key.DOWN,context)
        assertEquals(1,hub.row)
        hub.key(Key.UP,context)
        assertEquals(1,hub.index(course))
        lib.save(lesson,9,30)
        kotlinx.coroutines.withTimeout(12000) { while(!course.lessons.all(lib::cached)) kotlinx.coroutines.delay(40) }
        lib.download(lesson,false)
        assertEquals(1,downloads)
        revision=2
        val updated=lib.syncCourses("demo.invalid").first().lessons.first()
        assertTrue(lib.needsDownload(updated))
        offline=true
        assertTrue(runCatching { lib.download(updated,false) }.isFailure)
        assertTrue(lib.cached(updated))
        assertEquals(9,lib.bookmark(updated).index)
        fun restart()=CourseHub(Library(context,http),this,{_,_->},{})
        val again=restart()
        assertEquals(2,again.rows.size)
        assertEquals(1,again.index(course))
        again.navigate(Tab.MARKET)
        again.detail(0)
        again.doAction(1)
        again.decide(true)
        assertEquals(listOf(guide),restart().rows)
        again.detail(0)
        again.doAction(0)
        assertEquals(2,restart().rows.size)
        assertEquals(9,lib.bookmark(updated).index)
        offline=false
        lib.download(updated,false)
        assertFalse(lib.needsDownload(updated))
        val second=lib.syncCourses("another.invalid").first()
        assertNotEquals(course.id,second.id)
        assertNotEquals(lesson.id,second.lessons.first().id)
        assertEquals(listOf(course.id,guide.id),restart().rows.map { it.id })
        assertTrue(restart().market.any { it.id==second.id })
        lib.syncCourses("demo.invalid")
        assertEquals(listOf(course.id,guide.id),restart().rows.map { it.id })
        removed=true
        lib.syncCourses("demo.invalid")
        val retained=restart().rows.first()
        assertTrue(retained.offlineOnly)
        assertEquals(lesson.id,retained.lessons.first().id)
        assertTrue(retained.lessons.all(lib::cached))
    }

    @Test fun dockerSourceIsOptInAndCanBeAddedAgainAfterRemoval() = runBlocking {
        val bucket="test-docker-"+System.nanoTime()
        val ctx=object:ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getFilesDir()=File(cacheDir,bucket).apply { mkdirs() }
            override fun getSharedPreferences(name:String,mode:Int)=baseContext.getSharedPreferences(bucket,mode)
        }
        val local="https://127.0.0.1:18443"
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            check(request.url.toString()=="$local/api/courses")
            Response.Builder().request(request).code(200).protocol(Protocol.HTTP_1_1)
                .message("OK").body("""{"courses":[]}""".toResponseBody()).build()
        }.build()
        val h=CourseHub(Library(ctx,http),this,{_,_->},{})
        assertEquals(listOf(DEFAULT_SOURCE),h.sources)
        h.navigate(Tab.SOURCES)
        h.key(Key.RIGHT,ctx)
        assertEquals(SourceCommand.LOCAL,h.sourceCommands[h.sourceAction])
        h.key(Key.OK,ctx)
        kotlinx.coroutines.withTimeout(5000) { while(h.busy) kotlinx.coroutines.delay(20) }
        assertEquals(listOf(DEFAULT_SOURCE,local),Library(ctx,http).sources)
        assertEquals(listOf(SourceCommand.ADD,SourceCommand.REFRESH),h.sourceCommands)
        assertEquals(local,h.sources[h.sourceRow])
        h.key(Key.RIGHT,ctx)
        h.key(Key.OK,ctx)
        h.key(Key.RIGHT,ctx)
        h.key(Key.OK,ctx)
        assertEquals(listOf(DEFAULT_SOURCE),Library(ctx,http).sources)
        assertTrue(SourceCommand.LOCAL in h.sourceCommands)
    }

    @Test fun multipleSourcesWithMatchingCourseCodes() = runBlocking {
        val bucket="test-sources-"+System.nanoTime()
        val ctx=object:ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getFilesDir()=File(cacheDir,bucket).apply { mkdirs() }
            override fun getSharedPreferences(name:String,mode:Int)=baseContext.getSharedPreferences(bucket,mode)
        }
        val prefs=ctx.getSharedPreferences("library",0)
        val first="https://first.invalid"
        val second="https://second.invalid:8443"
        var down=false
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            val host=request.url.host
            if(host=="bad.invalid" || (down && host=="first.invalid")) throw IOException("offline")
            val bytes=when(request.url.encodedPath) {
                "/api/courses" -> """{"courses":[{"code":"same","title":"${if(down) "updated" else "same"}","lessons":[{"code":"one","title":"One"}]}]}""".toByteArray()
                else -> ctx.sampleLesson()
            }
            Response.Builder().request(request).code(200).protocol(Protocol.HTTP_1_1)
                .message("OK").body(bytes.toResponseBody()).build()
        }.build()
        val lib=Library(ctx,http)
        assertEquals(listOf(DEFAULT_SOURCE),lib.sources)
        prefs.edit().putString("site",first).commit()
        assertEquals(listOf(DEFAULT_SOURCE,first),lib.sources)
        lib.removeSource(DEFAULT_SOURCE)
        val a=lib.syncCourses(first).single()
        val b=lib.syncCourses(second).single()
        lib.syncCourses(" SECOND.invalid:8443/ ")
        assertTrue(runCatching { lib.syncCourses("bad.invalid") }.isFailure)
        assertEquals(listOf(first,second),lib.sources)
        assertEquals("first.invalid",a.sourceLabel)
        assertEquals("second.invalid:8443",b.sourceLabel)
        assertEquals("内置",builtInCourse().sourceLabel)
        assertNotEquals(a.id,b.id)
        val guide=builtInCourse()
        // Upgrade from a device with the old default first, and an obsolete selection.
        prefs.edit().putString("subscriptionOrder","""["builtin","${b.id}","${a.id}"]""")
            .putString("last","story2").putString("focus.builtin","story1").commit()
        lib.save(a.lessons.first(),2,44)
        fun hub()=CourseHub(Library(ctx,http),this,{_,_->},{})
        val h=hub()
        assertEquals(listOf(b,a,guide),h.rows)
        assertEquals(0,h.row)
        assertEquals(0,h.index(guide))
        h.select(guide,1)
        h.navigate(Tab.MARKET)
        assertEquals(guide,h.market.last())
        h.navigate(Tab.HELP)
        assertFalse(h.browsing)
        assertEquals(Tab.HOME,h.tab)
        assertEquals(Focus.ROWS,h.focus)
        assertEquals(h.rows.lastIndex,h.row)
        assertEquals(0,h.index(guide))
        assertEquals(0,lib.bookmark(b.lessons.first()).index)
        down=true
        h.syncAll()
        kotlinx.coroutines.withTimeout(8000) { while(h.busy) kotlinx.coroutines.delay(30) }
        assertTrue(h.sourceStatus(first).contains("暂不可用"))
        assertEquals(listOf("updated","same",guide.title),h.rows.map { it.title })
        assertEquals(guide,h.rows[h.row])
        h.navigate(Tab.SOURCES)
        h.key(Key.DOWN,ctx)
        h.key(Key.RIGHT,ctx)
        h.key(Key.OK,ctx)
        h.key(Key.BACK,ctx)
        assertEquals(2,h.sources.size)
        h.key(Key.OK,ctx)
        h.key(Key.RIGHT,ctx)
        h.key(Key.OK,ctx)
        assertEquals(listOf(second),Library(ctx,http).sources)
        assertEquals(listOf(b.id,guide.id),hub().rows.map { it.id })
        down=false
        h.addSource(first)
        kotlinx.coroutines.withTimeout(8000) { while(h.busy) kotlinx.coroutines.delay(30) }
        assertEquals(listOf(b.id,a.id,guide.id),hub().rows.map { it.id })
        assertEquals(2,lib.bookmark(a.lessons.first()).index)
        lib.removeSource(first)
        lib.removeSource(second)
        assertTrue(Library(ctx,http).sources.isEmpty())
        assertEquals(listOf(builtInCourse()),hub().market)
    }
}
