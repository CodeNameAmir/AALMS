package com.example.myapplication.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
fun rememberSkeletonBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
    val translateAnim by transition.animateFloat(
        initialValue = -350f,
        targetValue = 1350f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "skeleton_offset"
    )
    val baseColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlightColor = MaterialTheme.colorScheme.surfaceContainerHighest
    return Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = Offset(translateAnim, translateAnim * 0.35f),
        end = Offset(translateAnim + 420f, translateAnim * 0.35f + 220f)
    )
}

@Composable
fun SkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(6.dp),
    brush: Brush = rememberSkeletonBrush()
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
    )
}

private data class LogSkeletonPreset(
    val categoryWidthDp: Int,
    val tagWidthDp: Int?,
    val lineFractions: List<Float>,
    val hasAttachment: Boolean
)

private val LOG_SKELETON_PRESETS = listOf(
    LogSkeletonPreset(84, 62, listOf(0.92f, 0.66f), hasAttachment = false),
    LogSkeletonPreset(96, null, listOf(0.76f, 0.44f), hasAttachment = true),
    LogSkeletonPreset(74, 54, listOf(0.96f, 0.82f, 0.50f), hasAttachment = false),
    LogSkeletonPreset(88, 70, listOf(0.68f), hasAttachment = true),
    LogSkeletonPreset(78, null, listOf(0.89f, 0.57f), hasAttachment = false),
    LogSkeletonPreset(92, 58, listOf(0.81f, 0.42f), hasAttachment = false)
)

@Composable
fun LogsSkeletonList(
    modifier: Modifier = Modifier,
    itemCount: Int = LOG_SKELETON_PRESETS.size
) {
    val brush = rememberSkeletonBrush()
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("logs_loading_state"),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 96.dp
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        userScrollEnabled = false
    ) {
        items(itemCount) { index ->
            val preset = LOG_SKELETON_PRESETS[index % LOG_SKELETON_PRESETS.size]
            LogCardSkeleton(preset = preset, brush = brush)
        }
    }
}

@Composable
private fun LogCardSkeleton(
    preset: LogSkeletonPreset,
    brush: Brush
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SkeletonBox(
                                modifier = Modifier.size(7.dp),
                                shape = CircleShape,
                                brush = brush
                            )
                            SkeletonBox(
                                modifier = Modifier
                                    .width(preset.categoryWidthDp.dp - 28.dp)
                                    .height(11.dp),
                                shape = RoundedCornerShape(5.dp),
                                brush = brush
                            )
                        }
                    }

                    if (preset.tagWidthDp != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            SkeletonBox(
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .width(preset.tagWidthDp.dp - 16.dp)
                                    .height(10.dp),
                                shape = RoundedCornerShape(5.dp),
                                brush = brush
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SkeletonBox(
                        modifier = Modifier
                            .width(42.dp)
                            .height(10.dp),
                        shape = RoundedCornerShape(5.dp),
                        brush = brush
                    )
                    SkeletonBox(
                        modifier = Modifier.size(16.dp),
                        shape = RoundedCornerShape(4.dp),
                        brush = brush
                    )
                    SkeletonBox(
                        modifier = Modifier
                            .width(6.dp)
                            .height(16.dp),
                        shape = RoundedCornerShape(3.dp),
                        brush = brush
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    preset.lineFractions.forEach { fraction ->
                        SkeletonBox(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .height(13.dp),
                            shape = RoundedCornerShape(6.dp),
                            brush = brush
                        )
                    }
                }
            }

            if (preset.hasAttachment) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SkeletonBox(
                            modifier = Modifier.size(12.dp),
                            shape = CircleShape,
                            brush = brush
                        )
                        SkeletonBox(
                            modifier = Modifier
                                .width(116.dp)
                                .height(10.dp),
                            shape = RoundedCornerShape(5.dp),
                            brush = brush
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatsSkeletonContent(modifier: Modifier = Modifier) {
    val brush = rememberSkeletonBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(16.dp)
            .testTag("stats_loading_state"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCardSkeleton(brush = brush, modifier = Modifier.weight(1f))
            StatCardSkeleton(brush = brush, modifier = Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCardSkeleton(brush = brush, modifier = Modifier.weight(1f))
            StatCardSkeleton(brush = brush, modifier = Modifier.weight(1f))
        }
        ChartCardSkeleton(
            brush = brush,
            rowFractions = listOf(0.82f, 0.56f, 0.34f)
        )
        ChartCardSkeleton(
            brush = brush,
            rowFractions = listOf(0.90f, 0.48f, 0.25f)
        )
    }
}

@Composable
private fun StatCardSkeleton(
    brush: Brush,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SkeletonBox(
                modifier = Modifier
                    .width(74.dp)
                    .height(12.dp),
                shape = RoundedCornerShape(6.dp),
                brush = brush
            )
            SkeletonBox(
                modifier = Modifier
                    .width(52.dp)
                    .height(26.dp),
                shape = RoundedCornerShape(7.dp),
                brush = brush
            )
        }
    }
}

@Composable
private fun ChartCardSkeleton(
    brush: Brush,
    rowFractions: List<Float>
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SkeletonBox(
                modifier = Modifier
                    .width(104.dp)
                    .height(12.dp),
                shape = RoundedCornerShape(6.dp),
                brush = brush
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rowFractions.forEachIndexed { idx, fraction ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SkeletonBox(
                                modifier = Modifier.size(8.dp),
                                shape = CircleShape,
                                brush = brush
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            SkeletonBox(
                                modifier = Modifier
                                    .width((84 - idx * 8).dp)
                                    .height(11.dp),
                                shape = RoundedCornerShape(5.dp),
                                brush = brush
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            SkeletonBox(
                                modifier = Modifier
                                    .width(22.dp)
                                    .height(11.dp),
                                shape = RoundedCornerShape(5.dp),
                                brush = brush
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            SkeletonBox(
                                modifier = Modifier
                                    .width(28.dp)
                                    .height(11.dp),
                                shape = RoundedCornerShape(5.dp),
                                brush = brush
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        ) {
                            SkeletonBox(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .height(6.dp),
                                shape = CircleShape,
                                brush = brush
                            )
                        }
                    }
                }
            }
        }
    }
}
