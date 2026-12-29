package com.yiyinji.player.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * Google Material 3 (M3 Expressive) 标准运动弹簧参数表（与 RikkaHub MotionScheme.expressive 同源数值）。
 * 物理阻尼弹簧无回弹过冲或微过冲，比固定时长 tween 更有生命感且绝不生硬。
 */
object M3Springs {
    /** 空间位移默认弹簧：dampingRatio 0.8, stiffness 380 —— 卡片展开、视图切换、面板位移 */
    val SpatialDefault: SpringSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 380f)

    /** 空间位移快速弹簧：dampingRatio 0.9, stiffness 1400 —— 按压反馈、小控件缩放 */
    val SpatialFast: SpringSpec<Float> = spring(dampingRatio = 0.9f, stiffness = 1400f)

    /** 空间位移慢速弹簧：dampingRatio 0.8, stiffness 200 —— 大封面切换、抽屉展开 */
    val SpatialSlow: SpringSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 200f)

    /** 透明度/颜色特效弹簧：dampingRatio 1.0, stiffness 1600 —— 绝不超调闪烁 */
    val EffectsDefault: SpringSpec<Float> = spring(dampingRatio = 1f, stiffness = 1600f)
}

/**
 * 仅作用于 graphicsLayer 的按压微缩放（不触发 recomposition / measure / layout，性能零负担）。
 */
fun Modifier.m3PressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.95f,
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = M3Springs.SpatialFast,
        label = "m3PressScale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 带 M3 标准按压弹簧反馈的 clickable（记忆体缓存 interactionSource，避免重组时新建对象）。
 */
fun Modifier.m3Clickable(
    shape: Shape = RoundedCornerShape(16.dp),
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    this
        .m3PressScale(interactionSource = interaction, pressedScale = pressedScale)
        .clickable(
            interactionSource = interaction,
            indication = androidx.compose.foundation.LocalIndication.current,
            enabled = enabled,
            onClick = onClick,
        )
}
