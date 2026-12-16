package com.example.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-precision Radix-2 Cooley-Tukey FFT processor with DC removal, Hann windowing,
 * and parabolic spectral peak interpolation for low-frequency mains hum analysis.
 */
class FftProcessor(val fftSize: Int = DEFAULT_FFT_SIZE) {

  init {
    require(fftSize > 0 && (fftSize and (fftSize - 1)) == 0) {
      "fftSize must be a positive power of 2, got $fftSize"
    }
  }

  private val window = DoubleArray(fftSize)
  private val real = DoubleArray(fftSize)
  private val imag = DoubleArray(fftSize)
  private val bitReversedIndices = IntArray(fftSize)

  // Precomputed twiddle factors per stage for speed
  private val cosTable = DoubleArray(fftSize / 2)
  private val sinTable = DoubleArray(fftSize / 2)

  // Coherent gain of Hann window is 0.5; single-sided scale = 2 / (N * 0.5) = 4 / N
  private val amplitudeScale = 4.0 / fftSize.toDouble()

  init {
    val nMinus1 = (fftSize - 1).toDouble()
    for (i in 0 until fftSize) {
      window[i] = 0.5 * (1.0 - cos(2.0 * PI * i / nMinus1))
    }

    val bits = Integer.numberOfTrailingZeros(fftSize)
    for (i in 0 until fftSize) {
      var rev = 0
      var x = i
      for (b in 0 until bits) {
        rev = (rev shl 1) or (x and 1)
        x = x ushr 1
      }
      bitReversedIndices[i] = rev
    }

    for (k in 0 until fftSize / 2) {
      val angle = -2.0 * PI * k / fftSize
      cosTable[k] = cos(angle)
      sinTable[k] = sin(angle)
    }
  }

  /**
   * Computes single-sided linear magnitude spectrum of length `fftSize / 2 + 1`.
   * Removes DC offset and applies a Hann window before running the FFT.
   */
  fun computeMagnitudeSpectrum(
    samples: FloatArray,
    outMagnitudes: FloatArray = FloatArray(fftSize / 2 + 1),
  ): FloatArray {
    require(samples.size >= fftSize) {
      "Input samples (${samples.size}) must be at least fftSize ($fftSize)"
    }
    require(outMagnitudes.size >= fftSize / 2 + 1) {
      "Output array must hold at least ${fftSize / 2 + 1} bins"
    }

    // 1. Compute DC mean so low-frequency ADC offset doesn't leak into 0-50 Hz
    var sum = 0.0
    for (i in 0 until fftSize) {
      sum += samples[i]
    }
    val mean = sum / fftSize

    // 2. Apply Hann window + bit-reversal permutation
    for (i in 0 until fftSize) {
      val windowed = (samples[i] - mean) * window[i]
      val revIdx = bitReversedIndices[i]
      real[revIdx] = windowed
      imag[revIdx] = 0.0
    }

    // 3. Iterative Radix-2 FFT butterflies
    var halfSize = 1
    while (halfSize < fftSize) {
      val step = halfSize shl 1
      val tableStep = fftSize / step
      var blockStart = 0
      while (blockStart < fftSize) {
        var twiddleIdx = 0
        for (k in 0 until halfSize) {
          val evenIdx = blockStart + k
          val oddIdx = evenIdx + halfSize
          val wr = cosTable[twiddleIdx]
          val wi = sinTable[twiddleIdx]

          val tr = wr * real[oddIdx] - wi * imag[oddIdx]
          val ti = wr * imag[oddIdx] + wi * real[oddIdx]

          real[oddIdx] = real[evenIdx] - tr
          imag[oddIdx] = imag[evenIdx] - ti
          real[evenIdx] += tr
          imag[evenIdx] += ti

          twiddleIdx += tableStep
        }
        blockStart += step
      }
      halfSize = step
    }

    // 4. Single-sided magnitude spectrum (DC and Nyquist un-doubled relative to interior bins)
    val halfN = fftSize / 2
    outMagnitudes[0] = (sqrt(real[0] * real[0] + imag[0] * imag[0]) * (2.0 / fftSize)).toFloat()
    for (k in 1 until halfN) {
      val mag = sqrt(real[k] * real[k] + imag[k] * imag[k]) * amplitudeScale
      outMagnitudes[k] = mag.toFloat()
    }
    outMagnitudes[halfN] =
      (sqrt(real[halfN] * real[halfN] + imag[halfN] * imag[halfN]) * (2.0 / fftSize)).toFloat()

    return outMagnitudes
  }

  /**
   * Parabolic interpolation on log-magnitude spectrum around bin [peakBin] for sub-bin frequency
   * precision (typically < 0.1 Hz error around 50 Hz at 44.1 kHz / 16384 FFT).
   */
  fun interpolatePeak(
    magnitudes: FloatArray,
    peakBin: Int,
    sampleRateHz: Int,
  ): InterpolatedPeak {
    val binWidth = sampleRateHz.toDouble() / fftSize.toDouble()
    if (peakBin <= 1 || peakBin >= magnitudes.size - 2) {
      return InterpolatedPeak(
        frequencyHz = (peakBin * binWidth).toFloat(),
        magnitude = magnitudes[peakBin.coerceIn(0, magnitudes.lastIndex)],
      )
    }

    val left = toLogMag(magnitudes[peakBin - 1])
    val center = toLogMag(magnitudes[peakBin])
    val right = toLogMag(magnitudes[peakBin + 1])

    val denom = left - 2.0 * center + right
    val delta =
      if (kotlin.math.abs(denom) > 1e-9) {
        (0.5 * (left - right) / denom).coerceIn(-0.5, 0.5)
      } else {
        0.0
      }

    val freqHz = (peakBin + delta) * binWidth
    val mag = magnitudes[peakBin]
    return InterpolatedPeak(frequencyHz = freqHz.toFloat(), magnitude = mag)
  }

  private fun toLogMag(m: Float): Double = ln(m.toDouble().coerceAtLeast(1e-12))

  companion object {
    const val DEFAULT_FFT_SIZE = 16384

    fun magnitudeToDbfs(magnitude: Float): Float {
      return (20.0 * log10(magnitude.toDouble().coerceAtLeast(1e-6))).toFloat()
    }
  }
}

data class InterpolatedPeak(val frequencyHz: Float, val magnitude: Float)
