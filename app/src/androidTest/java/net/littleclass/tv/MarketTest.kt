package net.littleclass.tv

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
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
    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("capture")!="true") return
        SystemClock.sleep(1200)
        val image = inst.uiAutomation.takeScreenshot() ?: return
        File(context.cacheDir,"$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG,100,it)
        }
        image.recycle()
    }

    @Test fun offlineMarketWithRemote() {
        // This fixture is never written to the normal installation.
        assumeTrue(context.packageName.endsWith(".verification"))
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            val body=when(request.url.encodedPath) {
                "/api/courses" -> """{"courses":[
                    {"code":"nature","title":"四季自然观察","subject":"科学","cover":"/images/pip.webp","lessons":[
                      {"code":"fall","title":"秋天的色彩","pageCount":30,"description":"观察树叶和果实","hero":"/images/pip.webp"},
                      {"code":"day","title":"晴天与海滩","cover":"/images/sea.webp"},
                      {"code":"snow","title":"冬日见闻","cover":"/images/max.webp"},
                      {"code":"four","title":"四季的变化"}]},
                    {"code":"math","title":"生活中的数学","subject":"数学","lessons":[{"code":"a","title":"数一数"}]}
                ]}""".toByteArray()
                "/images/pip.webp" -> context.resources.openRawResource(R.drawable.scene2).use { it.readBytes() }
                "/images/sea.webp" -> context.resources.openRawResource(R.drawable.scene0).use { it.readBytes() }
                "/images/max.webp" -> context.resources.openRawResource(R.drawable.scene1).use { it.readBytes() }
                else -> context.assets.open("lessons/story2.html").use { it.readBytes() }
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
            library.saveSubscriptions(listOf(builtin.id))
            library.last="story2"
            fun ids()=Library(context).subscriptions(listOf(builtin)+courses)
            val up=KeyEvent.KEYCODE_DPAD_UP
            val down=KeyEvent.KEYCODE_DPAD_DOWN
            val right=KeyEvent.KEYCODE_DPAD_RIGHT
            val ok=KeyEvent.KEYCODE_DPAD_CENTER
            val back=KeyEvent.KEYCODE_ESCAPE
            start()
            send(up,ok,right,ok,ok)
            assertEquals(listOf(builtin.id,nature.id),ids())
            send(up)
            capture("rows")
            send(down,right,right,right)
            assertEquals(nature.lessons.last().id,library.selectedId(nature))
            inst.runOnMainSync { activity.finish() }
            SystemClock.sleep(700)
            start()
            send(down)
            capture("scroll")
            send(back,ok,right,ok,right,ok,right,ok)
            assertEquals(listOf(builtin.id),ids())
            assertTrue(nature.lessons.all(library::cached))
        } finally {
            if(::activity.isInitialized) inst.runOnMainSync { activity.finish() }
            library.last=last
            prefs.edit().putString("courseSources",oldSources).putString("subscriptionOrder",oldOrder).commit()
        }
    }
}
