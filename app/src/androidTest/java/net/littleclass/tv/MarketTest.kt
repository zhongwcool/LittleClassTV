package net.littleclass.tv

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MarketTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private lateinit var activity: MainActivity
    private fun start() {
        activity = inst.startActivitySync(Intent(context,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        SystemClock.sleep(1500)
    }
    private fun send(vararg keys: Int) {
        for (code in keys) {
            inst.runOnMainSync {
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code))
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))
            }
            SystemClock.sleep(320)
        }
    }
    private fun holdOk() {
        val code=KeyEvent.KEYCODE_DPAD_CENTER
        val down=SystemClock.uptimeMillis()
        inst.runOnMainSync { activity.dispatchKeyEvent(KeyEvent(down,down,KeyEvent.ACTION_DOWN,code,0)) }
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout()+200L)
        inst.runOnMainSync {
            activity.dispatchKeyEvent(KeyEvent(down,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,code,0))
        }
        SystemClock.sleep(320)
    }
    @Test fun offlineMarketWithRemote() {
        // This fixture is never written to the normal installation.
        assumeTrue(context.packageName.endsWith(".verification"))
        val art=ByteArrayOutputStream().use { out ->
            val bitmap=BitmapFactory.decodeResource(context.resources,R.drawable.brand,
                BitmapFactory.Options().apply { inSampleSize=4 })
            bitmap.compress(Bitmap.CompressFormat.PNG,100,out)
            bitmap.recycle()
            out.toByteArray()
        }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            val body=when(request.url.encodedPath) {
                "/api/courses" -> """{"courses":[
                    {"code":"nature","title":"四季自然观察","subject":"科学","cover":"/images/nature.png","lessons":[
                      {"code":"fall","title":"秋天的色彩","pageCount":30,"description":"观察树叶和果实","hero":"/images/nature.png"},
                      {"code":"day","title":"晴天与海滩","cover":"/images/sea.png"},
                      {"code":"snow","title":"冬日见闻","cover":"/images/snow.png"},
                      {"code":"four","title":"四季的变化"}]},
                    {"code":"math","title":"生活中的数学","subject":"数学","lessons":[{"code":"a","title":"数一数"}]}
                ]}""".toByteArray()
                "/images/nature.png", "/images/sea.png", "/images/snow.png" -> art
                else -> context.sampleLesson()
            }
            Response.Builder().request(request).code(200).protocol(Protocol.HTTP_1_1)
                .message("OK").body(body.toResponseBody()).build()
        }.build()
        val library=Library(context,http)
        val prefs=context.getSharedPreferences("library",0)
        val oldSources=prefs.getString("courseSources",null)
        val oldOrder=prefs.getString("subscriptionOrder",null)
        prefs.edit().putString("courseSources","[]").commit()
        val last=library.last
        val builtin=builtInCourse()
        try {
            val courses=runBlocking { library.syncCourses("https://127.0.0.1:1") }
            val nature=courses.first()
            runBlocking {
                library.saveArt(nature)
                nature.lessons.forEach { library.download(it) }
            }
            library.saveSubscriptions(emptyList())
            val subscription=builtin.lessons.single { it.id=="subscription" }
            library.last=subscription.id
            library.rememberSelection(builtin,subscription)
            fun ids()=Library(context).subscriptions(courses)
            val up=KeyEvent.KEYCODE_DPAD_UP
            val right=KeyEvent.KEYCODE_DPAD_RIGHT
            val ok=KeyEvent.KEYCODE_DPAD_CENTER
            val back=KeyEvent.KEYCODE_ESCAPE
            start()
            send(up,ok,ok,ok)
            assertEquals(listOf(nature.id),ids())
            capture("rows")
            send(right,right,right)
            assertEquals(nature.lessons.last().id,library.selectedId(nature))
            library.last=nature.lessons.last().id
            inst.runOnMainSync { activity.finish() }
            SystemClock.sleep(700)
            start()
            val lastLesson=nature.lessons.last()
            val done=library.bookmark(lastLesson).done
            holdOk()
            assertEquals(!done,library.bookmark(lastLesson).done)
            holdOk()
            assertEquals(done,library.bookmark(lastLesson).done)
            send(KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals(nature.lessons[2].id,library.selectedId(nature))
            assertEquals(lastLesson.id,library.last)
            send(back,right,right,ok)
            assertEquals(builtin.lessons.first().id,library.selectedId(builtin))
            capture("scroll")
            send(up,back,ok,ok,right,ok,right,ok)
            assertTrue(ids().isEmpty())
            assertTrue(nature.lessons.all(library::cached))
        } finally {
            if(::activity.isInitialized) inst.runOnMainSync { activity.finish() }
            library.last=last
            prefs.edit().putString("courseSources",oldSources).putString("subscriptionOrder",oldOrder).commit()
        }
    }
}

internal fun capture(name: String) {
    if (InstrumentationRegistry.getArguments().getString("capture")!="true") return
    val inst=InstrumentationRegistry.getInstrumentation()
    SystemClock.sleep(1200)
    val image=inst.uiAutomation.takeScreenshot() ?: return
    File(inst.targetContext.cacheDir,"$name.png").outputStream().use {
        image.compress(Bitmap.CompressFormat.PNG,100,it)
    }
    image.recycle()
}
