package com.museovirtualnacional.strogoff.ui.screens

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.museovirtualnacional.strogoff.R
import com.museovirtualnacional.strogoff.data.repository.NewsRepository
import com.museovirtualnacional.strogoff.domain.recommendation.CategoryRadarSlice
import com.museovirtualnacional.strogoff.domain.recommendation.CountrySignalBreakdown
import com.museovirtualnacional.strogoff.domain.recommendation.InterestProfileAnalytics
import com.museovirtualnacional.strogoff.domain.recommendation.InterestProfileSnapshot
import com.museovirtualnacional.strogoff.domain.recommendation.SourceCategoryBreakdown
import com.museovirtualnacional.strogoff.domain.recommendation.TopicSignalBreakdown
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val ColorScience = Color(0xFF38BDF8)
private val ColorTech = Color(0xFFA78BFA)
private val ColorEconomy = Color(0xFF34D399)
private val ColorPolitics = Color(0xFFFBBF24)
private val ColorOther = Color(0xFF64748B)
private val ColorCoral = Color(0xFFF87171)
private val ColorReadBlue = Color(0xFF60A5FA)

private fun categoryGroupColor(group: String): Color = when (group) {
    InterestProfileAnalytics.GROUP_SCIENCE -> ColorScience
    InterestProfileAnalytics.GROUP_TECH -> ColorTech
    InterestProfileAnalytics.GROUP_ECONOMY -> ColorEconomy
    InterestProfileAnalytics.GROUP_POLITICS -> ColorPolitics
    else -> ColorOther
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterestProfileScreen(
    newsRepository: NewsRepository,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<InterestProfileSnapshot?>(null) }

    suspend fun reload() {
        snapshot = newsRepository.getInterestProfileSnapshot()
    }

    LaunchedEffect(Unit) {
        reload()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.interest_profile_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    val count = snapshot?.totalSignals ?: 0
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.interest_profile_signals, count),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            )
        }
    ) { padding ->
        val data = snapshot
        if (data == null) {
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (data.totalSignals == 0 && data.interestedTopics.isEmpty() && data.mutedTopics.isEmpty()) {
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.interest_profile_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (data.categoryRadar.size >= 3) {
                    CategoryRadarCard(data.categoryRadar)
                }

                if (data.sourcesByCategory.isNotEmpty()) {
                    SourcesByCategoryCard(data.sourcesByCategory)
                }

                if (data.interestedTopics.isNotEmpty() || data.mutedTopics.isNotEmpty()) {
                    TopicsCard(
                        interested = data.interestedTopics,
                        muted = data.mutedTopics,
                        onUnmute = { topic ->
                            scope.launch {
                                newsRepository.unmuteKeyword(topic)
                                reload()
                            }
                        }
                    )
                }

                if (data.countriesBySignal.isNotEmpty()) {
                    CountrySignalsCard(data.countriesBySignal)
                }
            }
        }
    }
}

@Composable
private fun CategoryRadarCard(slices: List<CategoryRadarSlice>) {
    val labelColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.chart_category_balance),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val radius = (minOf(size.width, size.height) * 0.34f)
                    val n = slices.size
                    val angleStep = (2.0 * PI) / n
                    val startAngle = -PI / 2.0

                    // Concentric polygon grid rings
                    val levels = 4
                    for (lvl in 1..levels) {
                        val r = radius * (lvl / levels.toFloat())
                        val ringPath = Path()
                        for (i in 0 until n) {
                            val angle = startAngle + i * angleStep
                            val x = cx + (r * cos(angle)).toFloat()
                            val y = cy + (r * sin(angle)).toFloat()
                            if (i == 0) ringPath.moveTo(x, y) else ringPath.lineTo(x, y)
                        }
                        ringPath.close()
                        drawPath(
                            path = ringPath,
                            color = gridColor.copy(alpha = 0.5f),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }

                    // Spokes + vertex labels
                    val paint = Paint().apply {
                        color = labelColor
                        textSize = 11.5f * density
                        isAntiAlias = true
                        textAlign = Paint.Align.CENTER
                    }
                    for (i in 0 until n) {
                        val angle = startAngle + i * angleStep
                        val endX = cx + (radius * cos(angle)).toFloat()
                        val endY = cy + (radius * sin(angle)).toFloat()
                        drawLine(
                            color = gridColor.copy(alpha = 0.45f),
                            start = Offset(cx, cy),
                            end = Offset(endX, endY),
                            strokeWidth = 1.dp.toPx()
                        )
                        val lblR = radius + 24.dp.toPx()
                        val lx = cx + (lblR * cos(angle)).toFloat()
                        val ly = cy + (lblR * sin(angle)).toFloat() + 4.dp.toPx()
                        drawContext.canvas.nativeCanvas.drawText(
                            slices[i].category.take(12),
                            lx,
                            ly,
                            paint
                        )
                    }

                    fun drawPolygon(values: List<Float>, color: Color, dashed: Boolean) {
                        val poly = Path()
                        for (i in 0 until n) {
                            val angle = startAngle + i * angleStep
                            val v = values[i].coerceIn(0.08f, 1f)
                            val x = cx + (radius * v * cos(angle)).toFloat()
                            val y = cy + (radius * v * sin(angle)).toFloat()
                            if (i == 0) poly.moveTo(x, y) else poly.lineTo(x, y)
                        }
                        poly.close()
                        drawPath(path = poly, color = color.copy(alpha = if (dashed) 0.16f else 0.24f))
                        drawPath(
                            path = poly,
                            color = color,
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 8f)) else null
                            )
                        )
                    }

                    drawPolygon(slices.map { it.readNorm }, ColorEconomy, dashed = true)
                    drawPolygon(slices.map { it.interestNorm }, ColorScience, dashed = false)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)
            ) {
                LegendDot(ColorScience, stringResource(R.string.chart_interest_label))
                LegendDot(ColorEconomy, stringResource(R.string.chart_read_label))
            }
        }
    }
}

@Composable
private fun SourcesByCategoryCard(sources: List<SourceCategoryBreakdown>) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.chart_sources_by_category),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            sources.forEach { src ->
                val pct = (src.shareFraction * 100).toInt()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = src.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        // Scale bar length by shareFraction relative to top source
                        val maxShare = (sources.firstOrNull()?.shareFraction ?: 1f).coerceAtLeast(0.01f)
                        val widthRatio = (src.shareFraction / maxShare).coerceIn(0.08f, 1f)
                        Row(modifier = Modifier.fillMaxWidth(widthRatio).fillMaxHeight()) {
                            src.segments.forEach { seg ->
                                Box(
                                    modifier = Modifier
                                        .weight(seg.fraction.coerceAtLeast(0.01f))
                                        .fillMaxHeight()
                                        .background(categoryGroupColor(seg.categoryGroup))
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LegendDot(ColorScience, "Ciencia")
                LegendDot(ColorTech, "Tech")
                LegendDot(ColorEconomy, "Econ.")
                LegendDot(ColorPolitics, "Política")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopicsCard(
    interested: List<TopicSignalBreakdown>,
    muted: List<String>,
    onUnmute: (String) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (interested.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(ColorScience))
                    Text(
                        text = stringResource(R.string.chart_interested_topics),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    interested.forEach { t ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(t.topic, style = MaterialTheme.typography.labelLarge)
                                Row(
                                    modifier = Modifier
                                        .width(58.dp)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                ) {
                                    if (t.readFraction > 0f) {
                                        Box(
                                            modifier = Modifier
                                                .weight(t.readFraction)
                                                .fillMaxHeight()
                                                .background(ColorEconomy)
                                        )
                                    }
                                    if (t.engagementFraction > 0f) {
                                        Box(
                                            modifier = Modifier
                                                .weight(t.engagementFraction)
                                                .fillMaxHeight()
                                                .background(ColorScience)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (interested.isNotEmpty() && muted.isNotEmpty()) {
                Divider()
            }

            if (muted.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(ColorCoral))
                    Text(
                        text = stringResource(R.string.chart_muted_topics),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    muted.forEach { topic ->
                        Surface(
                            color = ColorCoral.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.clickable { onUnmute(topic) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(topic, style = MaterialTheme.typography.labelMedium, color = ColorCoral)
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Unmute",
                                    tint = ColorCoral,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CountrySignalsCard(countries: List<CountrySignalBreakdown>) {
    val maxTotal = (countries.maxOfOrNull { it.total } ?: 1).coerceAtLeast(1)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.chart_origin_signals),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            countries.forEach { c ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = c.country,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.width(38.dp)
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        val widthRatio = (c.total.toFloat() / maxTotal.toFloat()).coerceIn(0.08f, 1f)
                        Row(modifier = Modifier.fillMaxWidth(widthRatio).fillMaxHeight()) {
                            if (c.readCount > 0) {
                                Box(Modifier.weight(c.readCount.toFloat()).fillMaxHeight().background(ColorReadBlue))
                            }
                            if (c.likeCount > 0) {
                                Box(Modifier.weight(c.likeCount.toFloat()).fillMaxHeight().background(ColorEconomy))
                            }
                            if (c.saveCount > 0) {
                                Box(Modifier.weight(c.saveCount.toFloat()).fillMaxHeight().background(ColorTech))
                            }
                            if (c.dislikeCount > 0) {
                                Box(Modifier.weight(c.dislikeCount.toFloat()).fillMaxHeight().background(ColorCoral))
                            }
                        }
                    }
                    Text(
                        text = "${c.total}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(26.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LegendDot(ColorReadBlue, "Lecturas")
                LegendDot(ColorEconomy, "Likes")
                LegendDot(ColorTech, "Guardados")
                LegendDot(ColorCoral, "Dislike")
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
