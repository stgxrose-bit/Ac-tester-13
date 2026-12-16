package com.example.dsp

import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AcHumDetectorTest {

  private val sampleRate = 44100
  private val fftSize = FftProcessor.DEFAULT_FFT_SIZE
  private val config = AcDetectorConfig(mainsFrequency = MainsFrequency.HZ_50, snrThresholdDb = 12f)

  private fun generateSignal(
    harmonics: List<Pair<Float, Float>>,
    noiseAmplitude: Float = 0.0005f,
    seed: Int = 42,
  ): FloatArray {
    val rng = Random(seed)
    val out = FloatArray(fftSize)
    for (i in 0 until fftSize) {
      val t = i.toDouble() / sampleRate.toDouble()
      var sum = 0.0
      for ((freq, amp) in harmonics) {
        sum += amp * sin(2.0 * PI * freq * t)
      }
      val noise = (rng.nextDouble() * 2.0 - 1.0) * noiseAmplitude
      out[i] = (sum + noise).toFloat()
    }
    return out
  }

  @Test
  fun `detects 50Hz mains hum and harmonics as AC_PRESENT`() {
    val detector = AcHumDetector()
    val frame =
      generateSignal(
        harmonics = listOf(50f to 0.08f, 100f to 0.03f, 150f to 0.015f),
        noiseAmplitude = 0.002f,
      )

    // Two frames satisfy 2-frame attack hysteresis
    detector.analyzeFrame(frame, sampleRate, config, 1000L)
    val snapshot = detector.analyzeFrame(frame, sampleRate, config, 1050L)

    assertEquals(AcStatus.AC_PRESENT, snapshot.status)
    assertTrue(
      "Expected peak near 50 Hz, got ${snapshot.peakFrequencyHz}",
      snapshot.peakFrequencyHz in 49.0f..51.0f,
    )
    assertTrue("Expected SNR > 12 dB, got ${snapshot.mainsSnrDb}", snapshot.mainsSnrDb > 12f)
    assertTrue(snapshot.harmonics.first().isDetected)
  }

  @Test
  fun `detects higher harmonics when 50Hz fundamental is attenuated`() {
    val detector = AcHumDetector()
    val frame =
      generateSignal(
        harmonics = listOf(100f to 0.05f, 150f to 0.04f, 200f to 0.025f),
        noiseAmplitude = 0.002f,
      )

    detector.analyzeFrame(frame, sampleRate, config, 1000L)
    val snapshot = detector.analyzeFrame(frame, sampleRate, config, 1050L)

    assertEquals(AcStatus.AC_PRESENT, snapshot.status)
    assertTrue(
      "Expected peak near 100 Hz, got ${snapshot.peakFrequencyHz}",
      snapshot.peakFrequencyHz in 99.0f..101.0f,
    )
    assertTrue(snapshot.harmonics.count { it.isDetected } >= 2)
  }

  @Test
  fun `ignores broadband ambient noise as NO_AC_DETECTED`() {
    val detector = AcHumDetector()
    var lastSnapshot = AcAnalysisSnapshot()
    for (step in 1..6) {
      val noiseFrame = generateSignal(harmonics = emptyList(), noiseAmplitude = 0.08f, seed = step)
      lastSnapshot = detector.analyzeFrame(noiseFrame, sampleRate, config, step * 50L)
    }

    assertEquals(AcStatus.NO_AC_DETECTED, lastSnapshot.status)
  }

  @Test
  fun `ignores off-frequency 440Hz tone and reports accurate peak frequency`() {
    val detector = AcHumDetector()
    val frame = generateSignal(harmonics = listOf(440f to 0.1f), noiseAmplitude = 0.001f)

    detector.analyzeFrame(frame, sampleRate, config, 1000L)
    val snapshot = detector.analyzeFrame(frame, sampleRate, config, 1050L)

    assertEquals(AcStatus.NO_AC_DETECTED, snapshot.status)
    assertTrue(
      "Expected dominant peak near 440 Hz, got ${snapshot.peakFrequencyHz}",
      snapshot.peakFrequencyHz in 438.5f..441.5f,
    )
  }

  @Test
  fun `calibrated baseline suppresses weak ambient hum below baseline`() {
    val detector = AcHumDetector()
    detector.startBaselineCalibration(frames = 8)

    val ambientWithWeak50Hz =
      generateSignal(harmonics = listOf(50f to 0.01f), noiseAmplitude = 0.005f)
    for (i in 1..8) {
      detector.analyzeFrame(ambientWithWeak50Hz, sampleRate, config, i * 50L)
    }

    // Re-evaluating the same ambient signal after calibration should stay NO_AC_DETECTED
    val postCal1 = detector.analyzeFrame(ambientWithWeak50Hz, sampleRate, config, 500L)
    val postCal2 = detector.analyzeFrame(ambientWithWeak50Hz, sampleRate, config, 550L)

    assertTrue(postCal2.isBaselineCalibrated)
    assertEquals(AcStatus.NO_AC_DETECTED, postCal1.status)
    assertEquals(AcStatus.NO_AC_DETECTED, postCal2.status)
  }
}
