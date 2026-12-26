package net.littleclass.tv

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import androidx.compose.runtime.*
import kotlinx.coroutines.*

internal const val LESSONS_PER_ROW = 3

internal fun lessonRowStart(anchor: Int, selected: Int, count: Int): Int {
    val lastStart = (count - LESSONS_PER_ROW).coerceAtLeast(0)
    return anchor.coerceIn((selected - LESSONS_PER_ROW + 1).coerceAtLeast(0), minOf(selected, lastStart))
}

internal enum class Focus { NAV, ROWS, FILTERS, MARKET, DETAIL, REMOVE, SOURCES, REMOVE_SOURCE }
internal enum class Tab(val label: String) {
    HOME("我的课程"), MARKET("课程市场"), SOURCES("课程源"), HELP("遥控说明")
}
internal enum class SourceCommand(val label: String) {
    ADD("添加课程源"), LOCAL("添加本地源"), REFRESH("全部刷新")
}

/** One remote cursor per course. Only this device knows which courses were chosen. */
@Stable
internal class CourseHub(
    val library: Library, private val scope: CoroutineScope,
    private val launch: (Lesson,Course)->Unit, private val exit: ()->Unit
) {
    private val local = builtInCourse()
    private var catalog by mutableStateOf(emptyList<Course>())
    private var ids by mutableStateOf(emptyList<String>())
    val rows by derivedStateOf { ids.mapNotNull(catalog.associateBy { it.id }::get) + local }
    private val visible by derivedStateOf { catalog.filter { !it.offlineOnly || subscribed(it) } + local }
    val filters by derivedStateOf { listOf("全部") + visible.map { it.subject }.distinct().filter { it!="全部" } }
    var filter by mutableIntStateOf(0)
        private set
    val market by derivedStateOf {
        if (filter==0) visible else visible.filter { it.subject==filters.getOrNull(filter) }
    }
    var focus by mutableStateOf(Focus.ROWS)
        private set
    var tab by mutableStateOf(Tab.HOME)
        private set
    var browsing by mutableStateOf(false)
        private set
    var row by mutableIntStateOf(0)
        private set
    var card by mutableIntStateOf(0)
        private set
    var action by mutableIntStateOf(0)
        private set
    var confirm by mutableStateOf(false)
        private set
    var sources by mutableStateOf(library.sources)
        private set
    val sourceCommands by derivedStateOf {
        buildList {
            add(SourceCommand.ADD)
            if (library.localSource?.let { it !in sources } == true) add(SourceCommand.LOCAL)
            if (sources.isNotEmpty()) add(SourceCommand.REFRESH)
        }
    }
    var sourceRow by mutableIntStateOf(-1)
        private set
    var sourceAction by mutableIntStateOf(0)
        private set
    var status by mutableStateOf("")
        private set
    var saving by mutableStateOf("")
        private set
    private val copies = mutableStateMapOf<String,Boolean>()
    private val cursors = mutableStateMapOf<String,Int>()
    private val anchors = mutableStateMapOf<String,Int>()
    private var saveJob: Job? = null
    private var notice: Job? = null
    private var opening: Job? = null
    private var artJob: Job? = null
    private var playing = false

    init {
        load(library.offlineCourses(),library.last)
    }

    private fun load(next: List<Course>, preferred: String?) {
        val staying = rows.getOrNull(row)?.id
        val previous = (catalog + local).associate { it.id to it.lessons.getOrNull(cursors[it.id] ?: -1)?.id }
        val previousMarket = market.getOrNull(card)?.takeIf { browsing || it != local }?.id
        val subject = filters.getOrNull(filter)
        catalog = next
        ids = library.subscriptions(next)
        for (course in next + local) {
            course.lessons.forEach { copies[it.id]=library.cached(it) }
            val latest = library.recentId(course) ?: library.last
            val pos = course.lessons.indexOfFirst { it.id==preferred }.takeIf { it>=0 }
                ?: course.lessons.indexOfFirst { it.id==latest }
            anchors[course.id] = pos.coerceAtLeast(0)
            val wanted = previous[course.id] ?: course.lessons.getOrNull(pos)?.id ?: library.selectedId(course)
            cursors[course.id] = course.lessons.indexOfFirst { it.id==wanted }.coerceAtLeast(0)
        }
        row = rows.indexOfFirst { c -> if(preferred!=null) c.lessons.any { it.id==preferred } else c.id==staying }
            .coerceAtLeast(0)
        filter = filters.indexOf(subject).coerceAtLeast(0)
        card = market.indexOfFirst { it.id==previousMarket }.coerceAtLeast(0)
        if (focus in listOf(Focus.REMOVE,Focus.DETAIL) && market.getOrNull(card)?.id!=previousMarket) focus=Focus.MARKET
        if (focus==Focus.DETAIL) action=action.coerceAtMost(actions(market[card]).lastIndex)
    }

    fun index(c: Course) = cursors[c.id] ?: 0
    fun firstVisible(c: Course) = lessonRowStart(anchors[c.id] ?: 0,index(c),c.lessons.size)
    fun subscribed(c: Course) = c.id in ids
    fun cached(lesson: Lesson) = copies[lesson.id]==true
    fun downloaded(c: Course) = c.lessons.count { cached(it) }

    private fun message(value: String) {
        notice?.cancel()
        status=value
        notice=scope.launch { delay(4200);status="" }
    }

    private val syncing = mutableStateMapOf<String, Job>()
    private val unavailable = mutableStateMapOf<String, Boolean>()
    val busy get() = syncing.isNotEmpty()

    fun sourceStatus(site: String): String {
        val count = catalog.count { it.source == site && !it.offlineOnly }
        return when {
            site in syncing -> "刷新中…"
            site in unavailable -> "暂不可用 · 已缓存 $count 门"
            else -> "$count 门课程"
        }
    }

    fun syncAll() {
        for (site in sources) sync(site)
    }

    fun addSource(raw: String) {
        val site = try { normalizeAddress(raw) } catch (e: IllegalArgumentException) {
            message(e.message ?: "请检查课程源地址")
            return
        }
        if (site in sources || site in syncing) {
            message("该课程源已添加或正在验证")
            return
        }
        sync(site, adding=true)
    }

    private fun sync(site: String, adding: Boolean = false) {
        if (site in syncing) return
        val job = scope.launch(start=CoroutineStart.LAZY) {
            try {
                val courses = library.syncCourses(site)
                unavailable.remove(site)
                sources = library.sources
                val groups = catalog.groupBy { it.source }
                load(sources.flatMap { if (it==site) courses else groups[it].orEmpty() },null)
                if (adding) {
                    if (focus==Focus.SOURCES) {
                        sourceRow = sources.indexOf(site)
                        sourceAction = 0
                    }
                    message("已添加 ${site.removePrefix("https://")} · ${courses.count { !it.offlineOnly }} 门课程")
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (adding && site==library.localSource) message("本地源连接失败，请检查 Docker 服务和 ADB 端口转发")
                else if (adding) message("添加失败，请检查 HTTPS 地址和课程接口")
                else unavailable[site] = true
                return@launch
            } finally {
                syncing.remove(site)
            }
            downloadRows()
        }
        syncing[site] = job
        job.start()
    }

    fun manageSource(context: Context, row: Int, column: Int) {
        sourceRow = row
        sourceAction = column
        if (row < 0) {
            when (sourceCommands.getOrNull(column)) {
                SourceCommand.REFRESH -> return syncAll()
                SourceCommand.LOCAL -> return addSource(requireNotNull(library.localSource))
                SourceCommand.ADD -> Unit
                null -> return
            }
            val edit=EditText(context).apply {
                inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                setSingleLine()
                hint="https://"
            }
            AlertDialog.Builder(context).setTitle("添加课程源")
                .setMessage("输入 HTTPS 地址，可包含端口。只添加你信任的课程源。")
                .setView(edit)
                .setPositiveButton("添加") {_,_-> addSource(edit.text.toString())}
                .setNegativeButton("取消",null).show()
            return
        }
        val site=sources.getOrNull(row) ?: return
        if (column==0) sync(site) else {
            confirm=false
            focus=Focus.REMOVE_SOURCE
        }
    }

    fun decideSource(remove: Boolean) {
        if (remove) {
            val site = sources[sourceRow]
            syncing.remove(site)?.cancel()
            unavailable.remove(site)
            library.removeSource(site)
            sources=library.sources
            load(catalog.filterNot { it.source==site },null)
            sourceRow=sourceRow.coerceAtMost(sources.lastIndex)
            sourceAction=0
            downloadRows()
            message("已移除课程源，重新添加可恢复订阅")
        }
        focus=Focus.SOURCES
    }

    private fun downloadRows(force: Course? = null) {
        saveJob?.cancel()
        val selected=rows.filterNot { course ->
            course==local || course.offlineOnly || (course.id!=force?.id && course.source?.let { it in syncing || it in unavailable }==true)
        }.sortedBy { it.id != force?.id }
        artJob?.cancel()
        artJob=scope.launch { selected.forEach { library.saveArt(it) } }
        saving=""
        saveJob=scope.launch {
            var failed=0
            for (course in selected) {
                val refresh=course.id==force?.id
                for ((i,lesson) in course.lessons.withIndex()) {
                    ensureActive()
                    if (lesson.url==null || (!refresh && !library.needsDownload(lesson))) continue
                    saving="正在保存 ${course.title}  ${i+1}/${course.lessons.size}"
                    try {
                        library.download(lesson,refresh)
                        copies[lesson.id]=true
                    } catch (e: CancellationException) { throw e }
                    catch (_:Exception) { failed++ }
                }
            }
            saving=""
            if (failed>0) message("$failed 份课件下载失败，已保留原文件，可在课程详情重试")
            else if (force!=null) message("课件已更新，可离线播放")
        }
    }

    fun select(c: Course, pos: Int) {
        if(pos !in c.lessons.indices) return
        cursors[c.id]=pos
        library.rememberSelection(c,c.lessons[pos])
    }

    fun returned(lesson: Lesson) {
        playing=false
        rows.firstOrNull { c -> c.lessons.any { it.id==lesson.id } }?.let { course ->
            row=rows.indexOf(course)
            val pos=course.lessons.indexOfFirst { it.id==lesson.id }
            anchors[course.id]=pos
            select(course,pos)
        }
    }

    fun swiped(c: Course, pos: Int) {
        if (focus!=Focus.ROWS || pos !in c.lessons.indices) return
        anchors[c.id]=pos
        showHome(c)
        select(c,pos)
    }

    fun toggleCompleted(c: Course, pos: Int) {
        if (opening?.isActive==true || playing || focus!=Focus.ROWS) return
        val lesson=c.lessons.getOrNull(pos) ?: return
        showHome(c)
        select(c,pos)
        library.setCompleted(lesson,!library.bookmark(lesson).done)
    }

    fun activate(c: Course, pos: Int) {
        if (opening?.isActive==true || playing) return
        select(c,pos)
        val lesson=c.lessons[pos]
        fun start() {
            playing=true
            launch(lesson,c)
        }
        if (library.cached(lesson)) return start()
        message("正在下载 ${lesson.title}…")
        opening=scope.launch {
            try {
                library.download(lesson,false)
                copies[lesson.id]=true
                status=""
                start()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message("暂时无法下载此课件，请检查网络或重新同步") }
        }
    }

    fun showHome(c: Course?=null) {
        browsing=false
        tab=Tab.HOME
        if (c!=null) row=rows.indexOfFirst { it.id==c.id }.coerceAtLeast(0)
        focus=Focus.ROWS
    }
    private fun showMarket() {
        browsing=true
        tab=Tab.MARKET
        focus=Focus.MARKET
    }

    fun navigate(target: Tab) {
        tab=target
        when(target) {
            Tab.HOME -> showHome()
            Tab.MARKET -> showMarket()
            Tab.SOURCES -> { sourceRow=-1;sourceAction=0;focus=Focus.SOURCES }
            Tab.HELP -> {
                opening?.cancel()
                status=""
                select(local,0)
                showHome(local)
            }
        }
    }
    fun chooseFilter(i: Int) { filter=i;card=0;focus=Focus.FILTERS }
    fun detail(i: Int) {
        if (i !in market.indices) return
        card=i
        action=0
        focus=Focus.DETAIL
    }
    fun pick(c: Course, i: Int) {
        val launchNow = focus==Focus.ROWS && rows.getOrNull(row)==c && index(c)==i
        showHome(c)
        if (launchNow) activate(c,i) else select(c,i)
    }
    fun actions(c: Course) = when {
        c==local -> listOf("进入课程")
        !subscribed(c) -> listOf("订阅课程")
        c.offlineOnly -> listOf("进入课程","取消订阅")
        else -> listOf("进入课程","取消订阅","更新课件")
    }
    private fun change(c: Course, add: Boolean) {
        val old = rows.getOrNull(row)
        ids = if(add) (ids+c.id).distinct() else ids-c.id
        library.saveSubscriptions(ids)
        row=rows.indexOf(old).coerceAtLeast(0)
        action=0
        if(add) showHome(c) else {
            if(c.offlineOnly) { filter=0;card=0 }
            focus=Focus.MARKET
        }
        message(if(add) "已订阅「${c.title}」，仅保存在本机" else "已取消订阅，保留课件和学习进度")
        downloadRows()
    }

    fun doAction(i: Int) {
        val c=market[card]
        if (i !in actions(c).indices) return
        when(i) {
            0 -> if(c==local || subscribed(c)) showHome(c) else change(c,true)
            1 -> {confirm=false;focus=Focus.REMOVE}
            2 -> downloadRows(c)
        }
    }
    fun decide(remove: Boolean) {
        if(remove) change(market[card],false) else focus=Focus.DETAIL
    }

    fun key(k: Key, context: Context) {
        if(opening?.isActive==true) {
            if(k==Key.BACK){opening?.cancel();status=""}
            return
        }
        val step=when(k){ Key.LEFT -> -1;Key.RIGHT -> 1;else -> 0 }
        val ok=k==Key.OK || k==Key.PLAY
        when(focus) {
            Focus.NAV -> when {
                ok -> navigate(tab)
                k==Key.DOWN -> focus=if(browsing) Focus.FILTERS else Focus.ROWS
                k==Key.BACK -> if(browsing) showHome() else exit()
                else -> tab=Tab.entries[(tab.ordinal+step).coerceIn(0,Tab.entries.lastIndex)]
            }
            Focus.ROWS -> {
                val c=rows.getOrNull(row) ?: return
                when {
                    ok -> activate(c,index(c))
                    k==Key.DOWN -> row=(row+1).coerceAtMost(rows.lastIndex)
                    k==Key.UP && row>0 -> row--
                    k==Key.UP || k==Key.BACK -> { tab=Tab.MARKET;focus=Focus.NAV }
                    else -> select(c,index(c)+step)
                }
            }
            Focus.FILTERS -> when {
                k==Key.UP -> focus=Focus.NAV
                k==Key.BACK -> showHome()
                ok || k==Key.DOWN -> focus=Focus.MARKET
                else -> chooseFilter((filter+step).coerceIn(filters.indices))
            }
            Focus.MARKET -> when {
                ok -> detail(card)
                k==Key.UP -> if(card<3) focus=Focus.FILTERS else card-=3
                k==Key.DOWN && card/3 < market.lastIndex/3 -> card=(card+3).coerceAtMost(market.lastIndex)
                k==Key.BACK -> showHome()
                else -> card=(card+step).coerceIn(0,market.lastIndex)
            }
            Focus.DETAIL -> when {
                k==Key.BACK -> focus=Focus.MARKET
                ok -> doAction(action)
                else -> action=(action+step).coerceIn(actions(market[card]).indices)
            }
            Focus.REMOVE -> when {
                k==Key.BACK -> decide(false)
                ok -> decide(confirm)
                step!=0 -> confirm=step>0
            }
            Focus.SOURCES -> when {
                k==Key.BACK -> focus=Focus.NAV
                ok -> manageSource(context,sourceRow,sourceAction)
                k==Key.DOWN || k==Key.UP -> {
                    sourceRow=(sourceRow + if(k==Key.DOWN) 1 else -1).coerceIn(-1,sources.lastIndex)
                    sourceAction=0
                }
                step!=0 -> {
                    val last=if (sourceRow<0) sourceCommands.lastIndex else 1
                    sourceAction=(sourceAction+step).coerceIn(0,last)
                }
            }
            Focus.REMOVE_SOURCE -> when {
                k==Key.BACK -> decideSource(false)
                ok -> decideSource(confirm)
                step!=0 -> confirm=step>0
            }
        }
    }
}
