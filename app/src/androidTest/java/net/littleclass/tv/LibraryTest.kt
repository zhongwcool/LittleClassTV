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

@RunWith(AndroidJUnit4::class)
class LibraryTest {
    @Test fun downloadAndOfflineRetry() {
        val testContext=object:ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getFilesDir()=File(cacheDir,"mock-feed").apply { mkdirs() }
            override fun getSharedPreferences(name:String,mode:Int)=
                baseContext.getSharedPreferences("test-$name",Context.MODE_PRIVATE)
        }
        val expected=testContext.assets.open("lessons/story2.html").use {it.readBytes()}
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
                    context.assets.open("lessons/story2.html").use { it.readBytes() }
                }
                "/api/courses/aaa/lessons/two" -> context.assets.open("lessons/story0.html").use { it.readBytes() }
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
        assertEquals(listOf("童话英语启蒙"),hub.rows.map { it.title })
        hub.navigate(Tab.MARKET)
        hub.chooseFilter(2)
        assertEquals(listOf(course),hub.market)
        hub.detail(0)
        hub.doAction(0)
        assertEquals(1,hub.row)
        assertEquals(course,hub.rows.last())
        hub.key(Key.RIGHT,context)
        hub.key(Key.UP,context)
        assertEquals(0,hub.row)
        hub.key(Key.DOWN,context)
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
        again.detail(1)
        again.doAction(1)
        again.decide(true)
        assertEquals(1,restart().rows.size)
        again.detail(0)
        again.doAction(1)
        again.decide(true)
        assertTrue(restart().rows.isEmpty())
        again.detail(1)
        again.doAction(0)
        assertEquals(1,restart().rows.size)
        assertEquals(9,lib.bookmark(updated).index)
        offline=false
        lib.download(updated,false)
        assertFalse(lib.needsDownload(updated))
        lib.syncCourses("another.invalid")
        assertEquals(listOf("builtin"),restart().rows.map { it.id })
        lib.syncCourses("demo.invalid")
        assertEquals(listOf(course.id),restart().rows.map { it.id })
        removed=true
        lib.syncCourses("demo.invalid")
        val retained=restart().rows.single()
        assertTrue(retained.offlineOnly)
        assertEquals(lesson.id,retained.lessons.first().id)
        assertTrue(retained.lessons.all(lib::cached))
    }
}
