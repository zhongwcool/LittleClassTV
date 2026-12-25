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

    /** Exercise real decoded images, both pages of each place and the wardrobe. */
    @Test(timeout=65000) fun fullFrameStory() = book(builtInLessons().first()) {
        assertFullFrame("#scenery > :last-child > img", listOf(0,1,3,5,7,9,11,18,43), checkSpots=true)
    }

    @Test(timeout=45000) fun fullFramePicnic() = book(builtInLessons().single { it.id=="story2" }) {
        assertFullFrame("#page .book > img", listOf(0,29))
    }

    private fun assertFullFrame(selector: String, pages: List<Int>, checkSpots: Boolean=false) {
        val isWide = eval("Math.abs(innerWidth*9-innerHeight*16)<=16") == "true"
        for (i in pages) {
            eval("tvCourse.seek($i)")
            waitFor("""
                (()=>{
                    const stage=document.getElementById('stage');
                    const img=stage.querySelector('$selector');
                    if(!img || !img.complete || !img.naturalWidth) return false;
                    const r=stage.getBoundingClientRect(), b=img.getBoundingClientRect();
                    const near=(a,b)=>Math.abs(a-b)<1.1;
                    return img.naturalWidth*9===img.naturalHeight*16 &&
                      getComputedStyle(img).objectFit==='contain' &&
                      near(r.width,r.height*16/9) &&
                      near(b.left,r.left) && near(b.top,r.top) &&
                      near(b.right,r.right) && near(b.bottom,r.bottom) &&
                      (!$isWide || (near(r.width,innerWidth)&&near(r.height,innerHeight)));
                })()
            """.trimIndent())
            if(checkSpots && i in 1..11) {
                eval("tvKey('DOWN')")
                waitFor("!!document.querySelector('.spot.tv-point')")
                eval("tvKey('OK')")
                waitFor("!!document.querySelector('.spot.found')")
                eval("tvKey('BACK')")
            }
        }
    }

    // Keep the focus ring independent of lesson coordinates, including during
    // the first frame of word reveal and when focus leaves a large picture.
    private fun assertStablePoint(item: Lesson) {
        val flower = item.id == "story0"
        if (!flower && item.id != "story1") return
        eval("tvCourse.seek(" + (if (flower) 7 else 1) + ")")
        SystemClock.sleep(1000)
        val selector = if (flower) "[data-spot=flower]" else ".story-listen"
        waitFor("!!document.querySelector('$selector')")
        eval("""
            (() => {
                const button = document.querySelector('$selector');
                const visual = button.querySelector('i') || button;
                const center = () => {
                    const r = visual.getBoundingClientRect();
                    return [r.left + r.width/2, r.top + r.height/2];
                };
                const [x,y] = center();
                let max = 0;
                window.stability = {done:false};
                function sample() {
                    const [u,v] = center();
                    max = Math.max(max, Math.abs(x-u), Math.abs(y-v));
                }
                tvKey('DOWN');
                for(let n=0; n<6 && !button.classList.contains('tv-point'); n++) tvKey('RIGHT');
                const focused = button.classList.contains('tv-point');
                sample();
                tvKey('OK');
                const revealed = !$flower || button.textContent.trim()==='flower';
                sample();
                const started=performance.now();
                function measure() {
                    sample();
                    if(performance.now()-started < 600) return requestAnimationFrame(measure);
                    if ($flower) { tvKey('OK'); sample(); }
                    tvKey('BACK');
                    sample();
                    window.stability = {done:true,focused,revealed,max};
                }
                requestAnimationFrame(measure);
            })()
        """.trimIndent())
        waitFor("window.stability?.done")
        assertEquals(item.id + " " + eval("window.stability"), "true",
            eval("stability.focused && stability.revealed && stability.max < 0.1"))
    }

    @Test(timeout=145000) fun allBuiltInLessons() {
        for(item in builtInLessons())book(item) {
            val total=item.pages
            val result=eval("""
                (()=>{
                    const problems=[];
                    const stage=document.getElementById('stage');
                    for(let index=0;index<$total;index++){
                        tvCourse.seek(index);
                        if(tvKey('STATE').index!==index||!stage.querySelector('button,img'))problems.push(index);
                        if(stage.dataset.frame==='16x9') {
                            const r=stage.getBoundingClientRect();
                            for (const el of stage.querySelectorAll('#actors button,.object-tap')) {
                                const b=el.getBoundingClientRect(), x=b.left+b.width/2, y=b.top+b.height/2;
                                if (b.width && (x<r.left || x>r.right || y<r.top || y>r.bottom))
                                    problems.push(index+':'+el.className);
                            }
                        }
                        tvKey('DOWN');
                        if(stage.querySelector('button[data-answer]')&&!stage.querySelector('.tv-point[data-answer]'))problems.push('answer'+index);
                        if(tvKey('STATE').mode==='pick') {
                            const hint=document.getElementById('tv-line').getBoundingClientRect();
                            const target=stage.querySelector('.ribbon,.mini-rail');
                            if(target && hint.bottom>target.getBoundingClientRect().top)
                                problems.push('covered caption '+index);
                            tvKey('BACK');
                        }
                    }
                    tvCourse.seek(0);
                    return problems;
                })()
            """.trimIndent())
            assertEquals(item.id,"[]",result)
            assertStablePoint(item)
        }
    }
    @Test(timeout=75000) fun remoteOnFirstStory() = book(builtInLessons().first()) {
        val ok=KeyEvent.KEYCODE_DPAD_CENTER
        val down=KeyEvent.KEYCODE_DPAD_DOWN
        val up=KeyEvent.KEYCODE_DPAD_UP
        val back=KeyEvent.KEYCODE_BACK
        val right=KeyEvent.KEYCODE_DPAD_RIGHT
        val left=KeyEvent.KEYCODE_DPAD_LEFT
        eval("""
          (()=>{ const play=HTMLMediaElement.prototype.play;
           window.played=0;
           HTMLMediaElement.prototype.play=function(){
             const out=play.call(this);
             out.then(()=>window.played++,()=>{});
             return out;
           };
          })()
        """.trimIndent())
        send(ok)
        waitFor("tvKey('STATE').index===1")
        waitFor("played>0")
        val before=eval("played")
        send(ok)
        waitFor("played>$before")
        send(down)
        waitFor("!!document.querySelector('.tv-point.spot')")
        send(ok,back)
        waitFor("tvKey('STATE').mode==='teach'")
        send(up,ok)
        waitFor("tvKey('STATE').mode==='directory'")
        send(left,down,down,ok)
        waitFor("tvKey('STATE').index===26")
        send(down,right)
        waitFor("document.querySelectorAll('[data-answer]')[1].classList.contains('tv-point')")
        val choices=eval("Array.from(document.querySelectorAll('[data-answer]'),b=>b.dataset.answer)")
        send(back,back)
        waitFor("true","missing")
        assertEquals(26,library.bookmark(builtInLessons().first()).index)
        send(ok)
        waitFor("tvKey('STATE').index===26")
        assertEquals(choices,eval("Array.from(document.querySelectorAll('[data-answer]'),b=>b.dataset.answer)"))
        send(down)
        for (i in 0..3) {
            send(ok)
            SystemClock.sleep(120)
            if(eval("tvKey('STATE').index")=="27")break
            send(right)
        }
        waitFor("tvKey('STATE').index===27&&tvKey('STATE').mode==='teach'")
        send(up,right,ok)
        waitFor("tvKey('STATE').index===42")
        send(left)
        waitFor("tvKey('STATE').index===27")
        send(up,right,right,ok)
        waitFor("tvKey('STATE').mode==='preferences'")
        send(ok)
        waitFor("tvKey('STATE').mode==='voice'&&document.querySelectorAll('#tv-panel .tv-item').length===4")
        val voice=eval("document.getElementById('toolbar').dataset.voice")
        send(down,ok)
        waitFor("tvKey('STATE').mode==='preferences'")
        assertNotEquals(voice,eval("document.getElementById('toolbar').dataset.voice"))
        send(ok,up,ok)
        waitFor("document.getElementById('toolbar').dataset.voice===$voice")
        send(right,ok)
        waitFor("tvKey('STATE').mode==='volume'")
        val original=eval("document.querySelector('#volume-panel input').value")
        send(right)
        waitFor("Number(document.querySelector('#volume-panel input').value)>0")
        eval("(()=>{const el=document.querySelector('#volume-panel input');el.value=$original;el.dispatchEvent(new Event('input'))})()")
        send(back,back,back)
        waitFor("tvKey('STATE').mode==='teach'")
        send(up,right,right,right,right,ok)
        waitFor("typeof tvKey==='function' && tvKey('STATE').count===48")
        send(up,ok)
        waitFor("tvKey('STATE').mode==='directory'")
        send(right,down,ok)
        waitFor("!!document.querySelector('[data-add]')")
        send(down,ok)
        waitFor("!!document.querySelector('[data-added=true]')")
    }
}
