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
import androidx.compose.runtime.getValue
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

/** Переливающийся блик поверх заглушки. */
fun Modifier.shimmer(): Modifier = composed {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerProgress",
    )
    val base = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    val highlight = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.17f)
    drawBehind {
        val w = size.width
        val start = -w + 2 * w * progress
        drawRect(base)
        drawRect(
            Brush.linearGradient(
                colors = listOf(base, highlight, base),
                start = Offset(start, 0f),
                end = Offset(start + w * 0.8f, size.height),
            ),
        )
    }
}

@Composable
fun SkeletonBox(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(6.dp)) {
    Box(modifier.clip(shape).shimmer())
}

@Composable
fun SkeletonLine(width: Dp, height: Dp = 14.dp) {
    SkeletonBox(Modifier.width(width).height(height))
}

/** Заглушка «Ближайшего поезда». */
@Composable
fun NextTrainSkeleton() {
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
fun JourneyCardSkeleton() {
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
fun StationRowSkeleton() {
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SkeletonBox(Modifier.size(24.dp), CircleShape)
        Spacer(Modifier.width(12.dp))
        SkeletonLine(170.dp, 16.dp)
    }
}
