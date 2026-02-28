package com.spacesniffer.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spacesniffer.app.MainActivity
import com.spacesniffer.app.data.model.FileNode
import com.spacesniffer.app.data.model.FileType
import com.spacesniffer.app.data.model.TreemapRect
import com.spacesniffer.app.data.prefs.SafScope
import com.spacesniffer.app.data.prefs.StorageAccessManager
import com.spacesniffer.app.data.prefs.StorageAccessState
import com.spacesniffer.app.data.repository.ScanCoverageFlags
import com.spacesniffer.app.data.repository.ScanMode
import com.spacesniffer.app.data.repository.StorageRepository
import com.spacesniffer.app.domain.TreemapLayoutEngine
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private data class LayoutCacheKey(
    val path: String,
    val filter: String,
    val zoomBucket: Int,
    val focusPath: String?,
    val performanceMode: Boolean
)

data class RenderStats(
    val renderedRects: Int = 0,
    val aggregateRects: Int = 0
)

class StorageViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = StorageRepository(app)
    private val storageAccessManager = StorageAccessManager(app)

    private val layoutCache = LinkedHashMap<LayoutCacheKey, List<TreemapRect>>()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val _progress = MutableStateFlow(0)
    val progress: StateFlow<Int> = _progress

    private val _rootNode = MutableStateFlow<FileNode?>(null)

    private val _currentNode = MutableStateFlow<FileNode?>(null)
    val currentNode: StateFlow<FileNode?> = _currentNode

    private val _breadcrumb = MutableStateFlow<List<FileNode>>(emptyList())
    val breadcrumb: StateFlow<List<FileNode>> = _breadcrumb

    private val _filter = MutableStateFlow("")
    val filter: StateFlow<String> = _filter

    private val _zoomScale = MutableStateFlow(1f)
    val zoomScale: StateFlow<Float> = _zoomScale

    private val _viewportOffsetX = MutableStateFlow(0f)
    val viewportOffsetX: StateFlow<Float> = _viewportOffsetX

    private val _viewportOffsetY = MutableStateFlow(0f)
    val viewportOffsetY: StateFlow<Float> = _viewportOffsetY

    private val _focusNodePath = MutableStateFlow<String?>(null)
    val focusNodePath: StateFlow<String?> = _focusNodePath

    private val _performanceMode = MutableStateFlow(true)
    val performanceMode: StateFlow<Boolean> = _performanceMode

    private val _message = MutableSharedFlow<String>()
    val message: SharedFlow<String> = _message

    private val _scanMode = MutableStateFlow(ScanMode.LIMITED)
    val scanMode: StateFlow<ScanMode> = _scanMode

    private val _scanCoverageFlags = MutableStateFlow(ScanCoverageFlags())
    val scanCoverageFlags: StateFlow<ScanCoverageFlags> = _scanCoverageFlags

    val safAccessState: StateFlow<StorageAccessState> = storageAccessManager.accessState
        .stateIn(viewModelScope, SharingStarted.Eagerly, StorageAccessState())

    private val filteredNode: StateFlow<FileNode?> = combine(_currentNode, _filter) { node, f ->
        if (node == null) return@combine null
        if (f.isBlank()) node else applyFilter(node, f)
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    val treemapRects: StateFlow<List<TreemapRect>> = combine(
        filteredNode,
        _zoomScale,
        _focusNodePath,
        _performanceMode,
        _filter
    ) { node, zoom, focusPath, performance, filterText ->
        if (node == null) return@combine emptyList<TreemapRect>()
        if (node.isDirectory && node.children.isEmpty()) return@combine emptyList<TreemapRect>()

        val key = LayoutCacheKey(
            path = node.path,
            filter = filterText,
            zoomBucket = zoomBucket(zoom),
            focusPath = focusPath,
            performanceMode = performance
        )

        layoutCache[key] ?: TreemapLayoutEngine.layout(
            node = node,
            x = 0f,
            y = 0f,
            w = 1f,
            h = 1f,
            zoomScale = zoom,
            focusPath = focusPath,
            performanceMode = performance
        ).also { putLayoutCache(key, it) }
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val renderStats: StateFlow<RenderStats> = treemapRects
        .map { rects ->
            RenderStats(
                renderedRects = rects.size,
                aggregateRects = rects.count { it.isAggregate }
            )
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, RenderStats())

    val filteredFileCount: StateFlow<Int> = filteredNode
        .map { node -> node?.let { countFiles(it) } ?: 0 }
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val totalFileCount: StateFlow<Int> = _currentNode
        .map { node -> node?.let { countFiles(it) } ?: 0 }
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    fun startScan(force: Boolean = false) {
        if (_scanning.value) return
        if (!force && _currentNode.value != null) return
        viewModelScope.launch {
            scanInternal()
        }
    }

    fun requestSafAccess(scope: SafScope) {
        val launched = MainActivity.requestSafTreeAccess(scope)
        viewModelScope.launch {
            if (!launched) {
                _message.emit("无法打开授权入口，请返回首页后重试")
                return@launch
            }
            val label = when (scope) {
                SafScope.ANDROID_DATA -> "Android/data"
                SafScope.ANDROID_OBB -> "Android/obb"
            }
            _message.emit("请在系统文件选择器中授权 $label")
        }
    }

    fun clearSafAccess(scope: SafScope) {
        viewModelScope.launch {
            when (scope) {
                SafScope.ANDROID_DATA -> storageAccessManager.clearAndroidDataTreeUri()
                SafScope.ANDROID_OBB -> storageAccessManager.clearAndroidObbTreeUri()
            }
            _message.emit("已清除授权记录")
        }
    }

    fun navigateTo(node: FileNode) {
        if (!node.isDirectory) return
        _currentNode.value = node
        val bc = _breadcrumb.value.toMutableList()
        val idx = bc.indexOfFirst { it.path == node.path }
        if (idx >= 0) {
            _breadcrumb.value = bc.subList(0, idx + 1)
        } else {
            bc.add(node)
            _breadcrumb.value = bc
        }
        resetViewportForNavigation()
    }

    fun navigateUp(): Boolean {
        val bc = _breadcrumb.value
        if (bc.size <= 1) return false
        _breadcrumb.value = bc.dropLast(1)
        _currentNode.value = bc[bc.size - 2]
        resetViewportForNavigation()
        return true
    }

    fun setFilter(f: String) {
        _filter.value = f
        _focusNodePath.value = null
    }

    fun setQuickFilter(type: FileType?) {
        _filter.value = when (type) {
            FileType.IMAGE -> "*.jpg|*.png|*.gif|*.webp|*.heic|*.bmp"
            FileType.VIDEO -> "*.mp4|*.avi|*.mkv|*.mov|*.flv"
            FileType.AUDIO -> "*.mp3|*.wav|*.flac|*.aac|*.ogg"
            FileType.APK -> "*.apk"
            FileType.DOCUMENT -> "*.pdf|*.doc|*.docx|*.xls|*.xlsx|*.txt"
            else -> ""
        }
        _focusNodePath.value = null
    }

    fun updateViewport(scale: Float, offsetX: Float, offsetY: Float) {
        _zoomScale.value = scale.coerceIn(1f, 24f)
        _viewportOffsetX.value = offsetX
        _viewportOffsetY.value = offsetY
        if (_zoomScale.value <= 1.02f && _focusNodePath.value != null) {
            _focusNodePath.value = null
        }
    }

    fun focusOnRect(rect: TreemapRect) {
        if (!rect.node.isDirectory && !rect.isAggregate) return
        _focusNodePath.value = rect.sourcePath
    }

    fun clearFocus() {
        _focusNodePath.value = null
    }

    fun deleteNode(node: FileNode) {
        viewModelScope.launch {
            if (node.path.startsWith("saf://")) {
                _message.emit("SAF 节点暂不支持删除")
                return@launch
            }

            val ok = repo.delete(node.path, node.isDirectory)
            if (!ok) {
                _message.emit("删除失败: ${node.name}")
                return@launch
            }
            _message.emit("已删除: ${node.name}")
            scanInternal()
        }
    }

    private suspend fun scanInternal() {
        try {
            _scanning.value = true
            _progress.value = 0

            val result = repo.scanUnified { _progress.value = it }
            emitScanModeMessage(result.mode)
            emitCoverageMessage(result.coverageFlags)

            layoutCache.clear()
            _scanMode.value = result.mode
            _scanCoverageFlags.value = result.coverageFlags
            _rootNode.value = result.rootNode
            _currentNode.value = result.rootNode
            _breadcrumb.value = listOf(result.rootNode)
            resetViewportForNavigation()
        } catch (_: Throwable) {
            _message.emit("扫描失败，请检查存储权限")
        } finally {
            _scanning.value = false
        }
    }

    private suspend fun emitScanModeMessage(mode: ScanMode) {
        when (mode) {
            ScanMode.ROOT -> _message.emit("已检测到 Root，正在执行全盘增强扫描")
            ScanMode.SHIZUKU -> _message.emit("已检测到 Shizuku，正在执行全盘增强扫描")
            ScanMode.ALL_FILES -> _message.emit("已启用所有文件访问，正在从 / 扫描")
            ScanMode.LIMITED -> _message.emit("受限模式：正在扫描可访问存储根")
        }
    }

    private suspend fun emitCoverageMessage(flags: ScanCoverageFlags) {
        if (flags.restricted) {
            _message.emit("当前为受限覆盖，建议授权 Android/data 与 Android/obb")
        }
        if (!flags.hasAndroidDataSaf || !flags.hasAndroidObbSaf) {
            _message.emit("未完整授权 Android/data 与 Android/obb，部分目录可能缺失")
        }
    }

    private fun resetViewportForNavigation() {
        _zoomScale.value = 1f
        _viewportOffsetX.value = 0f
        _viewportOffsetY.value = 0f
        _focusNodePath.value = null
    }

    private fun putLayoutCache(key: LayoutCacheKey, rects: List<TreemapRect>) {
        layoutCache[key] = rects
        if (layoutCache.size > 48) {
            val oldest = layoutCache.entries.firstOrNull()?.key ?: return
            layoutCache.remove(oldest)
        }
    }

    private fun zoomBucket(scale: Float): Int = (scale.coerceIn(1f, 24f) * 4f).toInt()

    private fun applyFilter(node: FileNode, filter: String): FileNode {
        val parts = filter.split("|")
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }

        val sizeFilter = parts.firstOrNull { isSizeFilterToken(it) }
        val timeFilter = parts.firstOrNull { isTimeFilterToken(it) }
        val globs = parts.filter { isGlobToken(it) }

        val keyword = parts.firstOrNull {
            !isSizeFilterToken(it) && !isTimeFilterToken(it) && !isGlobToken(it)
        }

        val now = System.currentTimeMillis()

        fun matches(f: FileNode): Boolean {
            if (f.isDirectory) return false
            val name = f.name.lowercase()
            if (keyword != null && !name.contains(keyword)) return false
            if (globs.isNotEmpty() && globs.none { matchGlob(it, name) }) return false
            if (sizeFilter != null) {
                val bytes = parseSizeFilter(sizeFilter)
                if (bytes != null && f.size < bytes) return false
            }
            if (timeFilter != null) {
                val ms = parseTimeFilter(timeFilter)
                if (ms != null && (now - f.lastModified) < ms) return false
            }
            return true
        }

        fun filterNode(n: FileNode): FileNode {
            if (!n.isDirectory) return n
            val kids = n.children.mapNotNull { c ->
                if (c.isDirectory) {
                    val fc = filterNode(c)
                    if (fc.children.isNotEmpty()) fc else null
                } else if (matches(c)) c else null
            }.toMutableList()
            return n.copy(size = kids.sumOf { it.size }, children = kids)
        }
        return filterNode(node)
    }

    private fun isSizeFilterToken(token: String): Boolean {
        return token.startsWith(">") && (token.contains("kb") || token.contains("mb") || token.contains("gb"))
    }

    private fun isTimeFilterToken(token: String): Boolean {
        return token.startsWith(">") && (token.contains("day") || token.contains("month") || token.contains("year"))
    }

    private fun isGlobToken(token: String): Boolean {
        return token.contains("*") || token.contains("?")
    }

    private fun matchGlob(pattern: String, name: String): Boolean {
        val p = pattern
            .replace(".", "\\.")
            .replace("*", ".*")
            .replace("?", ".")
        return Regex("^$p$").matches(name)
    }

    private fun countFiles(node: FileNode): Int {
        if (!node.isDirectory) return 1
        return node.children.sumOf { countFiles(it) }
    }

    private fun parseSizeFilter(s: String): Long? {
        val num = s.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: return null
        return when {
            s.contains("gb") -> (num * 1024 * 1024 * 1024).toLong()
            s.contains("mb") -> (num * 1024 * 1024).toLong()
            s.contains("kb") -> (num * 1024).toLong()
            else -> null
        }
    }

    private fun parseTimeFilter(s: String): Long? {
        val num = s.filter { it.isDigit() }.toLongOrNull() ?: return null
        return when {
            s.contains("year") -> num * 365 * 24 * 3600_000L
            s.contains("month") -> num * 30 * 24 * 3600_000L
            s.contains("day") -> num * 24 * 3600_000L
            else -> null
        }
    }
}
