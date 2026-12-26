package net.littleclass.tv

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.tv.material3.Text

val Pine = Color(0xff0a2627)
val Ink = Color(0xff0d302e)
val Milk = Color(0xfffffae9)
val Gold = Color(0xffffcf6b)
val Mint = Color(0xffb3d9ce)
val Ghost = Color(0xff264343)
val Pill = RoundedCornerShape(50)

@Composable
fun Label(value:String,size:Int=14,color: Color=Milk,heavy:Boolean=false,modifier:Modifier=Modifier) {
    Text(value,modifier=modifier,color=color,fontSize=size.sp,lineHeight=(size*1.4f).sp,
        fontWeight=if(heavy) FontWeight.Bold else FontWeight.Medium,
        maxLines=1,overflow=TextOverflow.Ellipsis)
}

@Composable
fun Brand() {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Image(painterResource(R.drawable.brand),null,Modifier.size(31.dp))
        Label("小小课堂",18,heavy=true)
    }
}

@Composable
fun Choice(text:String, focused:Boolean, click:()->Unit) {
    val bg = if (focused) Gold else Color.Transparent
    Box(Modifier.clip(Pill).background(bg).clickable(onClick=click).padding(horizontal=16.dp,vertical=7.dp)) {
        Label(text,14,if(focused) Ink else Milk,true)
    }
}

@Composable
private fun KeyTip(key:String, label:String) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Box(Modifier.border(1.dp,Color(0xff70918d),RoundedCornerShape(5.dp)).padding(horizontal=6.dp,vertical=1.dp)) {
            Label(key,11,Milk,true)
        }
        Label(label,12,Mint)
    }
}

private val Tile = RoundedCornerShape(13.dp)
private val Dim = Brush.verticalGradient(0f to Color.Transparent, .36f to Color.Transparent, 1f to Color(0xf0031719))

@Composable
private fun Art(lib: Library, url: String?, res: Int, title: String, large: Boolean=false) {
    val bitmap by produceState<android.graphics.Bitmap?>(null,url,large) {
        value=null
        if(url!=null) value=try { lib.image(url,large) } catch (_:Exception) { null }
    }
    val img=bitmap
    when {
        img!=null -> Image(img.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        res!=0 -> Image(painterResource(res),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else -> {
            val accent=listOf(0xff167b76,0xff426ca1,0xff8c564c,0xff7661a1,0xff427e63)
            val color=Color(accent[(title.hashCode() and Int.MAX_VALUE)%accent.size])
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(color,Ink))),contentAlignment=Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(Milk.copy(.08f),size.height*.7f,androidx.compose.ui.geometry.Offset(size.width*.82f,size.height*.14f))
                    drawCircle(Gold.copy(.15f),size.height*.4f,androidx.compose.ui.geometry.Offset(size.width*.94f,size.height*.68f))
                }
                Image(painterResource(R.drawable.brand),null,Modifier.fillMaxHeight(.37f).aspectRatio(1f))
            }
        }
    }
}

@Composable
private fun Tag(value: String, gold: Boolean) {
    Label(value,11,if(gold) Ink else Milk,true,Modifier.padding(10.dp)
        .background(if(gold) Gold else Pine.copy(.86f),Pill).padding(horizontal=9.dp,vertical=3.dp))
}

@Composable
private fun Overlay(content: @Composable ColumnScope.()->Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(.66f)),contentAlignment=Alignment.Center) {
        Column(Modifier.width(584.dp).background(Ink,RoundedCornerShape(21.dp))
            .border(1.dp,Ghost,RoundedCornerShape(21.dp)).padding(26.dp),content=content)
    }
}

@Composable
private fun Navigation(h: CourseHub) {
    Row(Modifier.fillMaxWidth().padding(horizontal=42.dp,vertical=20.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Brand()
        Spacer(Modifier.weight(1f))
        Row(Modifier.clip(Pill).background(Pine.copy(.88f)).padding(3.dp)) {
            Tab.entries.forEach { tab ->
                val active=tab==if(h.browsing) Tab.MARKET else Tab.HOME
                Box(Modifier.background(if(active) Ghost else Color.Transparent,Pill)) {
                    Choice(tab.label,h.focus==Focus.NAV && tab==h.tab) { h.navigate(tab) }
                }
            }
        }
    }
}

@Composable
private fun Home(h: CourseHub) {
    val c=h.rows.getOrNull(h.row)
    if (c==null) {
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.brand),null,Modifier.size(70.dp))
            Spacer(Modifier.height(18.dp))
            Label("还没有订阅课程",25,heavy=true)
            Spacer(Modifier.height(8.dp))
            Label("在课程市场挑选喜欢的课程，订阅会保存在这台电视上",15,Mint)
            Spacer(Modifier.height(20.dp))
            Choice("去课程市场",h.tab==Tab.HOME) { h.navigate(Tab.MARKET) }
        }
        return
    }
    val lesson=c.lessons[h.index(c)]
    val mark=h.library.bookmark(lesson)
    Crossfade(lesson, animationSpec=tween(240),label="scene") { item ->
        Box(Modifier.fillMaxWidth().height(315.dp)) {
            Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.72f)) {
                Art(h.library,item.hero,item.artwork,item.title,true)
            }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                0f to Pine,.29f to Pine,.44f to Pine.copy(.88f),.69f to Pine.copy(.03f),1f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to Pine.copy(.48f),.25f to Color.Transparent,.56f to Color.Transparent,1f to Pine)))
        }
    }
    Column(Modifier.padding(start=42.dp,top=88.dp).width(455.dp)) {
        val pages=if(mark.count>0) "   /   ${mark.count} 页" else ""
        Label("●   ${c.subject}   ·   第 ${h.index(c)+1} 课$pages",13,Gold,true)
        Spacer(Modifier.height(4.dp))
        Label(lesson.title,if(lesson.title.length>12) 28 else 34,Milk,true)
        Spacer(Modifier.height(4.dp))
        Label(listOf(lesson.english,lesson.topic).filter { it.isNotBlank() }.joinToString("   ·   "),15,Mint)
        Spacer(Modifier.height(15.dp))
        Row(Modifier.clip(Pill).background(Gold).clickable { h.activate(c,h.index(c)) }
            .padding(horizontal=18.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Canvas(Modifier.size(12.dp)) {
                val p=Path().apply {moveTo(0f,0f);lineTo(size.width,size.height/2);lineTo(0f,size.height);close()}
                drawPath(p,Ink)
            }
            Spacer(Modifier.width(9.dp))
            Label(when {
                !h.cached(lesson) -> "下载并上课"
                mark.done -> "重新上课"
                mark.resume>0 -> "继续第 ${mark.index+1} 页"
                else -> "开始上课"
            },15,Ink,true)
        }
    }
    val scroll=rememberLazyListState(h.row)
    LaunchedEffect(h.row,h.rows) { scroll.scrollToItem(h.row) }
    LazyColumn(Modifier.fillMaxSize().padding(top=if(h.rows.size>1) 260.dp else 281.dp,bottom=42.dp),
        state=scroll,verticalArrangement=Arrangement.spacedBy(15.dp),
        contentPadding=PaddingValues(bottom=82.dp),userScrollEnabled=false) {
        itemsIndexed(h.rows,key={_,course -> course.id}) { i,course ->
            CourseRow(h,course,i==h.row)
        }
    }
}

@Composable
private fun CourseRow(h: CourseHub,c: Course,current: Boolean) {
    val selected=h.index(c)
    val count=h.downloaded(c)
    val start=(selected-2).coerceAtLeast(0)
    val horizontal=rememberLazyListState(start)
    LaunchedEffect(start) { horizontal.scrollToItem(start) }
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal=42.dp),verticalAlignment=Alignment.CenterVertically) {
            Label(c.title,18,Milk,true,Modifier.widthIn(max=425.dp))
            Spacer(Modifier.width(10.dp))
            SourceTag(c)
            Spacer(Modifier.weight(1f))
            val state=if(count==c.lessons.size) "可离线播放" else "已保存 $count 课"
            Label("$state    ·    共 ${c.lessons.size} 课",12,Mint)
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(Modifier.fillMaxWidth(),state=horizontal,contentPadding=PaddingValues(horizontal=42.dp),
            horizontalArrangement=Arrangement.spacedBy(15.dp),userScrollEnabled=false) {
            itemsIndexed(c.lessons,key={_,item-> item.id}) { i,item ->
                val focus=current && selected==i && h.focus==Focus.ROWS
                val mark=h.library.bookmark(item)
                Box(Modifier.width(282.dp).height(123.dp).clip(Tile).clickable { h.pick(c,i) }) {
                    Art(h.library,item.cover,item.thumbnail,item.title)
                    Box(Modifier.fillMaxSize().background(Dim))
                    Tag((i+1).toString().padStart(2,'0'),focus)
                    Row(Modifier.align(Alignment.BottomStart).padding(horizontal=13.dp,vertical=12.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Label(item.title,15,Color.White,true,Modifier.weight(1f))
                        if(mark.index>0) Label(if(mark.done) "已完成" else "${mark.index+1} / ${mark.count}",12,Gold,true)
                        else if(item.url!=null) Label(if(h.cached(item)) "离线" else "在线",11,Mint)
                    }
                    if(mark.index>0) Box(Modifier.align(Alignment.BottomStart)
                        .fillMaxWidth((mark.index+1f)/mark.count).height(4.dp).background(Gold))
                    if(focus) Box(Modifier.fillMaxSize().border(3.dp,Gold,Tile))
                }
            }
        }
    }
}

@Composable
private fun SourceTag(c: Course) {
    Label(c.sourceLabel,11,Mint,true,Modifier.widthIn(max=159.dp)
        .background(Pine.copy(.9f),Pill).padding(horizontal=9.dp,vertical=3.dp))
}

@Composable
private fun Market(h: CourseHub) {
    val filterRow=rememberLazyListState()
    val grid=rememberLazyGridState()
    LaunchedEffect(h.filter) { filterRow.scrollToItem((h.filter-2).coerceAtLeast(0)) }
    LaunchedEffect(h.card,h.filter) { grid.scrollToItem(((h.card/3-1)*3).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().padding(start=42.dp,end=42.dp,top=81.dp,bottom=44.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Label("课程市场",23,heavy=true)
            Spacer(Modifier.width(19.dp))
            LazyRow(state=filterRow,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                itemsIndexed(h.filters) { i,name ->
                    Box(Modifier.background(if(h.filter==i) Ghost else Color.Transparent,Pill)) {
                        Choice(name,h.focus==Focus.FILTERS && h.filter==i) { h.chooseFilter(i) }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyVerticalGrid(GridCells.Fixed(3),Modifier.weight(1f),state=grid,
            horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp),
            userScrollEnabled=false) {
            gridItems(h.market,key={_,c -> c.id}) { i,c ->
                val focus=h.focus==Focus.MARKET && h.card==i
                Box(Modifier.height(163.dp).clip(Tile).clickable { h.detail(i) }) {
                    Art(h.library,c.cover,c.lessons.first().artwork,c.title)
                    Box(Modifier.fillMaxSize().background(Dim))
                    Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) { SourceTag(c) }
                    Tag(if(c.offlineOnly) "仅本机" else if(h.subscribed(c)) "✓ 已订阅" else "查看课程",h.subscribed(c))
                    Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                        Label(c.title,17,Color.White,true)
                        Label(listOf(c.subject,c.stage,"${c.lessons.size} 课").filter { it.isNotBlank() }
                            .joinToString("   ·   "),12,Milk)
                    }
                    if(focus) Box(Modifier.fillMaxSize().border(3.dp,Gold,Tile))
                }
            }
        }
    }
}

@Composable
private fun CourseDetails(h: CourseHub) {
    val c=h.market[h.card]
    Overlay {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.width(174.dp).height(104.dp).clip(Tile)) {
                Art(h.library,c.cover,c.lessons.first().artwork,c.title)
            }
            Spacer(Modifier.width(18.dp))
            Column {
                Label(c.title,21,heavy=true)
                Label("来源  ${c.sourceLabel}",13,Mint)
                Label(listOf(c.subject,c.stage,"共 ${c.lessons.size} 课").filter { it.isNotBlank() }.joinToString("  ·  "),13,Gold)
                Spacer(Modifier.height(6.dp))
                Text(c.description.ifBlank { "使用遥控器选择课件，学习进度自动保存在本机。" },
                    fontSize=13.sp,lineHeight=18.sp,maxLines=3,overflow=TextOverflow.Ellipsis,color=Mint)
            }
        }
        Spacer(Modifier.height(20.dp))
        c.lessons.take(5).forEachIndexed { i,item ->
            Row(Modifier.fillMaxWidth().padding(vertical=4.dp)) {
                Label((i+1).toString().padStart(2,'0'),14,Gold,true,Modifier.width(34.dp))
                Label(item.title,14,Milk,true,Modifier.weight(1f))
                if(item.pages>0) Label("${item.pages} 页",12,Mint)
            }
        }
        if(c.lessons.size>5) Label("还有 ${c.lessons.size-5} 课，订阅后可浏览全部",12,Mint)
        Spacer(Modifier.height(18.dp))
        Label("订阅保存在本机，课件将自动下载供离线使用",12,Mint)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.background(Ghost,Pill).padding(4.dp)) {
            h.actions(c).forEachIndexed { i,title -> Choice(title,h.action==i) { h.doAction(i) } }
        }
    }
}

@Composable
private fun SourceManager(h: CourseHub) {
    val context=LocalContext.current
    val list=rememberLazyListState()
    LaunchedEffect(h.sourceRow) {
        if(h.sourceRow>=0) list.scrollToItem((h.sourceRow-2).coerceAtLeast(0))
    }
    Overlay {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Label("课程源",22,Milk,true,Modifier.weight(1f))
            Row(Modifier.background(Ghost,Pill).padding(3.dp)) {
                h.sourceCommands.forEachIndexed { index, command ->
                    Choice(command.label,h.sourceRow<0 && h.sourceAction==index) { h.manageSource(context,-1,index) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val localSelected=h.sourceRow<0 && h.sourceCommands.getOrNull(h.sourceAction)==SourceCommand.LOCAL
        Label(if(localSelected) "通过 ADB 连接本机 Docker · ${h.library.localSource}"
            else "各来源的课程会在课程市场一起展示，订阅只保存在这台电视上。",13,Mint)
        Spacer(Modifier.height(16.dp))
        if(h.sources.isEmpty()) {
            Label("尚未添加课程源，仍可使用内置课程。",14,Gold)
        } else LazyColumn(Modifier.heightIn(max=211.dp),state=list,
            verticalArrangement=Arrangement.spacedBy(8.dp),userScrollEnabled=false) {
            itemsIndexed(h.sources,key={_,site->site}) { i,site ->
                val selected=h.sourceRow==i
                Row(Modifier.fillMaxWidth().height(65.dp).background(if(selected) Ghost else Pine,Tile)
                    .padding(start=16.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label(site.removePrefix("https://"),16,Milk,true)
                        Label(h.sourceStatus(site),12,Mint)
                    }
                    Choice("刷新",selected && h.sourceAction==0) { h.manageSource(context,i,0) }
                    Choice("移除",selected && h.sourceAction==1) { h.manageSource(context,i,1) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(18.dp)) {
            KeyTip("方向键","选择")
            KeyTip("OK","确认")
            KeyTip("返回","关闭")
        }
    }
}

@Composable
internal fun Shelf(h: CourseHub) {
    val context=LocalContext.current
    Box(Modifier.fillMaxSize()) {
        if(h.browsing) Market(h) else Home(h)
        Navigation(h)
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(42.dp).background(Pine)
            .padding(horizontal=42.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(18.dp)) {
            when {
                h.focus==Focus.NAV -> { KeyTip("← →","选择功能");KeyTip("OK","进入");KeyTip("↓","浏览课程") }
                h.browsing -> { KeyTip("方向键","选择");KeyTip("OK","查看或管理订阅");KeyTip("返回","我的课程") }
                else -> { KeyTip("↑ ↓","切换课程");KeyTip("← →","选择课件");KeyTip("OK","进入课件");KeyTip("返回","顶部菜单") }
            }
            Spacer(Modifier.weight(1f))
            Label(when {
                h.busy -> "正在刷新课程…"
                h.saving.isNotBlank() -> h.saving
                h.browsing -> "本机订阅 · 无需登录"
                h.rows.isNotEmpty() -> "${h.row+1} / ${h.rows.size} 门课程"
                else -> ""
            },12,Mint,modifier=Modifier.widthIn(max=320.dp))
        }
        if(h.focus==Focus.DETAIL) CourseDetails(h)
        if(h.focus==Focus.REMOVE) Overlay {
            Label("取消订阅「${h.market[h.card].title}」？",21,heavy=true)
            Spacer(Modifier.height(9.dp))
            Label("首页会移除这一行，已保存的课件和学习进度将保留。",14,Mint)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.background(Ghost,Pill).padding(4.dp)) {
                Choice("保留订阅",!h.confirm) { h.decide(false) }
                Choice("确认取消",h.confirm) { h.decide(true) }
            }
        }
        if(h.focus==Focus.SOURCES) SourceManager(h)
        if(h.focus==Focus.REMOVE_SOURCE) Overlay {
            Label("移除课程源？",21,heavy=true)
            Spacer(Modifier.height(8.dp))
            Label(h.sources[h.sourceRow],15,Gold,true)
            Spacer(Modifier.height(8.dp))
            Text("该源的课程将从首页和市场隐藏。订阅、下载和进度会留在本机，重新添加同一地址即可恢复。",
                color=Mint,fontSize=14.sp,lineHeight=21.sp)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.background(Ghost,Pill).padding(4.dp)) {
                Choice("保留",!h.confirm) { h.decideSource(false) }
                Choice("确认移除",h.confirm) { h.decideSource(true) }
            }
        }
        if(h.focus==Focus.HELP) Help { h.key(Key.BACK,context) }
        if(h.status.isNotEmpty()) Label(h.status,14,Ink,true,Modifier.align(Alignment.BottomCenter)
            .padding(bottom=53.dp).widthIn(max=750.dp).background(Milk,Pill).padding(horizontal=20.dp,vertical=9.dp))
    }
}

@Composable
fun Help(close:()->Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(.65f)).clickable {close()},contentAlignment=Alignment.Center) {
        Column(Modifier.width(555.dp).background(Milk,RoundedCornerShape(23.dp)).padding(30.dp)) {
            Label("遥控器怎么用？",25,Ink,true)
            Spacer(Modifier.height(15.dp))
            listOf("首页" to "上下切换课程，左右选课件，返回键进入顶部菜单",
                "市场" to "按 OK 查看课程并订阅，订阅和进度保存在本机",
                "课程源" to "可添加多个 HTTPS 地址，也可单独刷新或移除",
                "←    →" to "上一步、下一步，一直按右键也能完成授课",
                "OK" to "封面开始上课，课堂中重听当前内容",
                "↑" to "展开授课工具，可跳过环节、换课或调整设置",
                "↓" to "进入互动，用方向键选图片，按 OK 点读或答题",
                "返回" to "先退出互动或菜单，再返回选课页，自动记住进度",
                "音量 ±" to "调节电视音量，课件音量可在授课工具中单独设置"
            ).forEach { (k,v) ->
                Row(Modifier.padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.width(75.dp)) { Label(k,16,Color(0xff087264),true) }
                    Label(v,14,Ink)
                }
            }
            Spacer(Modifier.height(17.dp))
            Box(Modifier.align(Alignment.CenterHorizontally).background(Gold,Pill).padding(horizontal=22.dp,vertical=8.dp)) {
                Label("OK    知道了",15,Ink,true)
            }
        }
    }
}
