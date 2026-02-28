package com.spacesniffer.app.ui.component

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.spacesniffer.app.data.model.FileNode
import com.spacesniffer.app.ui.theme.PrimaryDark
import com.spacesniffer.app.ui.theme.TextSecondary

@Composable
fun Breadcrumb(items: List<FileNode>, onNavigate: (FileNode) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .animateContentSize(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { i, node ->
            val isLast = i == items.lastIndex

            TextButton(
                onClick = { onNavigate(node) },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (isLast) PrimaryDark else TextSecondary
                )
            ) {
                Text(
                    text = when {
                        i == 0 && node.path == "/" -> "/"
                        i == 0 -> "主存储"
                        else -> node.name
                    },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium
                    ),
                    maxLines = 1
                )
            }

            if (!isLast) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = TextSecondary.copy(alpha = 0.5f)
                )
            }
        }
    }
}
