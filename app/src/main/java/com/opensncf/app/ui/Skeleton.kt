package com.opensncf.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.opensncf.app.render.TrainRenderer

/** Одна анимация блика на всю карточку-заглушку (а не на каждый прямоугольник). */
private class Shimmer(val progress: State<Float>, val base: Color, val highlight: Color)

private val LocalShimmer = staticCompositionLocalOf<Shimmer?> { null }

@Composable
private fun rememberShimmer(): Shimmer {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerProgress",
    )
    val base = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    val highlight = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.17f)
    return remember(progress, base, highlight) { Shimmer(progress, base, highlight) }
}

/** Общий блик для всех заглушек внутри [content]. */
@Composable
fun ShimmerHost(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalShimmer provides rememberShimmer(), content = content)
}

@Composable
fun SkeletonBox(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(6.dp)) {
    val s = LocalShimmer.current ?: rememberShimmer()
    Box(
        modifier.clip(shape).drawBehind {
            // Прогресс читается только при рисовании: анимация не вызывает перекомпоновку
            val w = size.width
            val start = -w + 2 * w * s.progress.value
            drawRect(s.base)
            drawRect(
                Brush.linearGradient(
                    colors = listOf(s.base, s.highlight, s.base),
                    start = Offset(start, 0f),
                    end = Offset(start + w * 0.8f, size.height),
                ),
            )
        },
    )
}

@Composable
fun SkeletonLine(width: Dp, height: Dp = 14.dp) {
    SkeletonBox(Modifier.width(width).height(height))
}

/** Заглушка «Ближайшего поезда». */
@Composable
fun NextTrainSkeleton() = ShimmerHost {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            SkeletonLine(160.dp)
            Spacer(Modifier.height(12.dp))
            SkeletonBox(Modifier.fillMaxWidth().aspectRatio(TrainRenderer.ASPECT), RoundedCornerShape(16.dp))
            Spacer(Modifier.height(12.dp))
            SkeletonLine(200.dp, 40.dp)
            Spacer(Modifier.height(10.dp))
            SkeletonLine(130.dp, 24.dp)
            Spacer(Modifier.height(8.dp))
            SkeletonLine(220.dp)
        }
    }
}

/** Заглушка карточки поезда в списке. */
@Composable
fun JourneyCardSkeleton() = ShimmerHost {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBox(Modifier.width(96.dp).aspectRatio(TrainRenderer.ASPECT), RoundedCornerShape(8.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonLine(140.dp, 20.dp)
                    Spacer(Modifier.height(6.dp))
                    SkeletonLine(80.dp, 12.dp)
                }
            }
            Spacer(Modifier.height(10.dp))
            SkeletonLine(110.dp, 12.dp)
            Spacer(Modifier.height(6.dp))
            SkeletonLine(190.dp, 12.dp)
        }
    }
}

/** Заглушка строки списка вокзалов. */
@Composable
fun StationRowSkeleton() = ShimmerHost {
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SkeletonBox(Modifier.size(24.dp), CircleShape)
        Spacer(Modifier.width(12.dp))
        SkeletonLine(170.dp, 16.dp)
    }
}
