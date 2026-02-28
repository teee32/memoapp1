package com.spacesniffer.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.spacesniffer.app.data.model.FileType
import com.spacesniffer.app.data.model.TreemapRect
import com.spacesniffer.app.ui.theme.ColorApk
import com.spacesniffer.app.ui.theme.ColorAudio
import com.spacesniffer.app.ui.theme.ColorDocument
import com.spacesniffer.app.ui.theme.ColorImage
import com.spacesniffer.app.ui.theme.ColorOther
import com.spacesniffer.app.ui.theme.ColorVideo
import com.spacesniffer.app.ui.theme.PrimaryDeep
import com.spacesniffer.app.ui.theme.SurfaceCard

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 24f

data class TreemapViewport(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float
)

@OptIn(ExperimentalTextApi::class)
@Composable
fun TreemapCanvas(
    rects: List<TreemapRect>,
    modifier: Modifier = Modifier,
    viewportScale: Float = 1f,
    viewportOffsetX: Float = 0f,
    viewportOffsetY: Float = 0f,
    onViewportChange: (scale: Float, offsetX: Float, offsetY: Float) -> Unit = { _, _, _ -> },
    onTap: (TreemapRect) -> Unit = {},
    onDoubleTap: (TreemapRect) -> Unit = {},
    onLongPress: (TreemapRect) -> Unit = {}
) {
    val measurer = rememberTextMeasurer()
    val animProgress = remember { Animatable(0f) }

    LaunchedEffect(rects) {
        animProgress.snapTo(0f)
        animProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing)
        )
    }

    Canvas(
        modifier = modifier
            .pointerInput(rects, viewportScale, viewportOffsetX, viewportOffsetY) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val viewport = applyGestureTransform(
                        currentScale = viewportScale,
                        currentOffsetX = viewportOffsetX,
                        currentOffsetY = viewportOffsetY,
                        zoomDelta = zoom,
                        pan = pan,
                        centroid = centroid,
                        canvasWidth = size.width.toFloat(),
                        canvasHeight = size.height.toFloat()
                    )
                    onViewportChange(viewport.scale, viewport.offsetX, viewport.offsetY)
                }
            }
            .pointerInput(rects, viewportScale, viewportOffsetX, viewportOffsetY) {
                detectTapGestures(
                    onTap = { offset ->
                        findRect(
                            rects = rects,
                            offset = offset,
                            canvasW = size.width.toFloat(),
                            canvasH = size.height.toFloat(),
                            scale = viewportScale,
                            offsetX = viewportOffsetX,
                            offsetY = viewportOffsetY
                        )?.let(onTap)
                    },
                    onDoubleTap = { offset ->
                        val target = findRect(
                            rects = rects,
                            offset = offset,
                            canvasW = size.width.toFloat(),
                            canvasH = size.height.toFloat(),
                            scale = viewportScale,
                            offsetX = viewportOffsetX,
                            offsetY = viewportOffsetY
                        ) ?: return@detectTapGestures

                        val focusedViewport = focusRectViewport(
                            rect = target,
                            currentScale = viewportScale,
                            canvasW = size.width.toFloat(),
                            canvasH = size.height.toFloat()
                        )
                        onViewportChange(
                            focusedViewport.scale,
                            focusedViewport.offsetX,
                            focusedViewport.offsetY
                        )
                        onDoubleTap(target)
                    },
                    onLongPress = { offset ->
                        findRect(
                            rects = rects,
                            offset = offset,
                            canvasW = size.width.toFloat(),
                            canvasH = size.height.toFloat(),
                            scale = viewportScale,
                            offsetX = viewportOffsetX,
                            offsetY = viewportOffsetY
                        )?.let(onLongPress)
                    }
                )
            }
    ) {
        val canvasW = size.width
        val canvasH = size.height
        val viewScale = viewportScale.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val clampedOffset = clampOffset(
            scale = viewScale,
            offsetX = viewportOffsetX,
            offsetY = viewportOffsetY,
            canvasW = canvasW,
            canvasH = canvasH
        )

        val scaleAnim = animProgress.value * 0.1f + 0.9f
        val alphaAnim = animProgress.value

        withTransform({
            translate(left = clampedOffset.x, top = clampedOffset.y)
            scale(scaleX = viewScale, scaleY = viewScale, pivot = Offset.Zero)
        }) {
            for (r in rects) {
                val px = r.x * canvasW
                val py = r.y * canvasH
                val pw = r.w * canvasW
                val ph = r.h * canvasH

                val inset = innerInset(pw, ph)
                val innerW = pw - inset * 2
                val innerH = ph - inset * 2
                val displayW = innerW * viewScale
                val displayH = innerH * viewScale
                if (displayW < 0.8f || displayH < 0.8f) continue

                val isDir = r.node.isDirectory
                val baseColor = colorFor(r.node.fileType, isDir).copy(alpha = alphaAnim)
                val radius = (minOf(innerW, innerH) * 0.12f).coerceIn(3f, 14f)

                scale(scaleAnim, Offset(px + inset + innerW / 2, py + inset + innerH / 2)) {
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.04f * alphaAnim),
                        topLeft = Offset(px + inset + 1f, py + inset + 1f),
                        size = Size(innerW, innerH),
                        cornerRadius = CornerRadius(radius, radius)
                    )

                    drawRoundRect(
                        color = baseColor,
                        topLeft = Offset(px + inset, py + inset),
                        size = Size(innerW, innerH),
                        cornerRadius = CornerRadius(radius, radius)
                    )

                    if (isDir) {
                        drawRoundRect(
                            color = Color(0xFFCBCBCB).copy(alpha = alphaAnim),
                            topLeft = Offset(px + inset, py + inset),
                            size = Size(innerW, innerH),
                            cornerRadius = CornerRadius(radius, radius),
                            style = Stroke(width = 1f)
                        )
                    }

                    val textColor = if (isDir) PrimaryDeep.copy(alpha = alphaAnim) else Color.Black.copy(alpha = alphaAnim)
                    if (displayW >= 48f && displayH >= 28f) {
                        val label = r.node.name
                        val showSize = displayW >= 104f && displayH >= 56f
                        val body = if (showSize) "$label\n${formatSize(r.node.size)}" else label
                        val textStyle = TextStyle(
                            color = textColor,
                            fontSize = if (showSize) 10.sp else 11.sp,
                            fontWeight = FontWeight.Bold,
                            shadow = if (!isDir) {
                                Shadow(
                                    color = Color.White.copy(alpha = 0.35f * alphaAnim),
                                    blurRadius = 2f
                                )
                            } else {
                                null
                            }
                        )
                        val layout = measurer.measure(
                            AnnotatedString(body),
                            style = textStyle,
                            maxLines = if (showSize) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                            constraints = Constraints(
                                maxWidth = (innerW - 10f).toInt().coerceAtLeast(1)
                            )
                        )
                        drawText(layout, topLeft = Offset(px + inset + 5f, py + inset + 4f))
                    }
                }
            }
        }
    }
}

private fun applyGestureTransform(
    currentScale: Float,
    currentOffsetX: Float,
    currentOffsetY: Float,
    zoomDelta: Float,
    pan: Offset,
    centroid: Offset,
    canvasWidth: Float,
    canvasHeight: Float
): TreemapViewport {
    val oldScale = currentScale.coerceIn(MIN_ZOOM, MAX_ZOOM)
    val newScale = (oldScale * zoomDelta).coerceIn(MIN_ZOOM, MAX_ZOOM)

    val layoutX = (centroid.x - currentOffsetX) / oldScale.coerceAtLeast(MIN_ZOOM)
    val layoutY = (centroid.y - currentOffsetY) / oldScale.coerceAtLeast(MIN_ZOOM)

    val rawOffsetX = centroid.x - layoutX * newScale + pan.x
    val rawOffsetY = centroid.y - layoutY * newScale + pan.y

    val clamped = clampOffset(
        scale = newScale,
        offsetX = rawOffsetX,
        offsetY = rawOffsetY,
        canvasW = canvasWidth,
        canvasH = canvasHeight
    )

    return TreemapViewport(
        scale = newScale,
        offsetX = clamped.x,
        offsetY = clamped.y
    )
}

private fun focusRectViewport(
    rect: TreemapRect,
    currentScale: Float,
    canvasW: Float,
    canvasH: Float
): TreemapViewport {
    val targetScale = (currentScale.coerceIn(MIN_ZOOM, MAX_ZOOM) * 1.8f).coerceIn(MIN_ZOOM, MAX_ZOOM)
    val centerX = (rect.x + rect.w / 2f) * canvasW
    val centerY = (rect.y + rect.h / 2f) * canvasH

    val rawOffsetX = canvasW / 2f - centerX * targetScale
    val rawOffsetY = canvasH / 2f - centerY * targetScale
    val clamped = clampOffset(targetScale, rawOffsetX, rawOffsetY, canvasW, canvasH)

    return TreemapViewport(
        scale = targetScale,
        offsetX = clamped.x,
        offsetY = clamped.y
    )
}

private fun clampOffset(
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    canvasW: Float,
    canvasH: Float
): Offset {
    val scaledW = canvasW * scale
    val scaledH = canvasH * scale

    val minX = (canvasW - scaledW).coerceAtMost(0f)
    val minY = (canvasH - scaledH).coerceAtMost(0f)
    val clampedX = offsetX.coerceIn(minX, 0f)
    val clampedY = offsetY.coerceIn(minY, 0f)

    return Offset(clampedX, clampedY)
}

private fun innerInset(width: Float, height: Float): Float {
    return (minOf(width, height) * 0.02f).coerceIn(0.8f, 2f)
}

private fun formatSize(size: Long): String {
    val kb = 1024f
    val mb = kb * 1024
    val gb = mb * 1024
    return when {
        size >= gb -> String.format("%.1fGB", size / gb)
        size >= mb -> String.format("%.1fMB", size / mb)
        size >= kb -> String.format("%.1fKB", size / kb)
        else -> "${size}B"
    }
}

private fun colorFor(type: FileType, isDir: Boolean): Color =
    if (isDir) SurfaceCard else when (type) {
        FileType.IMAGE -> ColorImage
        FileType.VIDEO -> ColorVideo
        FileType.AUDIO -> ColorAudio
        FileType.APK -> ColorApk
        FileType.DOCUMENT -> ColorDocument
        FileType.OTHER -> ColorOther
    }

private fun findRect(
    rects: List<TreemapRect>,
    offset: Offset,
    canvasW: Float,
    canvasH: Float,
    scale: Float,
    offsetX: Float,
    offsetY: Float
): TreemapRect? {
    val clampedScale = scale.coerceIn(MIN_ZOOM, MAX_ZOOM)
    val layoutX = (offset.x - offsetX) / clampedScale
    val layoutY = (offset.y - offsetY) / clampedScale

    return rects.findLast { r ->
        val px = r.x * canvasW
        val py = r.y * canvasH
        val pw = r.w * canvasW
        val ph = r.h * canvasH
        val inset = innerInset(pw, ph)
        val left = px + inset
        val top = py + inset
        val right = px + pw - inset
        val bottom = py + ph - inset
        layoutX in left..right && layoutY in top..bottom
    }
}
