package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.dsp.FrequencyPoint
import com.example.dsp.MainsFrequency
import com.example.dsp.SpectrumBin
import com.example.ui.theme.AcPresentAmber
import com.example.ui.theme.InstrumentBg
import com.example.ui.theme.InstrumentBorder
import com.example.ui.theme.InstrumentSurface
import com.example.ui.theme.InstrumentSurfaceElevated
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NoAcTeal
import com.example.ui.theme.ScopeCyan
import com.example.ui.theme.ScopeGridLine
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun FrequencyGraphCard(
  graphMode: GraphMode,
  onSelectGraphMode: (GraphMode) -> Unit,
  frequencyHistory: List<FrequencyPoint>,
  spectrum: List<SpectrumBin>,
  mainsFrequency: MainsFrequency,
  graphMaxHz: Float,
  onToggleRange: () -> Unit,
  isProbing: Boolean,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier.testTag("frequency_graph_card"),
    shape = RoundedCornerShape(16.dp),
    color = InstrumentSurface,
    border = BorderStroke(1.dp, InstrumentBorder),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          GraphModeChip(
            label = stringResource(R.string.label_graph_freq_time),
            icon = Icons.AutoMirrored.Rounded.ShowChart,
            selected = graphMode == GraphMode.FREQUENCY_TIME,
            onClick = { onSelectGraphMode(GraphMode.FREQUENCY_TIME) },
            testTag = "tab_freq_time",
          )
          GraphModeChip(
            label = stringResource(R.string.label_graph_spectrum),
            icon = Icons.Rounded.GraphicEq,
            selected = graphMode == GraphMode.FFT_SPECTRUM,
            onClick = { onSelectGraphMode(GraphMode.FFT_SPECTRUM) },
            testTag = "tab_fft_spectrum",
          )
        }

        Surface(
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(8.dp))
              .clickable(onClick = onToggleRange)
              .testTag("graph_range_button"),
          shape = RoundedCornerShape(8.dp),
          color = InstrumentSurfaceElevated,
          border = BorderStroke(1.dp, InstrumentBorder),
        ) {
          Text(
            text = "0–${graphMaxHz.toInt()} Hz",
            style = MaterialTheme.typography.labelMedium,
            color = ScopeCyan,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          )
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(InstrumentBg)
            .border(1.dp, ScopeGridLine, RoundedCornerShape(12.dp))
      ) {
        when (graphMode) {
          GraphMode.FREQUENCY_TIME -> {
            if (frequencyHistory.isEmpty()) {
              GraphEmptyOverlay(isProbing = isProbing)
            } else {
              FrequencyOverTimeCanvas(
                points = frequencyHistory,
                mainsHz = mainsFrequency.hz,
                maxHz = graphMaxHz,
                modifier = Modifier.fillMaxSize().padding(8.dp),
              )
            }
          }
          GraphMode.FFT_SPECTRUM -> {
            if (spectrum.isEmpty()) {
              GraphEmptyOverlay(isProbing = isProbing)
            } else {
              FftSpectrumCanvas(
                spectrum = spectrum,
                mainsHz = mainsFrequency.hz,
                maxHz = graphMaxHz,
                modifier = Modifier.fillMaxSize().padding(8.dp),
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (graphMode == GraphMode.FREQUENCY_TIME) {
          Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendDot(color = AcPresentAmber, label = "AC Present")
            LegendDot(color = ScopeCyan, label = "Ambient / Peak")
          }
          Text(
            text = "${frequencyHistory.size} frames",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
          )
        } else {
          Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendDot(color = ScopeCyan, label = "FFT Mag")
            LegendDot(color = NoAcTeal, label = "Noise Floor")
          }
          Text(
            text = "Harmonics @ ${mainsFrequency.label} × n",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
          )
        }
      }
    }
  }
}

@Composable
private fun GraphModeChip(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  selected: Boolean,
  onClick: () -> Unit,
  testTag: String,
) {
  Surface(
    modifier =
      Modifier.minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(8.dp))
        .clickable(onClick = onClick)
        .testTag(testTag),
    shape = RoundedCornerShape(8.dp),
    color = if (selected) ScopeCyan.copy(alpha = 0.16f) else InstrumentSurfaceElevated,
    border = BorderStroke(1.dp, if (selected) ScopeCyan.copy(alpha = 0.65f) else InstrumentBorder),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (selected) ScopeCyan else TextSecondary,
        modifier = Modifier.size(15.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) TextPrimary else TextSecondary,
      )
    }
  }
}

@Composable
private fun LegendDot(color: Color, label: String) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(
      modifier =
        Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(color)
    )
    Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
  }
}

@Composable
private fun GraphEmptyOverlay(isProbing: Boolean) {
  Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.ShowChart,
        contentDescription = null,
        tint = TextMuted,
        modifier = Modifier.size(28.dp),
      )
      Text(
        text = if (isProbing) "Acquiring FFT frames..." else "Start probe to stream live frequencies",
        style = MaterialTheme.typography.bodyMedium,
        color = TextSecondary,
      )
    }
  }
}

@Composable
private fun FrequencyOverTimeCanvas(
  points: List<FrequencyPoint>,
  mainsHz: Float,
  maxHz: Float,
  modifier: Modifier = Modifier,
) {
  val textMeasurer = rememberTextMeasurer()
  val labelStyle = remember {
    TextStyle(
      fontFamily = JetBrainsMonoFontFamily,
      fontSize = 10.sp,
      color = TextMuted,
    )
  }
  val harmonicLabelStyle = remember {
    TextStyle(
      fontFamily = JetBrainsMonoFontFamily,
      fontSize = 10.sp,
      color = AcPresentAmber.copy(alpha = 0.78f),
    )
  }

  Canvas(modifier = modifier) {
    val leftAxisPad = 48.dp.toPx()
    val topPad = 10.dp.toPx()
    val bottomPad = 12.dp.toPx()
    val rightPad = 10.dp.toPx()

    val plotWidth = (size.width - leftAxisPad - rightPad).coerceAtLeast(1f)
    val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)

    fun hzToY(hz: Float): Float {
      val norm = (hz.coerceIn(0f, maxHz) / maxHz)
      return topPad + plotHeight * (1f - norm)
    }

    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

    // Draw harmonic horizontal reference lines (50, 100, 150, 200, 250, 300... Hz)
    var harmonicHz = mainsHz
    var order = 1
    while (harmonicHz <= maxHz) {
      val y = hzToY(harmonicHz)
      val isFundamental = order == 1
      drawLine(
        color =
          if (isFundamental) AcPresentAmber.copy(alpha = 0.42f)
          else ScopeGridLine.copy(alpha = 0.9f),
        start = Offset(leftAxisPad, y),
        end = Offset(leftAxisPad + plotWidth, y),
        strokeWidth = if (isFundamental) 1.5f else 1f,
        pathEffect = dashEffect,
      )
      val label = "${harmonicHz.toInt()}"
      val measured =
        textMeasurer.measure(
          text = label,
          style = if (isFundamental) harmonicLabelStyle else labelStyle,
        )
      drawText(
        textLayoutResult = measured,
        topLeft =
          Offset(
            x = (leftAxisPad - measured.size.width - 6.dp.toPx()).coerceAtLeast(0f),
            y = y - measured.size.height / 2f,
          ),
      )
      order++
      harmonicHz = mainsHz * order
    }

    // 0 Hz baseline
    val yZero = hzToY(0f)
    drawLine(
      color = ScopeGridLine,
      start = Offset(leftAxisPad, yZero),
      end = Offset(leftAxisPad + plotWidth, yZero),
      strokeWidth = 1f,
    )

    if (points.isEmpty()) return@Canvas

    val count = points.size
    val xStep =
      if (count > 1) plotWidth / (AcProbeViewModel.MAX_HISTORY_POINTS - 1).coerceAtLeast(count - 1)
      else 0f
    // Anchor newest sample to the right edge so the trace scrolls smoothly leftward
    val startX = leftAxisPad + plotWidth - (count - 1) * xStep

    val fillPath = Path()
    val strokePath = Path()

    points.forEachIndexed { idx, pt ->
      val x = startX + idx * xStep
      val y = hzToY(pt.peakFrequencyHz)
      if (idx == 0) {
        strokePath.moveTo(x, y)
        fillPath.moveTo(x, yZero)
        fillPath.lineTo(x, y)
      } else {
        strokePath.lineTo(x, y)
        fillPath.lineTo(x, y)
      }
      if (idx == points.lastIndex) {
        fillPath.lineTo(x, yZero)
        fillPath.close()
      }
    }

    val latest = points.last()
    val activeColor = if (latest.isAcPresent) AcPresentAmber else ScopeCyan

    drawPath(
      path = fillPath,
      brush =
        Brush.verticalGradient(
          colors = listOf(activeColor.copy(alpha = 0.24f), Color.Transparent),
          startY = topPad,
          endY = yZero,
        ),
    )

    // Draw segment-colored trace so AC-present intervals stand out in amber
    if (points.size == 1) {
      val pt = points[0]
      val y = hzToY(pt.peakFrequencyHz)
      drawCircle(
        color = if (pt.isAcPresent) AcPresentAmber else ScopeCyan,
        radius = 4.dp.toPx(),
        center = Offset(startX, y),
      )
    } else {
      for (i in 1 until points.size) {
        val p0 = points[i - 1]
        val p1 = points[i]
        val x0 = startX + (i - 1) * xStep
        val y0 = hzToY(p0.peakFrequencyHz)
        val x1 = startX + i * xStep
        val y1 = hzToY(p1.peakFrequencyHz)
        val segColor = if (p1.isAcPresent) AcPresentAmber else ScopeCyan
        drawLine(
          color = segColor,
          start = Offset(x0, y0),
          end = Offset(x1, y1),
          strokeWidth = 2.2.dp.toPx(),
          cap = StrokeCap.Round,
        )
      }
    }

    // Highlight latest sample cursor
    val lastX = startX + (count - 1) * xStep
    val lastY = hzToY(latest.peakFrequencyHz)
    drawCircle(
      color = activeColor.copy(alpha = 0.28f),
      radius = 8.dp.toPx(),
      center = Offset(lastX, lastY),
    )
    drawCircle(
      color = activeColor,
      radius = 3.5.dp.toPx(),
      center = Offset(lastX, lastY),
    )
  }
}

@Composable
private fun FftSpectrumCanvas(
  spectrum: List<SpectrumBin>,
  mainsHz: Float,
  maxHz: Float,
  modifier: Modifier = Modifier,
) {
  val textMeasurer = rememberTextMeasurer()
  val labelStyle = remember {
    TextStyle(
      fontFamily = JetBrainsMonoFontFamily,
      fontSize = 10.sp,
      color = TextMuted,
    )
  }

  Canvas(modifier = modifier) {
    val leftPad = 42.dp.toPx()
    val rightPad = 10.dp.toPx()
    val topPad = 10.dp.toPx()
    val bottomPad = 20.dp.toPx()

    val plotWidth = (size.width - leftPad - rightPad).coerceAtLeast(1f)
    val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)

    val minDb = -100f
    val maxDb = 0f

    fun hzToX(hz: Float): Float = leftPad + (hz.coerceIn(0f, maxHz) / maxHz) * plotWidth
    fun dbToY(db: Float): Float {
      val norm = ((db.coerceIn(minDb, maxDb) - minDb) / (maxDb - minDb))
      return topPad + plotHeight * (1f - norm)
    }

    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)

    // Horizontal dB lines
    for (db in listOf(-20f, -40f, -60f, -80f)) {
      val y = dbToY(db)
      drawLine(
        color = ScopeGridLine,
        start = Offset(leftPad, y),
        end = Offset(leftPad + plotWidth, y),
        strokeWidth = 1f,
      )
      val measured = textMeasurer.measure("${db.toInt()}", labelStyle)
      drawText(
        textLayoutResult = measured,
        topLeft = Offset((leftPad - measured.size.width - 5.dp.toPx()).coerceAtLeast(0f), y - measured.size.height / 2f),
      )
    }

    // Vertical harmonic markers
    var h = mainsHz
    var order = 1
    while (h <= maxHz) {
      val x = hzToX(h)
      drawLine(
        color =
          if (order == 1) AcPresentAmber.copy(alpha = 0.45f)
          else AcPresentAmber.copy(alpha = 0.18f),
        start = Offset(x, topPad),
        end = Offset(x, topPad + plotHeight),
        strokeWidth = 1f,
        pathEffect = dashEffect,
      )
      val measured = textMeasurer.measure("${h.toInt()}", labelStyle)
      drawText(
        textLayoutResult = measured,
        topLeft = Offset(x - measured.size.width / 2f, topPad + plotHeight + 4.dp.toPx()),
      )
      order++
      h = mainsHz * order
    }

    val visibleBins = spectrum.filter { it.frequencyHz <= maxHz }
    if (visibleBins.size < 2) return@Canvas

    val magPath = Path()
    val floorPath = Path()
    val fillPath = Path()

    visibleBins.forEachIndexed { idx, bin ->
      val x = hzToX(bin.frequencyHz)
      val yMag = dbToY(bin.magnitudeDb)
      val yFloor = dbToY(bin.noiseFloorDb)
      if (idx == 0) {
        magPath.moveTo(x, yMag)
        floorPath.moveTo(x, yFloor)
        fillPath.moveTo(x, topPad + plotHeight)
        fillPath.lineTo(x, yMag)
      } else {
        magPath.lineTo(x, yMag)
        floorPath.lineTo(x, yFloor)
        fillPath.lineTo(x, yMag)
      }
      if (idx == visibleBins.lastIndex) {
        fillPath.lineTo(x, topPad + plotHeight)
        fillPath.close()
      }
    }

    drawPath(
      path = fillPath,
      brush =
        Brush.verticalGradient(
          colors = listOf(ScopeCyan.copy(alpha = 0.22f), Color.Transparent),
          startY = topPad,
          endY = topPad + plotHeight,
        ),
    )

    drawPath(
      path = magPath,
      color = ScopeCyan,
      style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    drawPath(
      path = floorPath,
      color = NoAcTeal.copy(alpha = 0.85f),
      style = Stroke(width = 1.5.dp.toPx(), pathEffect = dashEffect),
    )
  }
}
