package com.example.dsp

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Analyzes real-time audio frames via FFT to detect 50 Hz (or 60 Hz) mains hum and its harmonics,
 * suppressing broadband ambient noise using a local sideband + calibrated baseline noise floor
 * and an SNR threshold with attack/release hysteresis.
 */
class AcHumDetector(
  private val fftProcessor: FftProcessor = FftProcessor(FftProcessor.DEFAULT_FFT_SIZE)
) {
  private val magnitudeBuffer = FloatArray(fftProcessor.fftSize / 2 + 1)
  private val scratchSideband = FloatArray(128)

  // Calibrated baseline per-bin linear magnitude (null until user calibrates)
  private var calibratedSpectrum: FloatArray? = null
  private var calibratedAmbientRmsDb: Float? = null

  // Calibration accumulator
  private var isCalibrating = false
  private var calibrationTargetFrames = 24
  private var calibrationFramesCollected = 0
  private var calibrationAccumulator: DoubleArray? = null
  private var calibrationRmsSum = 0.0

  // Auto-adaptive slow noise floor tracker (linear magnitude per bin)
  private var adaptiveFloor: FloatArray? = null

  // Hysteresis state to prevent single-frame transient glitches (claps, taps)
  private var acConfirmStreak = 0
  private var acClearStreak = 0
  private var latchedAcPresent = false

  fun startBaselineCalibration(frames: Int = 24) {
    calibrationTargetFrames = frames.coerceAtLeast(8)
    calibrationFramesCollected = 0
    calibrationAccumulator = DoubleArray(magnitudeBuffer.size)
    calibrationRmsSum = 0.0
    isCalibrating = true
    acConfirmStreak = 0
    acClearStreak = 0
    latchedAcPresent = false
  }

  fun clearBaselineCalibration() {
    isCalibrating = false
    calibratedSpectrum = null
    calibratedAmbientRmsDb = null
    calibrationAccumulator = null
    calibrationFramesCollected = 0
  }

  fun resetState() {
    adaptiveFloor = null
    acConfirmStreak = 0
    acClearStreak = 0
    latchedAcPresent = false
  }

  fun analyzeFrame(
    samples: FloatArray,
    sampleRateHz: Int,
    config: AcDetectorConfig,
    timestampMs: Long = System.currentTimeMillis(),
  ): AcAnalysisSnapshot {
    val fftSize = fftProcessor.fftSize
    val binWidth = sampleRateHz.toFloat() / fftSize.toFloat()

    // 1. Overall RMS Signal Level (dBFS)
    var rmsSum = 0.0
    for (i in 0 until fftSize) {
      val s = samples[i].toDouble()
      rmsSum += s * s
    }
    val rms = sqrt(rmsSum / fftSize).toFloat()
    val signalLevelDbfs = FftProcessor.magnitudeToDbfs(rms).coerceIn(-110f, 0f)

    // 2. Compute FFT linear magnitude spectrum
    fftProcessor.computeMagnitudeSpectrum(samples, magnitudeBuffer)

    // 3. Handle ongoing ambient noise-floor calibration
    if (isCalibrating) {
      val acc = calibrationAccumulator ?: DoubleArray(magnitudeBuffer.size).also {
        calibrationAccumulator = it
      }
      for (i in magnitudeBuffer.indices) {
        acc[i] += magnitudeBuffer[i].toDouble()
      }
      calibrationRmsSum += rms.toDouble()
      calibrationFramesCollected++

      val progress =
        (calibrationFramesCollected.toFloat() / calibrationTargetFrames.toFloat()).coerceIn(0f, 1f)

      if (calibrationFramesCollected >= calibrationTargetFrames) {
        val avg = FloatArray(magnitudeBuffer.size)
        for (i in acc.indices) {
          // Store 1.15x mean ambient spectrum as baseline reference
          avg[i] = ((acc[i] / calibrationFramesCollected) * 1.15).toFloat()
        }
        calibratedSpectrum = avg
        calibratedAmbientRmsDb =
          FftProcessor.magnitudeToDbfs((calibrationRmsSum / calibrationTargetFrames).toFloat())
            .coerceIn(-110f, 0f)
        isCalibrating = false
      } else {
        return AcAnalysisSnapshot(
          status = AcStatus.CALIBRATING,
          peakFrequencyHz = 0f,
          peakMagnitudeDb = -96f,
          signalLevelDbfs = signalLevelDbfs,
          noiseFloorDbfs = signalLevelDbfs,
          mainsSnrDb = 0f,
          confidence = 0f,
          harmonics = emptyList(),
          spectrum = buildSpectrumPreview(sampleRateHz, binWidth, config),
          isBaselineCalibrated = calibratedSpectrum != null,
          calibrationProgress = progress,
          timestampMs = timestampMs,
        )
      }
    }

    // 4. Update auto-adaptive background floor (initialized from local neighborhood median so
    // an initial 50 Hz tone on frame 1 never poisons the noise floor, and capped by local noise)
    val floorBuf =
      adaptiveFloor
        ?: FloatArray(magnitudeBuffer.size) { b ->
          computeLocalBinMedian(b, halfWindow = 10)
        }.also { adaptiveFloor = it }

    for (i in magnitudeBuffer.indices) {
      val cur = magnitudeBuffer[i]
      val prev = floorBuf[i]
      floorBuf[i] =
        if (cur < prev) {
          prev * 0.85f + cur * 0.15f
        } else {
          // Only allow very slow upward drift toward quiet broadband energy, never sharp peaks
          val cappedCur = min(cur, prev * 1.5f)
          prev * 0.996f + cappedCur * 0.004f
        }
    }

    // 5. Find global dominant / max peak frequency in analysis band [analysisMinHz .. analysisMaxHz]
    val minBin = max(2, floor(config.analysisMinHz / binWidth).toInt())
    val maxBin = min(magnitudeBuffer.lastIndex - 2, ceil(config.analysisMaxHz / binWidth).toInt())

    var globalPeakBin = minBin
    var globalPeakMag = -1f
    for (b in minBin..maxBin) {
      if (magnitudeBuffer[b] > globalPeakMag) {
        globalPeakMag = magnitudeBuffer[b]
        globalPeakBin = b
      }
    }
    val dominantPeak = fftProcessor.interpolatePeak(magnitudeBuffer, globalPeakBin, sampleRateHz)
    val dominantPeakDb = FftProcessor.magnitudeToDbfs(dominantPeak.magnitude).coerceIn(-110f, 0f)

    // 6. Evaluate target mains fundamental (50 Hz) + higher-frequency harmonics (100..300 Hz)
    val baseHz = config.mainsFrequency.hz
    val harmonics = ArrayList<HarmonicReading>(config.harmonicCount)
    var detectedHarmonics = 0
    var strongHarmonicSumSnr = 0f
    var maxHarmonicSnr = -60f
    var fundamentalSnr = -60f
    var weightedFloorSum = 0.0
    var floorCount = 0

    for (order in 1..config.harmonicCount) {
      val nominalHz = baseHz * order
      val searchMinBin = max(2, floor((nominalHz - config.toleranceHz) / binWidth).toInt())
      val searchMaxBin =
        min(magnitudeBuffer.lastIndex - 2, ceil((nominalHz + config.toleranceHz) / binWidth).toInt())

      var localPeakBin = searchMinBin
      var localPeakMag = 0f
      for (b in searchMinBin..searchMaxBin) {
        if (magnitudeBuffer[b] > localPeakMag) {
          localPeakMag = magnitudeBuffer[b]
          localPeakBin = b
        }
      }

      val interp = fftProcessor.interpolatePeak(magnitudeBuffer, localPeakBin, sampleRateHz)

      // Compute local sideband median noise floor ([f - 18 Hz .. f - 5.5 Hz] and [f + 5.5 Hz .. f + 18 Hz])
      val sidebandFloor =
        computeSidebandMedian(
          nominalHz = nominalHz,
          excludeHalfHz = config.toleranceHz + 2.0f,
          outerHalfHz = 18.0f,
          binWidth = binWidth,
        )

      // Combine with calibrated ambient spectrum (if user calibrated) and adaptive floor
      val calibratedVal = calibratedSpectrum?.getOrNull(localPeakBin) ?: 0f
      val adaptiveVal = floorBuf[localPeakBin]
      val combinedFloorMag =
        max(
          MIN_LINEAR_FLOOR,
          max(sidebandFloor, max(calibratedVal, adaptiveVal * 0.75f)),
        )

      val snrDb =
        (20.0 * log10(localPeakMag.toDouble().coerceAtLeast(1e-9) / combinedFloorMag.toDouble()))
          .toFloat()
      val magDb = FftProcessor.magnitudeToDbfs(localPeakMag).coerceIn(-110f, 0f)
      val floorDb = FftProcessor.magnitudeToDbfs(combinedFloorMag).coerceIn(-110f, 0f)

      // Require minimum absolute signal above digital silence (-88 dBFS) & SNR >= threshold
      val isHarmonicPresent =
        snrDb >= config.snrThresholdDb && magDb > MIN_ABSOLUTE_DETECT_DBFS

      if (order == 1) {
        fundamentalSnr = snrDb
      }
      if (snrDb > maxHarmonicSnr) {
        maxHarmonicSnr = snrDb
      }
      if (isHarmonicPresent) {
        detectedHarmonics++
        strongHarmonicSumSnr += snrDb
      }

      weightedFloorSum += combinedFloorMag.toDouble()
      floorCount++

      harmonics.add(
        HarmonicReading(
          order = order,
          nominalHz = nominalHz,
          measuredHz = interp.frequencyHz,
          magnitudeDb = magDb,
          noiseFloorDb = floorDb,
          snrDb = snrDb,
          isDetected = isHarmonicPresent,
        )
      )
    }

    // 7. Compute overall noise floor baseline (dBFS) and composite Mains SNR
    val avgMainsFloorMag =
      if (floorCount > 0) (weightedFloorSum / floorCount).toFloat() else MIN_LINEAR_FLOOR
    val spectralNoiseFloorDb = FftProcessor.magnitudeToDbfs(avgMainsFloorMag).coerceIn(-110f, 0f)
    val effectiveNoiseFloorDb =
      calibratedAmbientRmsDb?.let { max(it, spectralNoiseFloorDb) } ?: spectralNoiseFloorDb

    // Composite Mains SNR: prioritize fundamental if strong, else strongest/average detected harmonics
    val mainsSnrDb =
      when {
        detectedHarmonics >= 2 -> max(fundamentalSnr, strongHarmonicSumSnr / detectedHarmonics)
        else -> max(fundamentalSnr, maxHarmonicSnr)
      }.coerceIn(-20f, 80f)

    // 8. Decision logic:
    // AC is detected if:
    // - Fundamental (50 Hz) exceeds SNR threshold AND is tonal (not broadband impulse), OR
    // - At least 2 hum harmonics (e.g., 50+100 Hz or 100+150 Hz on mics with low-end rolloff) exceed threshold
    val fundamentalDetected = harmonics.firstOrNull()?.isDetected == true
    val rawCandidatePresent =
      (fundamentalDetected && (detectedHarmonics >= 1)) || (detectedHarmonics >= 2)

    // Hysteresis: require 2 consecutive positive frames to latch ON, 3 clear frames to drop OFF
    if (rawCandidatePresent) {
      acConfirmStreak++
      acClearStreak = 0
      if (acConfirmStreak >= 2) {
        latchedAcPresent = true
      }
    } else {
      acClearStreak++
      acConfirmStreak = 0
      if (acClearStreak >= 3) {
        latchedAcPresent = false
      }
    }

    val status = if (latchedAcPresent) AcStatus.AC_PRESENT else AcStatus.NO_AC_DETECTED

    val confidence =
      if (latchedAcPresent) {
        val margin = (mainsSnrDb - config.snrThresholdDb).coerceAtLeast(0f)
        val harmonicBonus = (detectedHarmonics.toFloat() / 3f).coerceIn(0f, 1f) * 0.35f
        (0.55f + (margin / 20f).coerceIn(0f, 0.45f) * 0.65f + harmonicBonus).coerceIn(0f, 1f)
      } else {
        (mainsSnrDb / config.snrThresholdDb).coerceIn(0f, 0.49f)
      }

    // If AC is present and dominant peak is near a mains harmonic or fundamental, keep real peak;
    // dominantPeak.frequencyHz always reflects the true FFT max/peak frequency in [25..800 Hz].
    return AcAnalysisSnapshot(
      status = status,
      peakFrequencyHz = dominantPeak.frequencyHz,
      peakMagnitudeDb = dominantPeakDb,
      signalLevelDbfs = signalLevelDbfs,
      noiseFloorDbfs = effectiveNoiseFloorDb,
      mainsSnrDb = mainsSnrDb,
      confidence = confidence,
      harmonics = harmonics,
      spectrum = buildSpectrumPreview(sampleRateHz, binWidth, config),
      isBaselineCalibrated = calibratedSpectrum != null,
      calibrationProgress = if (calibratedSpectrum != null) 1f else 0f,
      timestampMs = timestampMs,
    )
  }

  private fun computeLocalBinMedian(bin: Int, halfWindow: Int): Float {
    var count = 0
    val start = max(0, bin - halfWindow)
    val end = min(magnitudeBuffer.lastIndex, bin + halfWindow)
    for (b in start..end) {
      if (count < scratchSideband.size) {
        scratchSideband[count++] = magnitudeBuffer[b]
      }
    }
    if (count == 0) return MIN_LINEAR_FLOOR
    scratchSideband.sort(0, count)
    return scratchSideband[count / 2].coerceAtLeast(MIN_LINEAR_FLOOR)
  }

  private fun computeSidebandMedian(
    nominalHz: Float,
    excludeHalfHz: Float,
    outerHalfHz: Float,
    binWidth: Float,
  ): Float {
    var count = 0
    val leftStart = max(2, floor((nominalHz - outerHalfHz) / binWidth).toInt())
    val leftEnd = max(2, floor((nominalHz - excludeHalfHz) / binWidth).toInt())
    for (b in leftStart..leftEnd) {
      if (count < scratchSideband.size) {
        scratchSideband[count++] = magnitudeBuffer[b]
      }
    }

    val rightStart =
      min(magnitudeBuffer.lastIndex - 2, ceil((nominalHz + excludeHalfHz) / binWidth).toInt())
    val rightEnd =
      min(magnitudeBuffer.lastIndex - 2, ceil((nominalHz + outerHalfHz) / binWidth).toInt())
    for (b in rightStart..rightEnd) {
      if (count < scratchSideband.size) {
        scratchSideband[count++] = magnitudeBuffer[b]
      }
    }

    if (count == 0) return MIN_LINEAR_FLOOR
    scratchSideband.sort(0, count)
    return scratchSideband[count / 2].coerceAtLeast(MIN_LINEAR_FLOOR)
  }

  private fun buildSpectrumPreview(
    sampleRateHz: Int,
    binWidth: Float,
    config: AcDetectorConfig,
  ): List<SpectrumBin> {
    val maxHz = min(config.analysisMaxHz, sampleRateHz * 0.45f)
    val startBin = max(1, floor(15f / binWidth).toInt())
    val endBin = min(magnitudeBuffer.lastIndex, ceil(maxHz / binWidth).toInt())
    val floorRef = calibratedSpectrum ?: adaptiveFloor
    val list = ArrayList<SpectrumBin>((endBin - startBin + 1).coerceAtLeast(0))
    for (b in startBin..endBin) {
      val freq = b * binWidth
      val magDb = FftProcessor.magnitudeToDbfs(magnitudeBuffer[b]).coerceIn(-110f, 0f)
      val floorVal = floorRef?.getOrNull(b) ?: MIN_LINEAR_FLOOR
      val floorDb = FftProcessor.magnitudeToDbfs(floorVal).coerceIn(-110f, 0f)
      list.add(SpectrumBin(frequencyHz = freq, magnitudeDb = magDb, noiseFloorDb = floorDb))
    }
    return list
  }

  companion object {
    private const val MIN_LINEAR_FLOOR = 1e-5f // -100 dBFS
    private const val MIN_ABSOLUTE_DETECT_DBFS = -88f
  }
}
