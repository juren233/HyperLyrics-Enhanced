/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.component

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.juren233.hyperlyricsenhanced.ui.utils.floatingBlurSurface
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val FloatingBlurCardMargin = 12.dp
private val FloatingBlurCardVerticalSpacing = FloatingBlurCardMargin * 2
private val FloatingBlurCardPadding = 16.dp
private val FloatingBlurCardSpacing = 10.dp
private val FloatingBlurCardBorderWidth = 0.5.dp

/**
 * 底部毛玻璃悬浮卡底座：复用页面顶栏的 [com.juren233.hyperlyricsenhanced.ui.utils.LocalPageBlurBackdrop]，
 * 并上报包含上下外边距的总高度，供列表底部留白避免遮挡末项。
 */
@Composable
internal fun FloatingBlurCard(
    onMeasuredHeight: (Dp) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val shape = RoundedCornerShape(CardDefaults.CornerRadius)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = FloatingBlurCardMargin, vertical = FloatingBlurCardMargin)
            .onGloballyPositioned { coordinates ->
                onMeasuredHeight(with(density) { coordinates.size.height.toDp() + FloatingBlurCardVerticalSpacing })
            }
            .floatingBlurSurface(cornerRadius = CardDefaults.CornerRadius)
            .border(FloatingBlurCardBorderWidth, MiuixTheme.colorScheme.dividerLine, shape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(FloatingBlurCardPadding),
            verticalArrangement = Arrangement.spacedBy(FloatingBlurCardSpacing),
            content = content,
        )
    }
}

@Composable
internal fun FloatingBlurCardTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = MiuixTheme.colorScheme.onSurface,
        modifier = modifier,
    )
}
