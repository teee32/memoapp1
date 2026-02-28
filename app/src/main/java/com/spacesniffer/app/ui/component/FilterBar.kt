package com.spacesniffer.app.ui.component

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.spacesniffer.app.data.model.FileType
import com.spacesniffer.app.ui.theme.Primary
import com.spacesniffer.app.ui.theme.TextPrimary
import com.spacesniffer.app.ui.theme.TextTertiary

@Composable
fun FilterBar(
    filter: String,
    onFilterChange: (String) -> Unit,
    onQuickFilter: (FileType?) -> Unit,
    onPresetFilter: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier
        .padding(vertical = 4.dp)
        .animateContentSize()
    ) {
        TextField(
            value = filter,
            onValueChange = onFilterChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(MaterialTheme.shapes.extraLarge)
                .background(Color.White.copy(alpha = 0.9f)),
            placeholder = {
                Text(
                    "搜索或输入筛选表达式...",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary
                )
            },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null, tint = TextPrimary.copy(alpha = 0.45f)) },
            trailingIcon = {
                if (filter.isNotEmpty()) IconButton(onClick = { onFilterChange("") }) {
                    Icon(Icons.Default.Clear, "清除", tint = TextPrimary.copy(alpha = 0.45f))
                }
            },
            shape = MaterialTheme.shapes.extraLarge,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White.copy(alpha = 0.9f),
                disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
        )

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickTypeChip("全部", null, onQuickFilter)
            QuickTypeChip("图片", FileType.IMAGE, onQuickFilter)
            QuickTypeChip("视频", FileType.VIDEO, onQuickFilter)
            QuickTypeChip("文档", FileType.DOCUMENT, onQuickFilter)
            QuickTypeChip("APK", FileType.APK, onQuickFilter)
            QuickTypeChip("音频", FileType.AUDIO, onQuickFilter)
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickPresetChip("大于100MB") { onPresetFilter(">100mb") }
            QuickPresetChip("30天前") { onPresetFilter(">30day") }
            QuickPresetChip("大视频") { onPresetFilter("*.mp4|*.mkv|>200mb") }
        }
    }
}

@Composable
private fun QuickTypeChip(label: String, type: FileType?, onClick: (FileType?) -> Unit) {
    SuggestionChip(
        onClick = { onClick(type) },
        label = {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        shape = MaterialTheme.shapes.medium,
        colors = SuggestionChipDefaults.suggestionChipColors(
            containerColor = Color.White.copy(alpha = 0.9f),
            labelColor = TextPrimary
        ),
        border = BorderStroke(1.dp, Color(0xFFE6E6E6))
    )
}

@Composable
private fun QuickPresetChip(label: String, onClick: () -> Unit) {
    SuggestionChip(
        onClick = onClick,
        label = {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
            )
        },
        shape = MaterialTheme.shapes.medium,
        colors = SuggestionChipDefaults.suggestionChipColors(
            containerColor = Color.White.copy(alpha = 0.95f),
            labelColor = Primary
        ),
        border = BorderStroke(1.dp, Color(0xFFDADADA))
    )
}
