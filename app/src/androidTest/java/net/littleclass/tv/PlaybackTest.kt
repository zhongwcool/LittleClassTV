package net.littleclass.tv

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.os.SystemClock
import android.content.Intent
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PlaybackTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val library = Library(inst.targetContext)
    private lateinit var activity: MainActivity

    private fun find(view: View): LessonView? {
        if(view is LessonView) return view
        if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i))?.let {return it}
        return null
    }
    private fun eval(s: String):String {
        val queue=LinkedBlockingQueue<String>()
        activity.runOnUiThread {
            val lesson=find(activity.window.decorView)
            if(lesson==null)queue.add("missing")
            else lesson.evaluateJavascript(s){v->queue.add(v?:"null")}
        }
        return queue.poll(10,TimeUnit.SECONDS)?:"timeout"
    }
    private fun waitFor(s:String, expected:String="true") {
        val until=SystemClock.elapsedRealtime()+15000
        var result:String
        do {
            SystemClock.sleep(120)
            result=eval(s)
            if(result==expected)return
        } while(SystemClock.elapsedRealtime()<until)
        assertEquals(s,expected,result)
    }
    private fun send(vararg keys: Int) {
        for(k in keys) {
            Log.i("TvCheck","key $k")
            activity.runOnUiThread {
                if(k==KeyEvent.KEYCODE_BACK) activity.onBackPressedDispatcher.onBackPressed()
                else {
                    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,k))
                    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,k))
                }
            }
            SystemClock.sleep(195)
        }
    }
    private fun book(item: Lesson, test:()->Unit) {
        val next=builtInLessons()[1]
        val nextMark=library.bookmark(next)
        library.save(next,0,next.pages)
        val mark=if(item==next)nextMark else library.bookmark(item)
        val last=library.last
        library.last=item.id
        library.save(item,0,item.pages)
        try {
            Log.i("TvCheck","START "+item.id)
            val intent=Intent(inst.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity=inst.startActivitySync(intent) as MainActivity
            try {
                SystemClock.sleep(700)
                send(KeyEvent.KEYCODE_DPAD_CENTER)
                waitFor("typeof window.tvKey==='function' && document.querySelector('#stage').clientHeight>200")
                SystemClock.sleep(250)
                assertEquals(item.pages.toString(),eval("tvKey('STATE').count"))
                test()
                Log.i("TvCheck","PASS "+item.id)
            } finally {
                activity.runOnUiThread {activity.finish()}
                SystemClock.sleep(700)
            }
        } finally {
            library.save(next,nextMark.index,nextMark.count)
            library.save(item,mark.index,mark.count)
            library.last=last
        }
    }

    @Test(timeout=100000) fun threePageGuidesShowOfflineScreenshots() {
        for (item in builtInLessons().filter { it.isGuide }) book(item) {
            waitFor("document.getElementById('chapter').textContent==='${item.title}'")
            for (i in 0 until item.pages) {
                waitFor("""
                    (()=>{
                        const page=document.querySelector('section:not([hidden])');
                        const img=page.querySelector('img');
                        return tvKey('STATE').index===$i && img.complete &&
                            img.src.startsWith('data:image/webp;base64,') && img.naturalWidth>=1280 &&
                            img.naturalWidth*9===img.naturalHeight*16;
                    })()
                """.trimIndent())
                assertEquals("Layout of ${item.id} page ${i+1}","true",eval("""
                    (()=>{
                        const page=document.querySelector('section:not([hidden])');
                        const frame=page.querySelector('figure').getBoundingClientRect();
                        const text=page.querySelector('article').getBoundingClientRect();
                        const bottom=document.querySelector('footer').getBoundingClientRect().top;
                        const top=document.querySelector('header').getBoundingClientRect().bottom;
                        return document.querySelectorAll('section:not([hidden])').length===1 &&
                            Math.min(frame.top,text.top)>=top && Math.max(frame.bottom,text.bottom)<=bottom &&
                            text.left>=0 && text.right<=frame.left && frame.right<=innerWidth &&
                            [...page.querySelectorAll('h1,p')].every(el=>el.scrollWidth<=el.clientWidth+1);
                    })()
                """.trimIndent()))
                capture("${item.id}-${i+1}")
                send(KeyEvent.KEYCODE_DPAD_RIGHT)
            }
            waitFor("tvKey('STATE').index===0")
            send(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_CENTER)
            waitFor("tvKey('STATE').mode==='directory' && document.querySelectorAll('#tv-panel .tv-item').length===${item.pages}")
            send(KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_CENTER)
            waitFor("tvKey('STATE').mode==='teach' && tvKey('STATE').index===2")
            send(KeyEvent.KEYCODE_DPAD_CENTER)
            waitFor("tvKey('STATE').index===0")
        }
    }

    @Test(timeout=60000) fun remoteNavigationResumeAndSwitch() = book(builtInLessons().first()) {
        val ok=KeyEvent.KEYCODE_DPAD_CENTER
        val up=KeyEvent.KEYCODE_DPAD_UP
        val back=KeyEvent.KEYCODE_BACK
        val right=KeyEvent.KEYCODE_DPAD_RIGHT
        val left=KeyEvent.KEYCODE_DPAD_LEFT
        send(ok,right,left)
        waitFor("tvKey('STATE').index===1")
        send(back)
        waitFor("true","missing")
        assertEquals(1,library.bookmark(builtInLessons().first()).index)
        send(ok)
        waitFor("tvKey('STATE').index===1")
        send(up,right,right,ok)
        waitFor("document.getElementById('chapter').textContent==='课程订阅' && tvKey('STATE').index===0")
        send(up,right,right,ok)
        waitFor("document.getElementById('chapter').textContent==='遥控器使用' && tvKey('STATE').index===1")
        send(up,right,ok)
        waitFor("tvKey('STATE').index===0")
    }

    @Test(timeout=65000) fun exampleLesson() = book(builtInLessons().single { it.id=="story0" }) {
        val ok=KeyEvent.KEYCODE_DPAD_CENTER
        val down=KeyEvent.KEYCODE_DPAD_DOWN
        val up=KeyEvent.KEYCODE_DPAD_UP
        val back=KeyEvent.KEYCODE_BACK
        waitFor("document.querySelector('#scenery > :last-child > img')?.naturalWidth>0")
        send(ok)
        waitFor("tvKey('STATE').index===1")
        send(down)
        waitFor("!!document.querySelector('.tv-point.spot')")
        send(ok)
        waitFor("!!document.querySelector('.spot.found')")
        send(back,up,ok)
        waitFor("tvKey('STATE').mode==='directory'")
        send(KeyEvent.KEYCODE_DPAD_LEFT,down,down,ok)
        waitFor("tvKey('STATE').index===26")
        send(down,KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFor("document.querySelectorAll('[data-answer]')[1].classList.contains('tv-point')")
        send(back,back)
        waitFor("true","missing")
        assertEquals(26,library.bookmark(builtInLessons().single { it.id=="story0" }).index)
        send(ok)
        waitFor("tvKey('STATE').index===26")
    }

    @Test(timeout=65000) fun butterflyPreview() = book(builtInLessons().single { it.id=="butterfly" }) {
        val ok=KeyEvent.KEYCODE_DPAD_CENTER
        val down=KeyEvent.KEYCODE_DPAD_DOWN
        val back=KeyEvent.KEYCODE_BACK
        val right=KeyEvent.KEYCODE_DPAD_RIGHT
        waitFor("document.querySelector('#chapter').textContent==='蝴蝶' && document.querySelector('#valley').naturalWidth>0 && document.querySelector('#flowers').naturalWidth>0")
        capture("butterfly-scene")
        send(down,down)
        waitFor("document.querySelector('#depth').classList.contains('tv-point')")
        send(ok)
        waitFor("document.querySelector('#depth').getAttribute('aria-pressed')==='false'")
        send(back,right)
        waitFor("tvKey('STATE').index===1 && document.querySelector('#chapter').textContent==='风车'")
        send(back)
        waitFor("true","missing")
        capture("butterfly-home")
        send(ok)
        waitFor("tvKey('STATE').index===1 && document.querySelector('#depth').getAttribute('aria-pressed')==='false'")
        send(right)
        waitFor("tvKey('STATE').index===2 && document.querySelector('#chapter').textContent==='花朵'")
        send(KeyEvent.KEYCODE_DPAD_UP)
        waitFor("tvKey('STATE').mode==='tools' && !document.querySelector('#tv-panel').textContent.includes('授课设置')")
        send(ok)
        waitFor("tvKey('STATE').mode==='directory' && document.querySelectorAll('#tv-panel .tv-item').length===3")
    }
}
