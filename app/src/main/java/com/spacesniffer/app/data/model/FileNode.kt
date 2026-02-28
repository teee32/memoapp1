package com.spacesniffer.app.data.model

data class FileNode(
    val name: String,
    val path: String,
    val size: Long,
    val isDirectory: Boolean,
    val lastModified: Long = 0,
    val children: MutableList<FileNode> = mutableListOf()
) {
    val extension: String get() = name.substringAfterLast('.', "").lowercase()

    val fileType: FileType get() = when (extension) {
        "jpg", "jpeg", "png", "gif", "bmp", "webp", "svg", "heic" -> FileType.IMAGE
        "mp4", "avi", "mkv", "mov", "flv", "wmv", "3gp" -> FileType.VIDEO
        "mp3", "wav", "flac", "aac", "ogg", "m4a" -> FileType.AUDIO
        "apk", "xapk" -> FileType.APK
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv" -> FileType.DOCUMENT
        else -> FileType.OTHER
    }
}

enum class FileType { IMAGE, VIDEO, AUDIO, APK, DOCUMENT, OTHER }

data class TreemapRect(
    val node: FileNode,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val sourcePath: String = node.path,
    val isAggregate: Boolean = false,
    val aggregateChildrenCount: Int = 0
)
