package net.littleclass.tv

import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.tv.material3.MaterialTheme
import kotlin.math.min

enum class Key { LEFT, RIGHT, UP, DOWN, OK, BACK, PLAY }

internal fun mapRemote(code: Int) = when (code) {
    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_PAGE_UP -> Key.LEFT
    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_DOWN -> Key.RIGHT
    KeyEvent.KEYCODE_DPAD_UP -> Key.UP
    KeyEvent.KEYCODE_DPAD_DOWN -> Key.DOWN
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE -> Key.OK
    KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BUTTON_B -> Key.BACK
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY -> Key.PLAY
    else -> null
}

class MainActivity : ComponentActivity() {
    private var route: ((Key) -> Unit)? = null
    private var allowRepeat: () -> Boolean = { true }
    private var markLesson: (() -> Unit)? = null
    private var pendingOk: Runnable? = null
    private var lastKey = 0L
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window,false)
        WindowCompat.getInsetsController(window,window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val library = Library(applicationContext)
        setContent {
            val config = LocalConfiguration.current
            val scale = min(config.screenWidthDp / 960f,config.screenHeightDp / 540f)
            val screen = LocalDensity.current.density * scale
            CompositionLocalProvider(LocalDensity provides Density(screen,1f)) {
                MaterialTheme { Classroom(library) }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val command = mapRemote(event.keyCode) ?: return super.dispatchKeyEvent(event)
        val handler = route ?: return super.dispatchKeyEvent(event)
        // Only defer OK on the shelf. Menus and the player still react on key down.
        if (command == Key.OK && event.action == KeyEvent.ACTION_UP) {
            val pending = pendingOk ?: return true
            cancelOk()
            if (!event.isCanceled && markLesson != null) {
                if (event.eventTime-event.downTime >= ViewConfiguration.getLongPressTimeout()) pending.run()
                else handler(Key.OK)
            }
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount==0) {
                cancelOk()
                if (command==Key.OK && markLesson!=null) {
                    val pending = Runnable {
                        pendingOk=null
                        markLesson?.invoke()
                    }
                    pendingOk=pending
                    window.decorView.postDelayed(pending,ViewConfiguration.getLongPressTimeout().toLong())
                    return true
                }
            }
            val now = SystemClock.uptimeMillis()
            val move = command in listOf(Key.LEFT,Key.RIGHT,Key.UP,Key.DOWN)
            if (event.repeatCount == 0 || (move && allowRepeat() && now-lastKey > 175)) {
                lastKey = now
                handler(command)
            }
        }
        return true
    }

    private fun cancelOk() {
        pendingOk?.let { window.decorView.removeCallbacks(it) }
        pendingOk=null
    }

    override fun onPause() {
        cancelOk()
        super.onPause()
    }

    @Composable
    private fun Classroom(library: Library) {
        var playing by remember { mutableStateOf<Lesson?>(null) }
        var course by remember { mutableStateOf<Course?>(null) }
        var player by remember { mutableStateOf<LessonView?>(null) }
        val active = playing

        fun launch(lesson: Lesson,source: Course) {
            library.recordStudy(source,lesson)
            course = source
            playing = lesson
        }

        val scope = rememberCoroutineScope()
        val hub = remember { CourseHub(library,scope,::launch,::finish) }
        val updates = remember {
            UpdateHub(createAppUpdater(applicationContext), scope, updatesEnabled(applicationContext))
        }
        LaunchedEffect(hub) {
            hub.syncAll()
        }
        LaunchedEffect(updates) { updates.check() }
        fun leave() {
            playing?.let { hub.returned(it) }
            playing = null
            player = null
        }
        fun handle(key: Key) {
            if (updates.key(key)) return
            if (active!=null) player?.press(key) ?: run { if (key==Key.BACK) leave() }
            else hub.key(key,this)
        }
        val canMark = active==null && updates.state is UpdateUiState.Idle && hub.focus==Focus.ROWS
        SideEffect {
            route = ::handle
            allowRepeat = { updates.state is UpdateUiState.Idle && (active==null || player?.acceptsRepeat==true) }
            markLesson = if (canMark) {
                {
                    val current=hub.rows[hub.row]
                    hub.toggleCompleted(current,hub.index(current))
                }
            } else null
        }
        BackHandler { handle(Key.BACK) }
        DisposableEffect(active != null) {
            if(active!=null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        Box(Modifier.fillMaxSize().background(Pine)) {
            when {
                active != null -> key(active.id) {
                    val source = requireNotNull(course)
                    val lessonList = source.lessons
                    val index = lessonList.indexOf(active)
                    LessonScreen(library, active, index>0 && library.cached(lessonList[index-1]),
                        index<lessonList.lastIndex && library.cached(lessonList[index+1]),
                        ready = { player=it },
                        navigate = { delta ->
                            if (playing==active) {
                                val target=lessonList.getOrNull(index+delta)
                                if(delta==0) leave()
                                else if (target!=null && library.cached(target)) launch(target,source)
                            }
                        })
                }
                else -> Shelf(hub)
            }
            UpdateOverlay(updates)
        }
    }
}
