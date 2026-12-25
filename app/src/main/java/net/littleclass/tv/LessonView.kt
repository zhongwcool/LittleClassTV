package net.littleclass.tv

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.core.view.doOnLayout
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

/** Courses run on an intercepted origin without a JavaScript-to-native bridge.
 * Neither the download host nor the Android filesystem is exposed to the HTML. */
@SuppressLint("SetJavaScriptEnabled")
class LessonView(context:Context) : WebView(context) {
    private var initialized=false
    private var disposed=false
    private var report:(Int,Int)->Unit = {_,_->}
    private var navigate:(Int)->Unit = {}
    private var fail:(String)->Unit = {}
    private var interaction=false
    val acceptsRepeat get()=interaction

    fun start(lib:Library, lesson:Lesson, previous:Boolean, next:Boolean, onReady:()->Unit,
              error:(String)->Unit, go:(Int)->Unit) {
        navigate=go
        report={i,n->lib.save(lesson,i,n)}
        fail=error
        val mark=lib.bookmark(lesson)
        val host=if(lesson.url==null) "classroom" else lesson.id
        val url="https://$host.invalid/${lesson.id}.html"
        layoutParams=android.view.ViewGroup.LayoutParams(-1,-1)
        setBackgroundColor(0xff0a2627.toInt())
        isVerticalScrollBarEnabled=false
        isHorizontalScrollBarEnabled=false
        settings.apply {
            javaScriptEnabled=true
            domStorageEnabled=true
            useWideViewPort=true
            allowFileAccess=false
            allowContentAccess=false
            mediaPlaybackRequiresUserGesture=false
            blockNetworkLoads=true
            cacheMode=WebSettings.LOAD_NO_CACHE
            mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
            textZoom=100
        }
        val timeout=Runnable { if(!disposed && !initialized) fail("课件加载超时，请按返回键重新选课") }
        postDelayed(timeout,15000)
        webViewClient=object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view:WebView, request:WebResourceRequest)=true

            override fun shouldInterceptRequest(view:WebView, request:WebResourceRequest):WebResourceResponse {
                fun denied()=WebResourceResponse("text/plain","utf-8",403,"Blocked",emptyMap(),ByteArrayInputStream(byteArrayOf()))
                if(!request.isForMainFrame || request.url!=Uri.parse(url)) return denied()
                return try {
                    val raw=lib.stream(lesson).bufferedReader().use { it.readText() }
                    val html=adapt(raw, mark.resume>0, context.assets.open("tv/remote.css").bufferedReader().use {it.readText()})
                    val policy="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; "+
                        "img-src data: blob:; media-src data: blob:; font-src data:; form-action 'none'; base-uri 'none'; frame-src 'none'"
                    WebResourceResponse("text/html","utf-8",200,"OK",
                        mapOf("Cache-Control" to "no-store","Content-Security-Policy" to policy),
                        ByteArrayInputStream(html.toByteArray(StandardCharsets.UTF_8)))
                } catch (_:Exception) {
                    post { if(!disposed) fail("课件读取失败，请返回课程库更新课件") }
                    denied()
                }
            }
            override fun onPageFinished(view:WebView, loaded:String) {
                if(disposed || initialized || loaded!=url)return
                val remote=context.assets.open("tv/remote.js").bufferedReader().use {it.readText()}
                val params=JSONObject().put("resume",mark.resume).put("next",next)
                    .put("prev",previous).put("book",lesson.id)
                evaluateJavascript("($remote)($params)") { result ->
                    if(disposed) return@evaluateJavascript
                    if(result!="true") { fail("此课件不支持电视遥控，请按返回键选课");return@evaluateJavascript }
                    initialized=true
                    removeCallbacks(timeout)
                    onReady()
                    postDelayed({snapshot()},180)
                }
            }
        }
        doOnLayout { if(!disposed)loadUrl(url) }
    }

    // All three templates expose show() inside their own lexical lesson scope.
    // Only a local in-memory copy is adapted. Stored HTML is never overwritten.
    internal fun adapt(html:String, resume:Boolean, css:String):String {
        val marker="window.lessonPlayerReady.then(LessonPlayer=>{"
        val hook="""
            // Only the question shuffles use this reproducible sequence.
            const quizKey='order/'+location.pathname;
            let quizSeed=0;
            function newQuiz(reuse) {
              try {quizSeed=reuse ? Number(localStorage.getItem(quizKey)) : 0} catch {}
              if(!quizSeed) {
                quizSeed=1+Math.floor(Math.random()*2147483645);
                try {localStorage.setItem(quizKey,String(quizSeed))} catch {}
              }
            }
            newQuiz($resume);
            function quizRandom(){ quizSeed=quizSeed*16807%2147483647;return quizSeed/2147483647; }
            window.tvCourse={
              seek(i){ if(typeof show==='function') show(i, typeof position==='number'?true:{silent:true}) },
              stop(){ if(typeof stopSound==='function')stopSound();
                      else if(typeof stopAudio==='function')stopAudio();
                      else if(typeof stop==='function')stop() },
              remember(){
                if(typeof favorite!=='undefined') return {place:favorite.id};
                if(typeof answers!=='undefined') return {food:answers.food,like:answers.like,season:answers.season};
                return {};
              },
              restore(v){
                if(typeof favorite!=='undefined') favorite=places.find(p=>p.id===v.place)||favorite;
                if(typeof answers!=='undefined' && [0,1].includes(v.food) && typeof v.like==='boolean'
                  && [0,1,2,3].includes(v.season)) Object.assign(answers,v);
              }
            };
        """.trimIndent()
        val style="<style>$css</style>"
        val source = if (html.contains(marker)) html
            .replace("Math.random() * (i + 1)","quizRandom() * (i + 1)")
            .replace("Math.random()*(i+1)","quizRandom()*(i+1)")
            .replace("function restart() {","function restart() { newQuiz(false);")
            .replace("  deck = makeDeck();","  newQuiz(false); deck = makeDeck();")
            else html
        return source.replaceFirst("</head>",style+"</head>")
            .replaceFirst(marker,marker+hook)
            .replaceFirst("const web = ['https:','http:'].includes(page.protocol);", "const web = false;")
    }

    fun press(key:Key) {
        if(disposed)return
        if(!initialized) { if(key==Key.BACK) navigate(0); return }
        evaluateJavascript("window.tvKey && window.tvKey('${key.name}')") { result ->
            if(disposed)return@evaluateJavascript
            if(!handleState(result) && key==Key.BACK) navigate(0)
            else if(key==Key.OK)postDelayed({snapshot()},150)
        }
    }

    private fun snapshot() {
        if(initialized && !disposed) evaluateJavascript("window.tvKey('STATE')") { if(!disposed)handleState(it) }
    }

    private fun handleState(result:String?):Boolean {
        val state=runCatching {JSONObject(result.orEmpty())}.getOrNull() ?:return false
        interaction=state.optString("mode")!="teach"
        report(state.optInt("index",-1),state.optInt("count",0))
        when(state.optString("action")) {
            "leave" -> navigate(0)
            "prev" -> navigate(-1)
            "next" -> navigate(1)
        }
        return true
    }
    fun suspendAudio() {
        if(disposed)return
        if(initialized)evaluateJavascript("window.tvCourse?.stop()",null)
        onPause()
    }
    fun release() {
        disposed=true
        stopLoading()
        webViewClient=WebViewClient()
        destroy()
    }
}

@Composable
fun LessonScreen(library:Library, lesson:Lesson, previous:Boolean, next:Boolean,
                 ready:(LessonView)->Unit,navigate:(Int)->Unit) {
    var web by remember {mutableStateOf<LessonView?>(null)}
    var status by remember {mutableStateOf("正在打开  "+lesson.title)}
    val owner=LocalLifecycleOwner.current
    AndroidView(modifier=Modifier.fillMaxSize(),factory={ ctx ->
        LessonView(ctx).also { v ->
            web=v
            ready(v)
            v.start(library,lesson,previous,next,{status=""},{status=it},navigate)
        }
    },onRelease={it.release()})
    DisposableEffect(owner) {
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_PAUSE)web?.suspendAudio()
            if(event==Lifecycle.Event.ON_RESUME)web?.onResume()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {owner.lifecycle.removeObserver(observer)}
    }
    if(status.isNotEmpty()) Box(Modifier.fillMaxSize().background(Pine),contentAlignment=Alignment.Center) {
        Label(status,19,Milk,true)
    }
}
