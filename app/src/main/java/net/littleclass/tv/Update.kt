package net.littleclass.tv

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class AppUpdateInfo(
    val versionName: String,
    val releaseNotes: String,
    val apkUrl: String,
    val apkFileName: String,
)

internal sealed class UpdateCheckResult {
    data object UpToDate : UpdateCheckResult()
    data class Available(val info: AppUpdateInfo) : UpdateCheckResult()
    data object Failed : UpdateCheckResult()
}

internal interface AppUpdater {
    suspend fun checkForUpdate(): UpdateCheckResult
    suspend fun downloadAndInstall(info: AppUpdateInfo, onProgress: (Int) -> Unit): Result<Unit>
    fun currentVersionName(): String

    companion object {
        const val PERMISSION_REQUIRED = "install_permission_required"
    }
}

internal object NoOpAppUpdater : AppUpdater {
    override suspend fun checkForUpdate() = UpdateCheckResult.UpToDate
    override suspend fun downloadAndInstall(info: AppUpdateInfo, onProgress: (Int) -> Unit) =
        Result.failure<Unit>(UnsupportedOperationException())
    override fun currentVersionName() = ""
}

internal data class GitHubAsset(val name: String, val downloadUrl: String)

internal fun parseVersionCode(versionName: String): Int? {
    val parts = versionName.trim().removePrefix("v").removePrefix("V").split('.')
    if (parts.isEmpty() || parts.any { it.toIntOrNull() == null }) return null
    val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
    return major * 10000 + minor * 100 + patch
}

internal fun isNewerRelease(tagName: String, localVersionName: String): Boolean {
    val remote = parseVersionCode(tagName) ?: return false
    val local = parseVersionCode(localVersionName) ?: return false
    return remote > local
}

internal fun selectApkAsset(assets: List<GitHubAsset>, prefix: String): GitHubAsset? =
    assets.firstOrNull { asset ->
        asset.name.startsWith(prefix, ignoreCase = true) &&
            asset.name.endsWith(".apk", ignoreCase = true)
    }

internal fun parseGitHubRelease(body: String): Triple<String, String, List<GitHubAsset>> {
    val json = JSONObject(body)
    val assets = json.optJSONArray("assets")
    val list = buildList {
        if (assets != null) for (i in 0 until assets.length()) {
            val item = assets.getJSONObject(i)
            add(GitHubAsset(item.optString("name"), item.optString("browser_download_url")))
        }
    }
    return Triple(json.optString("tag_name"), json.optString("body"), list)
}

internal sealed class ReleaseNoteBlock(val text: String) {
    class Heading(text: String) : ReleaseNoteBlock(text)
    class Bullet(text: String) : ReleaseNoteBlock(text)
    class Paragraph(text: String) : ReleaseNoteBlock(text)
}

internal fun parseReleaseNotes(markdown: String, displayedVersion: String? = null): List<ReleaseNoteBlock> {
    val blocks = mutableListOf<ReleaseNoteBlock>()
    val paragraph = StringBuilder()
    fun flush() {
        val text = paragraph.toString().trim()
        paragraph.clear()
        if (text.isNotEmpty()) blocks += ReleaseNoteBlock.Paragraph(text)
    }
    val source = markdown.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        .replace("\r\n", "\n").replace('\r', '\n')
    for (raw in source.lines()) {
        var line = raw.trim()
        if (line.startsWith(">")) line = line.removePrefix(">").trim()
        if (line.startsWith("```") || line.isEmpty() || line.matches(Regex("^([-*_])\\1{2,}$"))) {
            flush(); continue
        }
        val heading = Regex("^#{1,6}\\s+(.+?)\\s*#*$").matchEntire(line)?.groupValues?.get(1)
            ?: Regex("^\\*\\*(.+)\\*\\*$").matchEntire(line)?.groupValues?.get(1)
        if (heading != null) {
            flush()
            val text = stripInlineMarkdown(heading)
            if (text.isNotEmpty() && normalizeVersion(text) != normalizeVersion(displayedVersion.orEmpty())) {
                blocks += ReleaseNoteBlock.Heading(text)
            }
            continue
        }
        val bullet = Regex("^(?:[-*+]\\s+|•\\s*|·\\s*|\\d+[.)]\\s+)(.+)$").matchEntire(line)?.groupValues?.get(1)
        if (bullet != null) {
            flush()
            val text = stripInlineMarkdown(bullet)
            if (text.isNotEmpty()) blocks += ReleaseNoteBlock.Bullet(text)
            continue
        }
        val plain = stripInlineMarkdown(line)
        if (plain.isEmpty()) continue
        if (paragraph.isNotEmpty()) paragraph.append('\n')
        paragraph.append(plain)
    }
    flush()
    return blocks
}

private fun stripInlineMarkdown(text: String): String {
    var value = text.trim()
    value = Regex("!\\[([^]]*)]\\([^)]*\\)").replace(value, "$1")
    value = Regex("\\[([^]]*)]\\([^)]*\\)").replace(value, "$1")
    value = Regex("\\*\\*(.+?)\\*\\*").replace(value, "$1")
    value = Regex("`([^`]*)`").replace(value, "$1")
    return value.trim()
}

private fun normalizeVersion(value: String) = value.trim().removePrefix("v").removePrefix("V")

internal enum class UpdateError { DownloadFailed, InstallFailed, PermissionRequired }

internal sealed class UpdateUiState {
    data object Idle : UpdateUiState()
    data class Available(val info: AppUpdateInfo, val currentVersionName: String) : UpdateUiState()
    data class Downloading(val info: AppUpdateInfo, val progress: Int) : UpdateUiState()
    data class Error(val error: UpdateError, val info: AppUpdateInfo?) : UpdateUiState()
}

@Stable
internal class UpdateHub(
    private val updater: AppUpdater,
    private val scope: CoroutineScope,
    private val enabled: Boolean,
) {
    var state by mutableStateOf<UpdateUiState>(UpdateUiState.Idle)
        private set
    var action by mutableIntStateOf(0)
        private set
    var noteScroll by mutableIntStateOf(0)
        private set
    private var checked = false

    fun check() {
        if (!enabled || checked) return
        checked = true
        scope.launch {
            when (val result = updater.checkForUpdate()) {
                is UpdateCheckResult.Available -> {
                    action = 0
                    noteScroll = 0
                    state = UpdateUiState.Available(result.info, updater.currentVersionName())
                }
                UpdateCheckResult.UpToDate, UpdateCheckResult.Failed -> Unit
            }
        }
    }

    fun dismiss() {
        if (state is UpdateUiState.Downloading) return
        state = UpdateUiState.Idle
    }

    fun start() {
        val info = when (val current = state) {
            is UpdateUiState.Available -> current.info
            is UpdateUiState.Error -> current.info ?: return
            else -> return
        }
        scope.launch {
            state = UpdateUiState.Downloading(info, 0)
            val result = updater.downloadAndInstall(info) { progress ->
                val current = state
                if (current is UpdateUiState.Downloading) state = current.copy(progress = progress)
            }
            state = result.fold(
                onSuccess = { UpdateUiState.Idle },
                onFailure = { error ->
                    val kind = if (error.message == AppUpdater.PERMISSION_REQUIRED) {
                        UpdateError.PermissionRequired
                    } else UpdateError.DownloadFailed
                    action = 0
                    UpdateUiState.Error(kind, info)
                },
            )
        }
    }

    fun key(k: Key): Boolean {
        val current = state
        if (current is UpdateUiState.Idle) return false
        if (current is UpdateUiState.Downloading) return true
        val step = when (k) { Key.LEFT -> -1; Key.RIGHT -> 1; else -> 0 }
        val ok = k == Key.OK || k == Key.PLAY
        when (current) {
            is UpdateUiState.Available -> when {
                k == Key.BACK -> dismiss()
                k == Key.UP -> noteScroll = (noteScroll - 1).coerceAtLeast(0)
                k == Key.DOWN -> noteScroll += 1
                ok -> if (action == 0) start() else dismiss()
                step != 0 -> action = (action + step).coerceIn(0, 1)
            }
            is UpdateUiState.Error -> {
                val retry = current.error == UpdateError.PermissionRequired && current.info != null
                when {
                    k == Key.BACK -> dismiss()
                    ok -> if (retry && action == 0) start() else dismiss()
                    retry && step != 0 -> action = (action + step).coerceIn(0, 1)
                }
            }
            UpdateUiState.Idle, is UpdateUiState.Downloading -> Unit
        }
        return true
    }
}

internal fun updatesEnabled(context: Context) = context.packageName == "net.littleclass.tv"

@Composable
internal fun UpdateOverlay(hub: UpdateHub) {
    when (val state = hub.state) {
        is UpdateUiState.Available -> UpdatePrompt(hub, state)
        is UpdateUiState.Downloading -> UpdateProgress(state.progress)
        is UpdateUiState.Error -> UpdateProblem(hub, state)
        UpdateUiState.Idle -> Unit
    }
}

@Composable
private fun UpdatePrompt(hub: UpdateHub, state: UpdateUiState.Available) {
    val blocks = remember(state.info.releaseNotes, state.info.versionName) {
        parseReleaseNotes(state.info.releaseNotes, state.info.versionName)
    }
    val scroll = rememberScrollState()
    LaunchedEffect(hub.noteScroll, scroll.maxValue) {
        scroll.scrollTo((hub.noteScroll * 72).coerceIn(0, scroll.maxValue))
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(.66f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(584.dp).background(Ink, RoundedCornerShape(21.dp))
                .border(1.dp, Ghost, RoundedCornerShape(21.dp)).padding(26.dp)
        ) {
            Label("发现新版本", 21, heavy = true)
            Spacer(Modifier.height(8.dp))
            Label("当前版本 ${state.currentVersionName}，可更新到 ${state.info.versionName}", 14, Gold)
            Spacer(Modifier.height(14.dp))
            Column(Modifier.heightIn(max = 220.dp).verticalScroll(scroll)) {
                if (blocks.isEmpty()) Text("暂无更新说明", color = Mint, fontSize = 13.sp, lineHeight = 18.sp)
                else blocks.forEach { block ->
                    when (block) {
                        is ReleaseNoteBlock.Heading -> Text(
                            block.text, color = Milk, fontSize = 15.sp, lineHeight = 21.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        is ReleaseNoteBlock.Bullet -> Text(
                            "·  ${block.text}", color = Mint, fontSize = 13.sp, lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        is ReleaseNoteBlock.Paragraph -> Text(
                            block.text, color = Mint, fontSize = 13.sp, lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.background(Ghost, Pill).padding(4.dp)) {
                Choice("立即更新", hub.action == 0) { hub.start() }
                Choice("稍后", hub.action == 1) { hub.dismiss() }
            }
        }
    }
}

@Composable
private fun UpdateProblem(hub: UpdateHub, state: UpdateUiState.Error) {
    val retry = state.error == UpdateError.PermissionRequired && state.info != null
    val message = when (state.error) {
        UpdateError.DownloadFailed -> "下载失败，请稍后重试"
        UpdateError.InstallFailed -> "无法启动安装，请稍后重试"
        UpdateError.PermissionRequired -> "请允许安装未知应用后继续更新"
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(.66f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(584.dp).background(Ink, RoundedCornerShape(21.dp))
                .border(1.dp, Ghost, RoundedCornerShape(21.dp)).padding(26.dp)
        ) {
            Label("发现新版本", 21, heavy = true)
            Spacer(Modifier.height(10.dp))
            Label(message, 14, Mint)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.background(Ghost, Pill).padding(4.dp)) {
                if (retry) {
                    Choice("立即更新", hub.action == 0) { hub.start() }
                    Choice("稍后", hub.action == 1) { hub.dismiss() }
                } else Choice("知道了", true) { hub.dismiss() }
            }
        }
    }
}

@Composable
private fun UpdateProgress(progress: Int) {
    val value = progress.coerceIn(0, 100)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 53.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Label("正在下载更新… $value%", 14, Ink, true, Modifier.background(Milk, Pill)
                .padding(horizontal = 20.dp, vertical = 9.dp))
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).background(Ghost)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(value / 100f).background(Gold))
            }
        }
    }
}
