package com.spacesniffer.app.domain

import com.spacesniffer.app.data.model.FileNode
import com.spacesniffer.app.data.model.TreemapRect
import kotlin.math.pow

object TreemapLayoutEngine {

    private const val EPSILON = 0.0001f
    private const val BASE_MIN_VISIBLE_RATIO = 0.0008f
    private const val WEIGHT_EXPONENT = 0.60
    private const val SOFTENING_RATIO = 0.06f
    private const val MAX_DOMINANT_SHARE = 0.72f
    private const val OTHERS_SUFFIX = "/__others__"

    private data class WeightedNode(
        val node: FileNode,
        val weight: Float,
        val isAggregate: Boolean = false,
        val aggregateChildrenCount: Int = 0
    )

    fun layout(
        node: FileNode,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        zoomScale: Float = 1f,
        focusPath: String? = null,
        performanceMode: Boolean = true
    ): List<TreemapRect> {
        val normalizedZoom = zoomScale.coerceIn(1f, 24f)
        val focusNode = resolveFocusNode(node, focusPath, normalizedZoom, performanceMode)
        val children = balanceDominance(
            prepareChildren(focusNode, normalizedZoom, performanceMode)
                .sortedByDescending { it.weight }
        )
        if (children.isEmpty()) {
            return listOf(
                TreemapRect(
                    node = focusNode,
                    x = x,
                    y = y,
                    w = w,
                    h = h,
                    sourcePath = focusNode.path
                )
            )
        }
        val total = children.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(EPSILON)
        return squarify(children, total, x, y, w, h)
    }

    private fun resolveFocusNode(
        root: FileNode,
        focusPath: String?,
        zoomScale: Float,
        performanceMode: Boolean
    ): FileNode {
        if (focusPath.isNullOrBlank() || focusPath == root.path) return root

        if (focusPath.endsWith(OTHERS_SUFFIX)) {
            val parentPath = focusPath.removeSuffix(OTHERS_SUFFIX).ifBlank { "/" }
            val parent = findNodeByPath(root, parentPath)
            if (parent != null && parent.isDirectory && parent.children.isNotEmpty()) {
                val prepared = prepareChildren(parent, zoomScale, performanceMode)
                val aggregate = prepared.firstOrNull { it.isAggregate && it.node.path == focusPath }
                if (aggregate != null) {
                    return FileNode(
                        name = aggregate.node.name,
                        path = focusPath,
                        size = aggregate.node.children.sumOf { it.size },
                        isDirectory = true,
                        lastModified = System.currentTimeMillis(),
                        children = aggregate.node.children.toMutableList()
                    )
                }
                return parent
            }
        }

        val focused = findNodeByPath(root, focusPath) ?: return root
        return if (focused.isDirectory && focused.children.isNotEmpty()) focused else root
    }

    private fun findNodeByPath(node: FileNode, path: String): FileNode? {
        if (node.path == path) return node
        if (!node.isDirectory) return null
        node.children.forEach { child ->
            val match = findNodeByPath(child, path)
            if (match != null) return match
        }
        return null
    }

    private fun prepareChildren(
        node: FileNode,
        zoomScale: Float,
        performanceMode: Boolean
    ): List<WeightedNode> {
        val children = node.children.filter { it.size > 0 }
        if (children.isEmpty()) return emptyList()

        val totalRaw = children.sumOf { it.size }.toFloat().coerceAtLeast(EPSILON)
        val baseline = ((totalRaw * SOFTENING_RATIO) / children.size)
            .coerceAtLeast(1f)

        val weighted = children.map {
            WeightedNode(
                node = it,
                weight = (it.size.toFloat() + baseline)
                    .toDouble()
                    .coerceAtLeast(1.0)
                    .pow(WEIGHT_EXPONENT)
                    .toFloat()
            )
        }

        if (!performanceMode) return weighted

        val total = weighted.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(EPSILON)
        val minVisibleRatio = visibleRatioForZoom(zoomScale)
        if (minVisibleRatio <= EPSILON) return weighted

        val minVisibleWeight = total * minVisibleRatio
        val major = weighted.filter { it.weight >= minVisibleWeight }
        val minor = weighted.filter { it.weight < minVisibleWeight }

        if (major.isEmpty() || minor.size <= 1) return weighted

        val othersNode = FileNode(
            name = "其他(${minor.size})",
            path = othersPath(node.path),
            size = minor.sumOf { it.node.size },
            isDirectory = true,
            lastModified = System.currentTimeMillis(),
            children = minor.map { it.node }.toMutableList()
        )

        val othersWeight = minor.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(EPSILON)
        return major + WeightedNode(
            node = othersNode,
            weight = othersWeight,
            isAggregate = true,
            aggregateChildrenCount = minor.size
        )
    }

    private fun visibleRatioForZoom(zoomScale: Float): Float {
        val normalized = ((zoomScale - 1f) / 23f).coerceIn(0f, 1f)
        val factor = (1f - normalized).toDouble().pow(2.4).toFloat()
        return BASE_MIN_VISIBLE_RATIO * factor
    }

    private fun othersPath(parentPath: String): String {
        val normalizedParent = if (parentPath == "/") "" else parentPath.trimEnd('/')
        return "$normalizedParent$OTHERS_SUFFIX"
    }

    private fun balanceDominance(items: List<WeightedNode>): List<WeightedNode> {
        if (items.size < 2) return items

        val total = items.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(EPSILON)
        val dominantIndex = items.indices.maxByOrNull { items[it].weight } ?: return items
        val dominant = items[dominantIndex]
        val maxAllowed = total * MAX_DOMINANT_SHARE
        if (dominant.weight <= maxAllowed) return items

        val othersTotal = (total - dominant.weight).coerceAtLeast(EPSILON)
        val excess = dominant.weight - maxAllowed

        return items.mapIndexed { idx, item ->
            if (idx == dominantIndex) {
                item.copy(weight = maxAllowed)
            } else {
                val delta = excess * (item.weight / othersTotal)
                item.copy(weight = item.weight + delta)
            }
        }
    }

    private fun squarify(
        items: List<WeightedNode>,
        totalWeight: Float,
        x: Float,
        y: Float,
        w: Float,
        h: Float
    ): List<TreemapRect> {
        if (items.isEmpty() || w <= 0 || h <= 0) return emptyList()
        if (items.size == 1) {
            val item = items[0]
            return listOf(
                TreemapRect(
                    node = item.node,
                    x = x,
                    y = y,
                    w = w,
                    h = h,
                    sourcePath = item.node.path,
                    isAggregate = item.isAggregate,
                    aggregateChildrenCount = item.aggregateChildrenCount
                )
            )
        }

        val result = mutableListOf<TreemapRect>()
        var remaining = items
        var cx = x
        var cy = y
        var cw = w
        var ch = h
        var remWeight = totalWeight.coerceAtLeast(EPSILON)

        while (remaining.isNotEmpty() && cw > EPSILON && ch > EPSILON) {
            val shortSide = minOf(cw, ch).coerceAtLeast(EPSILON)
            val row = mutableListOf<WeightedNode>()
            var rowWeight = 0f
            var bestRatio = Float.MAX_VALUE

            for (item in remaining) {
                val testWeight = rowWeight + item.weight
                val ratio = worstRatio(row + item, testWeight, shortSide, remWeight, cw * ch)
                if (ratio <= bestRatio) {
                    row.add(item)
                    rowWeight = testWeight
                    bestRatio = ratio
                } else {
                    break
                }
            }

            if (row.isEmpty()) {
                row.add(remaining[0])
                rowWeight = remaining[0].weight
            }

            val availableArea = (cw * ch).coerceAtLeast(EPSILON)
            val rowArea = ((rowWeight / remWeight.coerceAtLeast(EPSILON)) * availableArea).coerceAtLeast(EPSILON)
            val horizontal = cw >= ch
            val base = if (horizontal) ch else cw
            val rowSpan = (rowArea / base.coerceAtLeast(EPSILON)).coerceAtLeast(EPSILON)

            var offset = 0f
            for (item in row) {
                val frac = item.weight / rowWeight.coerceAtLeast(EPSILON)
                val span = (if (horizontal) ch * frac else cw * frac).coerceAtLeast(EPSILON)
                if (horizontal) {
                    result.add(
                        TreemapRect(
                            node = item.node,
                            x = cx,
                            y = cy + offset,
                            w = rowSpan,
                            h = span,
                            sourcePath = item.node.path,
                            isAggregate = item.isAggregate,
                            aggregateChildrenCount = item.aggregateChildrenCount
                        )
                    )
                } else {
                    result.add(
                        TreemapRect(
                            node = item.node,
                            x = cx + offset,
                            y = cy,
                            w = span,
                            h = rowSpan,
                            sourcePath = item.node.path,
                            isAggregate = item.isAggregate,
                            aggregateChildrenCount = item.aggregateChildrenCount
                        )
                    )
                }
                offset += span
            }

            if (horizontal) {
                cx += rowSpan
                cw = (cw - rowSpan).coerceAtLeast(0f)
            } else {
                cy += rowSpan
                ch = (ch - rowSpan).coerceAtLeast(0f)
            }

            remWeight = (remWeight - rowWeight).coerceAtLeast(EPSILON)
            remaining = remaining.drop(row.size)
        }

        return result
    }

    private fun worstRatio(
        row: List<WeightedNode>,
        rowWeight: Float,
        shortSide: Float,
        totalWeight: Float,
        totalArea: Float
    ): Float {
        if (row.isEmpty() || totalWeight <= EPSILON) return Float.MAX_VALUE

        val rowArea = (rowWeight / totalWeight.coerceAtLeast(EPSILON)) * totalArea.coerceAtLeast(EPSILON)
        val side = rowArea / shortSide.coerceAtLeast(EPSILON)

        var worst = 0f
        for (item in row) {
            val itemArea = (item.weight / totalWeight.coerceAtLeast(EPSILON)) * totalArea.coerceAtLeast(EPSILON)
            val itemSide = itemArea / side.coerceAtLeast(EPSILON)
            val safeSide = side.coerceAtLeast(EPSILON)
            val safeItemSide = itemSide.coerceAtLeast(EPSILON)
            val ratio = maxOf(safeItemSide / safeSide, safeSide / safeItemSide)
            if (ratio > worst) worst = ratio
        }
        return worst
    }
}
