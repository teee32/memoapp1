package com.spacesniffer.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val AppTypography = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Black, color = TextPrimary, letterSpacing = 0.25.sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Black, color = TextPrimary),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Black, color = TextPrimary),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary),
    bodyLarge = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = TextPrimary),
    bodyMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, color = TextSecondary),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Primary),
    labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
)
