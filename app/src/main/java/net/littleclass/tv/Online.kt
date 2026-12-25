package net.littleclass.tv

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import androidx.compose.runtime.*
import kotlinx.coroutines.*

internal enum class Focus { NAV, ROWS, FILTERS, MARKET, DETAIL, REMOVE, HELP }
internal enum class Tab(val label: String) {
    HOME("我的课程"), MARKET("课程市场"), SERVER("服务器"), HELP("遥控说明")
}

/** One remote cursor per course. Only this device knows which courses were chosen. */
@Stable
internal class CourseHub(
    val library: Library, private val scope: CoroutineScope,
    private val launch: (Lesson,List<Lesson>)->Unit, private val exit: ()->Unit
) {
    private val local = builtInCourse()
    private var catalog by mutableStateOf(listOf(local))
    private var ids by mutableStateOf(emptyList<String>())
    val rows by derivedStateOf { ids.mapNotNull(catalog.associateBy { it.id }::get) }
    private val visible by derivedStateOf { catalog.filter { !it.offlineOnly || subscribed(it) } }
    val filters by derivedStateOf { listOf("全部") + visible.map { it.subject }.distinct().filter { it!="全部" } }
    val showServerTile get() = library.source.isBlank()
    private val lastMarketCard get() = market.lastIndex + if(showServerTile) 1 else 0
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
    var serverAction by mutableIntStateOf(0)
        private set
    var setting by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var saving by mutableStateOf("")
        private set
    private val copies = mutableStateMapOf<String,Boolean>()
    private val cursors = mutableStateMapOf<String,Int>()
    private var saveJob: Job? = null
    private var notice: Job? = null
    private var opening: Job? = null
    private var artJob: Job? = null
    private var playing = false

    init {
        val offline = listOf(local) + library.offlineCourses()
        load(offline,library.last)
        if (rows.isEmpty()) focus = Focus.NAV
    }

    private fun load(next: List<Course>, preferred: String?) {
        val staying = rows.getOrNull(row)?.id
        val previous = catalog.associate { it.id to it.lessons.getOrNull(cursors[it.id] ?: -1)?.id }
        val previousMarket = market.getOrNull(card)?.id
        val subject = filters.getOrNull(filter)
        catalog = next
        ids = library.subscriptions(next)
        for (course in next) {
            course.lessons.forEach { copies[it.id]=library.cached(it) }
            val wanted = previous[course.id] ?: library.selectedId(course)
            val pos = course.lessons.indexOfFirst { it.id==preferred }
            cursors[course.id] = if(pos>=0) pos else course.lessons.indexOfFirst { it.id==wanted }.coerceAtLeast(0)
        }
        row = rows.indexOfFirst { c -> if(preferred!=null) c.lessons.any { it.id==preferred } else c.id==staying }
            .coerceAtLeast(0)
        filter = filters.indexOf(subject).coerceAtLeast(0)
        card = market.indexOfFirst { it.id==previousMarket }.coerceAtLeast(0)
        if (focus in listOf(Focus.REMOVE,Focus.DETAIL) && market[card].id!=previousMarket) focus=Focus.MARKET
        if (rows.isEmpty() && focus==Focus.ROWS) focus=Focus.NAV
    }

    fun index(c: Course) = cursors[c.id] ?: 0
    fun subscribed(c: Course) = c.id in ids
    fun cached(lesson: Lesson) = copies[lesson.id]==true
    fun downloaded(c: Course) = c.lessons.count { cached(it) }

    private fun message(value: String) {
        notice?.cancel()
        status=value
        notice=scope.launch { delay(4200);status="" }
    }

    fun sync(address: String, silent: Boolean = false) {
        if (busy || address.isBlank() || opening?.isActive==true) return
        busy=true
        scope.launch {
            try {
                val before=library.source
                val courses=library.syncCourses(address)
                load(listOf(local)+courses,if(before==library.source) null else library.last)
                if (!silent) {
                    setting=false
                    showMarket()
                    message("同步完成，站点共 ${courses.count { !it.offlineOnly }} 门课程")
                }
                downloadRows()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                message(if(silent) "站点暂不可用，已保留本机课程" else e.message ?: "同步失败，请检查地址")
            } finally { busy=false }
        }
    }

    private fun downloadRows(force: Course? = null) {
        saveJob?.cancel()
        val selected=rows.filterNot { it.offlineOnly }.sortedBy { it.id != force?.id }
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
            select(course,course.lessons.indexOfFirst { it.id==lesson.id })
        }
    }

    fun activate(c: Course, pos: Int) {
        if (opening?.isActive==true || playing) return
        select(c,pos)
        val lesson=c.lessons[pos]
        fun start() {
            playing=true
            launch(lesson,c.lessons)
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
        focus=if(rows.isEmpty()) Focus.NAV else Focus.ROWS
    }
    private fun showMarket() {
        browsing=true
        tab=Tab.MARKET
        focus=Focus.MARKET
    }

    fun navigate(target: Tab) {
        tab=target
        when(target) {
            Tab.HOME -> if(rows.isEmpty() && !browsing) showMarket() else showHome()
            Tab.MARKET -> showMarket()
            Tab.SERVER -> { setting=true;serverAction=if(library.source.isBlank()) 0 else 1 }
            Tab.HELP -> focus=Focus.HELP
        }
    }
    fun chooseFilter(i: Int) { filter=i;card=0;focus=Focus.FILTERS }
    fun detail(i: Int) {
        card=i
        if(i==market.size && showServerTile) {
            serverAction=0
            setting=true
            return
        }
        action=0
        focus=Focus.DETAIL
    }
    fun pick(c: Course, i: Int) {
        val launchNow = focus==Focus.ROWS && rows.getOrNull(row)==c && index(c)==i
        showHome(c)
        if (launchNow) activate(c,i) else select(c,i)
    }
    fun actions(c: Course) = when {
        !subscribed(c) -> listOf("订阅课程")
        c==local || c.offlineOnly -> listOf("进入课程","取消订阅")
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
        when(i) {
            0 -> if(!subscribed(c)) change(c,true) else showHome(c)
            1 -> {confirm=false;focus=Focus.REMOVE}
            2 -> downloadRows(c)
        }
    }
    fun decide(remove: Boolean) {
        if(remove) change(market[card],false) else focus=Focus.DETAIL
    }

    fun server(context: Context, i: Int) {
        if(busy)return
        if(i==1 && library.source.isNotBlank()) return sync(library.source)
        val edit=EditText(context).apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
            hint="https://"
            setText(library.source)
            setSelection(length())
        }
        AlertDialog.Builder(context).setTitle("课程服务器地址").setView(edit)
            .setPositiveButton("连接") {_,_-> sync(edit.text.toString())}
            .setNegativeButton("取消",null).show()
    }

    fun key(k: Key, context: Context) {
        if(opening?.isActive==true) {
            if(k==Key.BACK){opening?.cancel();status=""}
            return
        }
        val step=when(k){ Key.LEFT -> -1;Key.RIGHT -> 1;else -> 0 }
        val ok=k==Key.OK || k==Key.PLAY
        if(setting) {
            if(k==Key.BACK) setting=false
            else if(ok) server(context,serverAction)
            else serverAction=(serverAction+step).coerceIn(0,1)
            return
        }
        when(focus) {
            Focus.NAV -> when {
                ok -> navigate(tab)
                k==Key.DOWN -> if(browsing) focus=Focus.FILTERS else if(rows.isNotEmpty()) focus=Focus.ROWS else showMarket()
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
                k==Key.DOWN && card/3 < lastMarketCard/3 -> card=(card+3).coerceAtMost(lastMarketCard)
                k==Key.BACK -> showHome()
                else -> card=(card+step).coerceIn(0,lastMarketCard)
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
            Focus.HELP -> if(ok || k==Key.BACK) focus=Focus.NAV
        }
    }
}
