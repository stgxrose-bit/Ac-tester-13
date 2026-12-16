package com.example.dsp

enum class AcStatus {
  STANDBY,
  CALIBRATING,
  NO_AC_DETECTED,
  AC_PRESENT,
}

enum class MainsFrequency(val hz: Float, val label: String) {
  HZ_50(50f, "50 Hz"),
  HZ_60(60f, "60 Hz"),
}

data class AcDetectorConfig(
  val mainsFrequency: MainsFrequency = MainsFrequency.HZ_50,
  val snrThresholdDb: Float = 12.0f,
  val harmonicCount: Int = 6,
  val toleranceHz: Float = 3.5f,
  val analysisMinHz: Float = 25f,
  val analysisMaxHz: Float = 800f,
)

data class HarmonicReading(
  val order: Int,
  val nominalHz: Float,
  val measuredHz: Float,
  val magnitudeDb: Float,
  val noiseFloorDb: Float,
  val snrDb: Float,
  val isDetected: Boolean,
)

data class FrequencyPoint(
  val timestampMs: Long,
  val peakFrequencyHz: Float,
  val mainsSnrDb: Float,
  val isAcPresent: Boolean,
)

data class SpectrumBin(
  val frequencyHz: Float,
  val magnitudeDb: Float,
  val noiseFloorDb: Float,
)

data class AcAnalysisSnapshot(
  val status: AcStatus = AcStatus.STANDBY,
  val peakFrequencyHz: Float = 0f,
  val peakMagnitudeDb: Float = -96f,
  val signalLevelDbfs: Float = -96f,
  val noiseFloorDbfs: Float = -96f,
  val mainsSnrDb: Float = 0f,
  val confidence: Float = 0f,
  val harmonics: List<HarmonicReading> = emptyList(),
  val spectrum: List<SpectrumBin> = emptyList(),
  val isBaselineCalibrated: Boolean = false,
  val calibrationProgress: Float = 0f,
  val timestampMs: Long = 0L,
)
