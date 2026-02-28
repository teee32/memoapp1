package com.spacesniffer.app.data.repository

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import com.spacesniffer.app.data.model.FileNode
import com.spacesniffer.app.data.prefs.StorageAccessManager
import com.spacesniffer.app.data.prefs.StorageAccessState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File

enum class ScanMode {
    ROOT,
    SHIZUKU,
    ALL_FILES,
    LIMITED
}

data class ScanCoverageFlags(
    val safMerged: Boolean = false,
    val restricted: Boolean = true,
    val hasAndroidDataSaf: Boolean = false,
    val hasAndroidObbSaf: Boolean = false
)

data class ScanResult(
    val rootNode: FileNode,
    val mode: ScanMode,
    val coverageFlags: ScanCoverageFlags
)

class StorageRepository(private val context: Context) {

    private data class ScanState(
        var count: Int = 0,
        val visited: MutableSet<String> = hashSetOf()
    )

    private data class CommandResult(
        val exitCode: Int,
        val output: String
    )

    private data class RootEntry(
        val name: String,
        val isDirectory: Boolean
    )

    private val blockedRootPrefixes = listOf("/proc", "/sys", "/dev")
    private val storageAccessManager = StorageAccessManager(context)
    private var rootAvailableCache: Boolean? = null
    private var shizukuAvailableCache: Boolean? = null

    suspend fun scan(
        root: File,
        onProgress: (Int) -> Unit = {}
    ): FileNode = withContext(Dispatchers.IO) {
        scanFile(root, ScanState(), onProgress)
    }

    suspend fun scanRoots(
        roots: List<File>,
        onProgress: (Int) -> Unit = {}
    ): FileNode = withContext(Dispatchers.IO) {
        val state = ScanState()
        val uniqueRoots = roots.distinctBy { canonicalOrAbsolute(it) }
        val children = uniqueRoots.map { scanFile(it, state, onProgress) }.toMutableList()
        FileNode(
            name = "全部存储",
            path = "/",
            size = children.sumOf { it.size },
            isDirectory = true,
            lastModified = System.currentTimeMillis(),
            children = children
        )
    }

    suspend fun scanWithRoot(
        roots: List<File>,
        onProgress: (Int) -> Unit = {}
    ): FileNode = withContext(Dispatchers.IO) {
        val state = ScanState()
        val children = mutableListOf<FileNode>()

        roots.distinctBy { canonicalOrAbsolute(it) }
            .forEach { children += scanFile(it, state, onProgress) }

        getRootCandidatePaths().forEach { path ->
            children += scanRootPath(path, state, onProgress, knownDirectory = true)
        }

        if (children.size == 1) return@withContext children.first()

        FileNode(
            name = "全部存储",
            path = "/",
            size = children.sumOf { it.size },
            isDirectory = true,
            lastModified = System.currentTimeMillis(),
            children = children
        )
    }

    suspend fun scanFromFilesystemRoot(
        onProgress: (Int) -> Unit = {}
    ): FileNode = withContext(Dispatchers.IO) {
        scanFile(File("/"), ScanState(), onProgress)
    }

    suspend fun scanFromRootWithRoot(
        onProgress: (Int) -> Unit = {}
    ): FileNode = withContext(Dispatchers.IO) {
        scanRootPath("/", ScanState(), onProgress, knownDirectory = true)
    }

    suspend fun scanUnified(
        onProgress: (Int) -> Unit = {}
    ): ScanResult = withContext(Dispatchers.IO) {
        val rootMode = isRootAvailable()
        val shizukuMode = !rootMode && isShizukuAvailable()
        val allFilesMode = !rootMode && !shizukuMode && hasAllFilesAccessGranted()
        val accessState = storageAccessManager.getAccessState()

        val mode = when {
            rootMode -> ScanMode.ROOT
            shizukuMode -> ScanMode.SHIZUKU
            allFilesMode -> ScanMode.ALL_FILES
            else -> ScanMode.LIMITED
        }

        val baseRoot = when (mode) {
            ScanMode.ROOT,
            ScanMode.SHIZUKU -> scanRootWithFallback(onProgress)
            ScanMode.ALL_FILES -> scanFile(File("/"), ScanState(), onProgress)
            ScanMode.LIMITED -> scanStorageRoots(onProgress)
        }

        val (rootNode, safMerged) = mergeSafNodes(baseRoot, accessState, onProgress)
        ScanResult(
            rootNode = rootNode,
            mode = mode,
            coverageFlags = ScanCoverageFlags(
                safMerged = safMerged,
                restricted = mode == ScanMode.LIMITED,
                hasAndroidDataSaf = accessState.hasAndroidDataAccess,
                hasAndroidObbSaf = accessState.hasAndroidObbAccess
            )
        )
    }

    fun isRootAvailable(): Boolean {
        rootAvailableCache?.let { return it }
        val available = detectRootAvailable()
        rootAvailableCache = available
        return available
    }

    fun isShizukuAvailable(): Boolean {
        shizukuAvailableCache?.let { return it }
        val available = detectShizukuAvailable()
        shizukuAvailableCache = available
        return available
    }

    private fun detectShizukuAvailable(): Boolean {
        if (!Shizuku.pingBinder()) return false
        return runCatching {
            Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    suspend fun delete(path: String, isDirectory: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (path.startsWith("saf://")) return@withContext false
        val target = File(path)
        if (!target.exists()) return@withContext false
        if (isDirectory) target.deleteRecursively() else target.delete()
    }

    fun getStorageRoots(): List<File> {
        val roots = linkedMapOf<String, File>()

        fun addRoot(file: File?) {
            if (file == null || !file.exists()) return
            val canonical = canonicalOrAbsolute(file)
            if (isBlockedRootPath(canonical)) return
            roots[canonical] = file
        }

        addRoot(Environment.getExternalStorageDirectory())
        addRoot(File("/storage/emulated/0"))
        addRoot(File("/sdcard"))

        context.getExternalFilesDirs(null).forEach { dir ->
            if (dir == null) return@forEach
            val idx = dir.absolutePath.indexOf("/Android/")
            if (idx > 0) addRoot(File(dir.absolutePath.substring(0, idx)))
        }

        context.externalMediaDirs.forEach { dir ->
            if (dir == null) return@forEach
            val idx = dir.absolutePath.indexOf("/Android/")
            if (idx > 0) addRoot(File(dir.absolutePath.substring(0, idx)))
        }

        File("/storage").listFiles()
            ?.forEach { candidate ->
                if (!candidate.isDirectory) return@forEach
                val name = candidate.name.lowercase()
                if (name == "self") return@forEach
                addRoot(candidate)
            }

        // Keep specific roots and avoid collapsing everything into "/".
        if (roots.isEmpty()) addRoot(File("/"))

        val ordered = roots.values.sortedByDescending { canonicalOrAbsolute(it).length }
        val filtered = mutableListOf<File>()

        fun isSameOrParent(path: String, child: String): Boolean {
            if (path == child) return true
            return if (path == "/") child.startsWith("/") else child.startsWith("$path/")
        }

        for (candidate in ordered) {
            val candidatePath = canonicalOrAbsolute(candidate)
            val shadowed = filtered.any { child ->
                isSameOrParent(candidatePath, canonicalOrAbsolute(child))
            }
            if (!shadowed) filtered.add(candidate)
        }

        return filtered.sortedBy { canonicalOrAbsolute(it).length }
    }

    private fun scanStorageRoots(onProgress: (Int) -> Unit): FileNode {
        val roots = getStorageRoots()
        val state = ScanState()
        val uniqueRoots = roots.distinctBy { canonicalOrAbsolute(it) }
        val children = uniqueRoots.map { scanFile(it, state, onProgress) }.toMutableList()
        return FileNode(
            name = "全部存储",
            path = "/",
            size = children.sumOf { it.size },
            isDirectory = true,
            lastModified = System.currentTimeMillis(),
            children = children
        )
    }

    private fun scanRootWithFallback(onProgress: (Int) -> Unit): FileNode {
        val state = ScanState()
        val rootScan = runCatching {
            scanRootPath("/", state, onProgress, knownDirectory = true)
        }.getOrNull()

        val children = mutableListOf<FileNode>()
        val rootChildPaths = rootScan?.children
            ?.asSequence()
            ?.map { it.path }
            ?.toSet()
            ?: emptySet()

        if (rootScan != null && rootScan.size > 0L) {
            children += rootScan
        }

        val needsFallback = rootScan == null || rootScan.size == 0L
        getRootCandidatePaths().forEach { path ->
            val missingFromRoot = path !in rootChildPaths
            if (needsFallback || missingFromRoot) {
                runCatching {
                    scanRootPath(path, state, onProgress, knownDirectory = true)
                }.getOrNull()?.let(children::add)
            }
        }

        return when {
            children.isEmpty() -> FileNode(
                name = "/",
                path = "/",
                size = 0,
                isDirectory = true,
                lastModified = 0L,
                children = mutableListOf()
            )
            children.size == 1 && children.first().path == "/" -> children.first()
            else -> FileNode(
                name = "全部存储",
                path = "/",
                size = children.sumOf { it.size },
                isDirectory = true,
                lastModified = System.currentTimeMillis(),
                children = children
            )
        }
    }

    private fun mergeSafNodes(
        baseRoot: FileNode,
        accessState: StorageAccessState,
        onProgress: (Int) -> Unit
    ): Pair<FileNode, Boolean> {
        val mergedChildren = baseRoot.children.toMutableList()
        var safMerged = false

        fun appendSafNode(treeUri: Uri?, label: String, display: String) {
            if (treeUri == null) return
            val node = scanSafTree(treeUri, label, onProgress)
            val hasContent = node.size > 0L || node.children.isNotEmpty()
            if (!hasContent) return
            val existingIndex = mergedChildren.indexOfFirst { it.path == node.path }
            val displayNode = node.copy(name = display)
            if (existingIndex >= 0) {
                mergedChildren[existingIndex] = displayNode
            } else {
                mergedChildren += displayNode
            }
            safMerged = true
        }

        appendSafNode(accessState.androidDataTreeUri, "android_data", "Android/data")
        appendSafNode(accessState.androidObbTreeUri, "android_obb", "Android/obb")

        val mergedRoot = baseRoot.copy(
            name = if (baseRoot.path == "/") "全部存储" else baseRoot.name,
            size = mergedChildren.sumOf { it.size },
            children = mergedChildren
        )
        return mergedRoot to safMerged
    }

    private fun scanSafTree(
        treeUri: Uri,
        label: String,
        onProgress: (Int) -> Unit
    ): FileNode {
        val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull()
            ?: return emptySafNode(label)

        val state = ScanState()
        val basePath = "saf://$label"
        return runCatching {
            scanDocumentFile(
                file = root,
                state = state,
                onProgress = onProgress,
                fallbackName = label,
                currentPath = basePath
            )
        }.getOrElse {
            emptySafNode(label)
        }
    }

    private fun hasAllFilesAccessGranted(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()
    }

    private fun scanFile(
        file: File,
        state: ScanState,
        onProgress: (Int) -> Unit
    ): FileNode {
        val canonical = canonicalOrAbsolute(file)
        if (!state.visited.add(canonical)) {
            return FileNode(file.name.ifBlank { canonical }, canonical, 0, file.isDirectory, file.lastModified())
        }
        if (isBlockedRootPath(canonical)) {
            return FileNode(file.name.ifBlank { canonical }, canonical, 0, file.isDirectory, file.lastModified())
        }
        if (file.isFile) {
            state.count++
            if (state.count % 200 == 0) onProgress(state.count)
            return FileNode(file.name, canonical, file.length(), false, file.lastModified())
        }

        val children = safeListFiles(file)
            .mapNotNull {
                val childPath = canonicalOrAbsolute(it)
                if (isBlockedRootPath(childPath)) null else scanFile(it, state, onProgress)
            }
            .toMutableList()
        val size = children.sumOf { it.size }
        state.count++
        if (state.count % 200 == 0) onProgress(state.count)
        return FileNode(
            name = file.name.ifBlank { canonical },
            path = canonical,
            size = size,
            isDirectory = true,
            lastModified = file.lastModified(),
            children = children
        )
    }

    private fun scanRootPath(
        rawPath: String,
        state: ScanState,
        onProgress: (Int) -> Unit,
        knownDirectory: Boolean? = null
    ): FileNode {
        val path = normalizePath(rawPath)
        val key = "root:$path"

        if (!state.visited.add(key)) {
            return FileNode(path.substringAfterLast('/').ifBlank { path }, path, 0, knownDirectory == true, 0)
        }

        if (isBlockedRootPath(path)) {
            return FileNode(path.substringAfterLast('/').ifBlank { path }, path, 0, knownDirectory == true, 0)
        }

        val isDirectory = knownDirectory ?: rootIsDirectory(path)
        val name = if (path == "/") "/" else path.substringAfterLast('/').ifBlank { path }

        if (!isDirectory || rootIsSymlink(path)) {
            val (size, modifiedAt) = rootFileMeta(path)
            state.count++
            if (state.count % 200 == 0) onProgress(state.count)
            return FileNode(
                name = name,
                path = path,
                size = size,
                isDirectory = false,
                lastModified = modifiedAt
            )
        }

        val children = rootListEntries(path)
            .mapNotNull { entry ->
                if (entry.name == "." || entry.name == "..") return@mapNotNull null
                val childPath = if (path == "/") "/${entry.name}" else "$path/${entry.name}"
                if (isBlockedRootPath(childPath)) return@mapNotNull null
                scanRootPath(childPath, state, onProgress, entry.isDirectory)
            }
            .toMutableList()

        val size = children.sumOf { it.size }
        state.count++
        if (state.count % 200 == 0) onProgress(state.count)
        return FileNode(
            name = name,
            path = path,
            size = size,
            isDirectory = true,
            lastModified = rootLastModified(path),
            children = children
        )
    }

    private fun scanDocumentFile(
        file: DocumentFile,
        state: ScanState,
        onProgress: (Int) -> Unit,
        fallbackName: String,
        currentPath: String
    ): FileNode {
        if (!state.visited.add(currentPath)) {
            return FileNode(
                name = file.name ?: fallbackName,
                path = currentPath,
                size = 0,
                isDirectory = file.isDirectory,
                lastModified = file.lastModified().coerceAtLeast(0L)
            )
        }

        if (!file.isDirectory) {
            state.count++
            if (state.count % 200 == 0) onProgress(state.count)
            return FileNode(
                name = file.name ?: fallbackName,
                path = currentPath,
                size = file.length().coerceAtLeast(0L),
                isDirectory = false,
                lastModified = file.lastModified().coerceAtLeast(0L)
            )
        }

        val children = runCatching { file.listFiles().toList() }.getOrDefault(emptyList())
            .mapNotNull { child ->
                val childName = child.name ?: "unknown"
                runCatching {
                    scanDocumentFile(
                        file = child,
                        state = state,
                        onProgress = onProgress,
                        fallbackName = childName,
                        currentPath = "$currentPath/$childName"
                    )
                }.getOrNull()
            }
            .toMutableList()

        val size = children.sumOf { it.size }
        state.count++
        if (state.count % 200 == 0) onProgress(state.count)

        return FileNode(
            name = file.name ?: fallbackName,
            path = currentPath,
            size = size,
            isDirectory = true,
            lastModified = file.lastModified().coerceAtLeast(0L),
            children = children
        )
    }

    private fun emptySafNode(label: String): FileNode {
        return FileNode(
            name = label,
            path = "saf://$label",
            size = 0,
            isDirectory = true,
            lastModified = System.currentTimeMillis(),
            children = mutableListOf()
        )
    }

    private fun rootListEntries(path: String): List<RootEntry> {
        val output = execPrivilegedRead("ls -A1p ${shellQuote(path)}") ?: return emptyList()
        if (output.isBlank()) return emptyList()

        return output.lineSequence()
            .mapNotNull { line ->
                val row = line.trimEnd()
                if (row.isBlank()) return@mapNotNull null
                val isDir = row.endsWith("/")
                val name = if (isDir) row.dropLast(1) else row
                if (name.isBlank()) return@mapNotNull null
                RootEntry(name = name, isDirectory = isDir)
            }
            .toList()
    }

    private fun rootFileMeta(path: String): Pair<Long, Long> {
        val size = execPrivilegedRead("stat -c %s ${shellQuote(path)}")?.toLongOrNull() ?: 0L
        val tsSec = execPrivilegedRead("stat -c %Y ${shellQuote(path)}")?.toLongOrNull() ?: 0L
        val tsMs = if (tsSec > 0) tsSec * 1000 else 0L
        return size to tsMs
    }

    private fun rootLastModified(path: String): Long {
        val tsSec = execPrivilegedRead("stat -c %Y ${shellQuote(path)}")?.toLongOrNull() ?: 0L
        return if (tsSec > 0) tsSec * 1000 else 0L
    }

    private fun rootIsDirectory(path: String): Boolean {
        return execPrivilegedStatus("test -d ${shellQuote(path)}") == 0
    }

    private fun rootIsSymlink(path: String): Boolean {
        return execPrivilegedStatus("test -L ${shellQuote(path)}") == 0
    }

    private fun getRootCandidatePaths(): List<String> {
        val candidates = listOf("/data", "/system", "/vendor", "/product", "/metadata", "/apex")
        return candidates.filter { execPrivilegedStatus("test -e ${shellQuote(it)}") == 0 }
    }

    private fun detectRootAvailable(): Boolean {
        val result = runCommand(listOf("su", "-c", "id")) ?: return false
        if (result.exitCode != 0) return false
        return result.output.contains("uid=0")
    }

    private fun execPrivilegedStatus(command: String): Int? {
        if (isRootAvailable()) {
            return runCommand(listOf("su", "-c", command))?.exitCode
        }
        if (isShizukuAvailable()) {
            return runShizukuCommand(command)?.exitCode
        }
        return null
    }

    private fun execPrivilegedRead(command: String): String? {
        if (isRootAvailable()) {
            val result = runCommand(listOf("su", "-c", command)) ?: return null
            if (result.exitCode != 0) return null
            return result.output.trimEnd('\n', '\r')
        }
        if (isShizukuAvailable()) {
            val result = runShizukuCommand(command) ?: return null
            if (result.exitCode != 0) return null
            return result.output.trimEnd('\n', '\r')
        }
        return null
    }

    private fun runShizukuCommand(command: String): CommandResult? {
        return runCatching {
            val process = Shizuku.newProcess(arrayOf("sh", "-c", command), null, null)
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val code = process.waitFor()
            CommandResult(code, output)
        }.getOrNull()
    }

    private fun runCommand(args: List<String>): CommandResult? {
        return runCatching {
            val process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val code = process.waitFor()
            CommandResult(code, output)
        }.getOrNull()
    }

    private fun isBlockedRootPath(path: String): Boolean {
        return blockedRootPrefixes.any { path == it || path.startsWith("$it/") }
    }

    private fun safeListFiles(file: File): Array<File> {
        return runCatching { file.listFiles() ?: emptyArray() }.getOrDefault(emptyArray())
    }

    private fun canonicalOrAbsolute(file: File): String {
        return runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
    }

    private fun normalizePath(path: String): String {
        if (path == "/") return path
        return path.trimEnd('/').ifBlank { "/" }
    }

    private fun shellQuote(raw: String): String {
        return "'" + raw.replace("'", "'\\''") + "'"
    }
}
