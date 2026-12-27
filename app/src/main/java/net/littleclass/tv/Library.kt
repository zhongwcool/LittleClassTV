package net.littleclass.tv

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class Lesson(
    val id: String, val title: String, val english: String, val topic: String,
    val pages: Int, val artwork: Int, val thumbnail: Int, val url: String? = null,
    val cover: String? = null, val hero: String? = null, val revision: Int = 0,
    val isGuide: Boolean = false, val isExample: Boolean = false
)

data class Course(
    val id: String, val title: String, val subject: String, val stage: String,
    val description: String, val cover: String?, val lessons: List<Lesson>, val offlineOnly: Boolean = false,
    val source: String? = null
) {
    val sourceLabel get() = source?.removePrefix("https://") ?: "内置"
}

private const val BUILT_IN_ID = "builtin"

fun builtInCourse() = Course(BUILT_IN_ID, "使用指南", "入门", "",
    "看图学选课和订阅，跟小狐狸试试点读和答题，再跟着蝴蝶体验景深和视差。",
    null, builtInLessons())

data class Bookmark(val index: Int, val count: Int, val done: Boolean = count > 1 && index == count - 1) {
    val resume get() = if (done) 0 else index
}

fun builtInLessons() = listOf(
    Lesson("remote", "遥控器使用", "", "选课   ·   翻页   ·   点读",
        3, R.drawable.guide_remote, R.drawable.guide_remote, isGuide = true),
    Lesson("subscription", "课程订阅", "", "进入课程市场   ·   选课   ·   确认订阅",
        3, R.drawable.guide_subscription, R.drawable.guide_subscription, isGuide = true),
    Lesson("story0", "小小探险家", "Foxy’s Big Trip", "地点与衣物   ·   I like … best.",
        44, R.drawable.story0, R.drawable.scene0, isExample = true),
    Lesson("butterfly", "新课件技术预览", "", "田野里的英语   ·   景深、视差与振翅动画",
        3, R.drawable.butterfly, R.drawable.butterfly, isExample = true)
)

internal const val DEFAULT_SOURCE = "https://47.100.194.111"

fun normalizeAddress(raw: String): String {
    val s = raw.trim().trimEnd('/')
    val u = (if ("://" in s) s else "https://$s").toHttpUrlOrNull()
        ?: throw IllegalArgumentException("请输入服务器地址")
    require(u.isHttps && u.username.isEmpty() && u.password.isEmpty() &&
        u.query == null && u.fragment == null && u.encodedPath == "/") {
        "请填写 HTTPS 站点根地址，无需加课程路径"
    }
    return u.toString().trimEnd('/')
}

private fun uniqueKey(value: String) = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

class Library(private val context: Context, private val transport: OkHttpClient? = null) {
    val localSource = context.getString(R.string.local_course_source).takeIf { it.isNotBlank() }
    private val prefs = context.getSharedPreferences("library",Context.MODE_PRIVATE)
    private val client by lazy {
        transport ?: OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(8,TimeUnit.SECONDS).callTimeout(40,TimeUnit.SECONDS).build()
    }
    private fun storedList(key: String): List<String>? {
        val raw = prefs.getString(key,null) ?: return null
        return runCatching {
            val items = JSONArray(raw)
            List(items.length()) { items.getString(it) }.distinct()
        }.getOrNull()
    }

    // A saved empty list means the user removed the last source.
    val sources: List<String>
        get() {
            val addresses = storedList("courseSources")
                ?: listOf(DEFAULT_SOURCE, prefs.getString("site",null).orEmpty())
            return addresses.mapNotNull { runCatching { normalizeAddress(it) }.getOrNull() }.distinct()
        }

    private fun saveSources(next: List<String>) {
        prefs.edit().putString("courseSources", JSONArray(next).toString()).apply()
    }

    fun removeSource(site: String) = saveSources(sources - site)

    var last: String
        get() = prefs.getString("last",null).orEmpty()
        set(value) { prefs.edit().putString("last",value).apply() }

    fun recentId(course: Course) = prefs.getString("recent."+course.id,null)
    fun recordStudy(course: Course, lesson: Lesson) {
        prefs.edit().putString("last",lesson.id).putString("recent."+course.id,lesson.id).apply()
    }

    private val completionChanges = mutableStateMapOf<String,Boolean>()

    fun bookmark(lesson: Lesson): Bookmark {
        val count = if(lesson.pages>0 && !needsDownload(lesson)) lesson.pages
            else prefs.getInt(lesson.id+".count",lesson.pages)
        // The earlier six-page guides have different steps at the same page numbers.
        val index = if (lesson.isGuide && prefs.getInt(lesson.id+".count",lesson.pages) != lesson.pages) 0
            else prefs.getInt(lesson.id,0).coerceIn(0,(count-1).coerceAtLeast(0))
        val progress = Bookmark(index,count)
        val done = completionChanges[lesson.id] ?: prefs.getBoolean(lesson.id+".done",progress.done)
        return progress.copy(done=done)
    }

    fun setCompleted(lesson: Lesson, done: Boolean) {
        prefs.edit().putBoolean(lesson.id+".done",done).apply()
        completionChanges[lesson.id]=done
    }

    // Remote IDs already include the origin. Keep one subscription order, including
    // IDs hidden by source removal, so re-adding a source restores its courses.
    fun subscriptions(catalog: List<Course>): List<String> {
        // The guide is always available, even if the previous built-in was unsubscribed.
        storedList("subscriptionOrder")?.let { return it - BUILT_IN_ID }
        val active = prefs.getString("site", "").orEmpty()
        val previous = storedList("subscriptions." + uniqueKey(active))
        val initial = previous ?: catalog.filter { c ->
            c.lessons.any { cached(it) || it.id==last }
        }.map { it.id }
        // Older versions saved separate subscriptions per origin.
        val others = prefs.all.keys.filter { it.startsWith("subscriptions.") }
            .flatMap { storedList(it).orEmpty() }
        return ((initial + others).distinct() - BUILT_IN_ID).also { saveSubscriptions(it) }
    }

    fun saveSubscriptions(ids: List<String>) {
        prefs.edit().putString("subscriptionOrder", JSONArray(ids.distinct() - BUILT_IN_ID).toString()).apply()
    }

    fun selectedId(course: Course) = prefs.getString("focus."+course.id,null)
    fun rememberSelection(course: Course, lesson: Lesson) {
        prefs.edit().putString("focus."+course.id,lesson.id).apply()
    }
    fun save(lesson: Lesson, index: Int, count: Int) {
        if (count in 1..9999 && index in 0 until count) {
            val edit = prefs.edit().putInt(lesson.id,index).putInt(lesson.id+".count",count)
            // After undoing completion, reaching the last page again can complete the lesson.
            val key = lesson.id+".done"
            if (!prefs.getBoolean(key,true) && index != prefs.getInt(lesson.id,-1)) {
                edit.remove(key)
                completionChanges.remove(lesson.id)
            }
            edit.apply()
        }
    }

    private fun local(id: String) = File(context.filesDir,"$id.html")
    fun cached(lesson: Lesson) = lesson.url == null || local(lesson.id).isFile
    fun stream(lesson: Lesson): InputStream {
        if (lesson.url != null) return AtomicFile(local(lesson.id)).openRead()
        val content = context.assets.open("lessons/${lesson.id}.html")
        if (!lesson.isGuide) return content
        // Inline only the packaged guides' screenshots so WebView still blocks all subrequests.
        val pages = content.bufferedReader().use { it.readText() }
            .replace(Regex("""guide/[a-z-]+\.webp""")) { match ->
                val bytes = context.assets.open(match.value).use { it.readBytes() }
                "data:image/webp;base64," + Base64.encodeToString(bytes,Base64.NO_WRAP)
            }
        return context.assets.open("tv/guide.html").bufferedReader().use { it.readText() }
            .replace("<!--title-->",lesson.title)
            .replace("<!--pages-->",pages).byteInputStream()
    }

    private fun request(url: String, limit: Int): ByteArray {
        return client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.code in listOf(401,403)) throw IOException("服务器未授权这台电视访问课程")
            if (!response.isSuccessful) throw IOException("获取课程失败，服务器返回 ${response.code}")
            val body = response.body
            require(body.contentLength() <= limit) { "课件超过大小限制" }
            val source = body.source()
            require(!source.request(limit.toLong()+1)) { "课件超过大小限制" }
            source.readByteArray()
        }
    }

    private fun identifier(obj: JSONObject): String {
        val id = obj.text("code").ifBlank { obj.getString("id") }
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,100}"))) { "课程编号无效" }
        return id
    }

    private fun parse(site: String, rows: JSONArray, offline: Boolean = false): List<Course> {
        fun JSONObject.image(field: String): String? {
            val path = text(field)
            return if (path.matches(Regex("/images/[a-zA-Z0-9_-]+[.](png|jpe?g|webp|gif)", RegexOption.IGNORE_CASE)))
                site + path else null
        }
        return buildList {
            for(i in 0 until rows.length()) {
                val course = rows.getJSONObject(i)
                val items = course.getJSONArray("lessons")
                if (items.length()==0 || !course.optBoolean("published",true)) continue
                val base = "$site/api/courses/${identifier(course)}"
                val title = course.getString("title")
                val cover = course.image("cover")
                val lessons = List(items.length()) { j ->
                    val item = items.getJSONObject(j)
                    val url = "$base/lessons/${identifier(item)}"
                    val card = item.image("cover")
                    val hero = item.image("hero")
                    Lesson("web"+uniqueKey(url),item.getString("title"),item.text("subtitle"),
                        item.text("description").ifBlank { title },
                        item.optInt("pageCount").coerceIn(0,9999),0,0,url,
                        card ?: hero ?: cover,hero ?: card ?: cover,item.optInt("revision"))
                }.distinctBy { it.id }.filter { !offline || cached(it) }
                if (lessons.isEmpty()) continue
                add(Course("course"+uniqueKey(base),title,course.text("subject").ifBlank { "综合" },
                    course.text("stage"),course.text("description"),
                    cover ?: lessons.firstNotNullOfOrNull { it.cover },lessons,offline,site))
            }
        }.distinctBy { it.id }
    }

    private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key).trim()

    private fun manifest(site: String) = File(context.filesDir,"list-"+uniqueKey(site))
    private fun saved(site: String) = runCatching {
        JSONObject(AtomicFile(manifest(site)).readFully().decodeToString())
    }.getOrNull()

    fun offlineCourses(): List<Course> = sources.flatMap { site ->
        runCatching {
            val data = saved(site) ?: return@flatMap emptyList()
            parse(site,data.getJSONArray("courses")) + parse(site,data.optJSONArray("offline") ?: JSONArray(),true)
        }.getOrDefault(emptyList())
    }

    suspend fun syncCourses(raw: String): List<Course> {
        val site = normalizeAddress(raw)
        val courses = withContext(Dispatchers.IO) { fetchCourses(site) }
        // Register only after the response has been validated and saved.
        if (site !in sources) saveSources(sources + site)
        return courses
    }

    private fun fetchCourses(site: String): List<Course> {
        val bytes = request("$site/api/courses",8*1024*1024)
        val fresh = JSONObject(bytes.decodeToString()).getJSONArray("courses")
        val result = parse(site,fresh)
        // Keep an offline shelf for previously downloaded subscriptions missing from a
        // successful refresh. Never import this private list from a network response.
        val retained = JSONArray()
        val old = saved(site)
        val available = result.mapTo(mutableSetOf()) { it.id }
        val subscribed = (storedList("subscriptionOrder") ?: storedList("subscriptions."+uniqueKey(site)))?.toSet()
        if(old!=null) for(key in listOf("courses","offline")) {
            val rows=old.optJSONArray(key) ?: continue
            for(i in 0 until rows.length()) {
                val course=rows.getJSONObject(i)
                val id="course"+uniqueKey("$site/api/courses/${identifier(course)}")
                if ((subscribed==null || id in subscribed) && available.add(id)) retained.put(course)
            }
        }
        val offline=parse(site,retained,true)
        val data=JSONObject().put("courses",fresh).put("offline",retained)
        write(manifest(site),data.toString().encodeToByteArray())
        return result+offline
    }

    fun needsDownload(lesson: Lesson) = !cached(lesson) || (lesson.url != null && lesson.revision > 0 &&
        prefs.getInt("revision."+lesson.id,0) != lesson.revision)

    private val lessonLock = Mutex()
    suspend fun download(lesson: Lesson, force: Boolean = true) = withContext(Dispatchers.IO) {
        lessonLock.withLock {
            if (!force && !needsDownload(lesson)) return@withLock
            // Allow room for the signed player injected into a 20 MiB upload.
            val bytes = request(requireNotNull(lesson.url),21*1024*1024)
            require(isPlayerDocument(bytes.decodeToString())) { "这份文件不是兼容的独立课件，已保留原文件" }
            write(local(lesson.id),bytes)
            prefs.edit().putInt("revision."+lesson.id,lesson.revision).apply()
        }
    }

    // Keep only sampled bitmaps in RAM. The image bed gives each replacement a new path.
    private val images = object: LruCache<String, Bitmap>(16*1024*1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val imageLocks = Array(3) { Mutex() }
    suspend fun saveArt(course: Course) = withContext(Dispatchers.IO) {
        val urls = course.lessons.flatMap { listOfNotNull(it.cover,it.hero) } + listOfNotNull(course.cover)
        for (url in urls.distinct()) {
            val id=uniqueKey(url)
            imageLocks[(id.hashCode() and Int.MAX_VALUE) % imageLocks.size].withLock {
                val file=File(context.cacheDir,"art-$id")
                if (!file.exists()) try {
                    write(file,request(url,1024*1024))
                } catch (_: IOException) { /* A missing picture must not block playback. */ }
                catch (_: IllegalArgumentException) { /* Oversize artwork falls back to the course tile. */ }
            }
        }
    }

    suspend fun image(url: String, large: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val id = uniqueKey(url)
        val key = "$id-$large"
        imageLocks[(id.hashCode() and Int.MAX_VALUE) % imageLocks.size].withLock {
            images.get(key)?.let { return@withLock it }
            val file = File(context.cacheDir,"art-$id")
            val bytes = if (file.exists()) file.readBytes() else request(url,1024*1024)
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds=true }
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
            if (opts.outWidth !in 1..8192 || opts.outHeight !in 1..8192) return@withLock null
            opts.inJustDecodeBounds=false
            val limit = if (large) 2048 else 768
            opts.inSampleSize=1
            while (maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize > limit) opts.inSampleSize *= 2
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)?.also {
                images.put(key,it)
                if (!file.exists()) runCatching { write(file,bytes) }
            }
        }
    }

    private fun write(file: File, bytes: ByteArray) {
        val target = AtomicFile(file)
        val output = target.startWrite()
        try {
            output.write(bytes)
            target.finishWrite(output)
        } catch(e: Exception) {
            target.failWrite(output)
            throw e
        }
    }
}

fun isPlayerDocument(text: String) = "<html" in text && "id=\"stage\"" in text &&
    "id=\"toolbar\"" in text && "LessonPlayer.mount(" in text && "</html>" in text
