package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioFrame
import com.example.audio.AudioProcessingStatus
import com.example.audio.InputSourcePreference
import com.example.audio.RawAudioCaptureEngine
import com.example.audio.WiredMicHardwareState
import com.example.dsp.AcAnalysisSnapshot
import com.example.dsp.AcDetectorConfig
import com.example.dsp.AcHumDetector
import com.example.dsp.AcStatus
import com.example.dsp.FrequencyPoint
import com.example.dsp.MainsFrequency
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class GraphMode {
  FREQUENCY_TIME,
  FFT_SPECTRUM,
}

data class AcProbeUiState(
  val hasMicPermission: Boolean = false,
  val isProbing: Boolean = false,
  val config: AcDetectorConfig = AcDetectorConfig(),
  val snapshot: AcAnalysisSnapshot = AcAnalysisSnapshot(),
  val frequencyHistory: List<FrequencyPoint> = emptyList(),
  val processingStatus: AudioProcessingStatus = AudioProcessingStatus(),
  val wiredMicState: WiredMicHardwareState = WiredMicHardwareState(),
  val inputPreference: InputSourcePreference = InputSourcePreference.WIRED_35MM_PREFERRED,
  val graphMode: GraphMode = GraphMode.FREQUENCY_TIME,
  val graphMaxHz: Float = 350f,
  val errorMessage: String? = null,
)

class AcProbeViewModel(
  application: Application,
  private val detector: AcHumDetector,
  private val frameFlowProvider: (InputSourcePreference) -> Flow<AudioFrame>,
  private val wiredMicStateFlow: Flow<WiredMicHardwareState>,
) : AndroidViewModel(application) {

  @Suppress("unused")
  constructor(application: Application) : this(
    application = application,
    detector = AcHumDetector(),
    frameFlowProvider = { pref -> RawAudioCaptureEngine(application).captureFrames(pref) },
    wiredMicStateFlow = RawAudioCaptureEngine(application).observeWiredMicState(),
  )

  // Convenience constructor for tests that don't specify a wired-mic flow
  constructor(
    application: Application,
    detector: AcHumDetector,
    frameFlowProvider: () -> Flow<AudioFrame>,
  ) : this(
    application = application,
    detector = detector,
    frameFlowProvider = { _ -> frameFlowProvider() },
    wiredMicStateFlow = emptyFlow(),
  )

  private val _uiState = MutableStateFlow(AcProbeUiState())
  val uiState: StateFlow<AcProbeUiState> = _uiState.asStateFlow()

  private val historyBuffer = ArrayDeque<FrequencyPoint>(MAX_HISTORY_POINTS)
  private var captureJob: Job? = null

  init {
    viewModelScope.launch {
      wiredMicStateFlow.collect { wiredState ->
        val previous = _uiState.value.wiredMicState
        _uiState.update { it.copy(wiredMicState = wiredState) }

        // Automatically re-route active stream when 3.5mm wired earphone mic is plugged/unplugged
        if (
          _uiState.value.isProbing &&
            _uiState.value.inputPreference == InputSourcePreference.WIRED_35MM_PREFERRED &&
            (previous.isWired35mmConnected != wiredState.isWired35mmConnected ||
              previous.wiredDeviceId != wiredState.wiredDeviceId)
        ) {
          restartProbing()
        }
      }
    }
  }

  fun onPermissionResult(granted: Boolean) {
    _uiState.update { it.copy(hasMicPermission = granted, errorMessage = null) }
    if (granted && !_uiState.value.isProbing) {
      startProbing()
    } else if (!granted) {
      stopProbing()
    }
  }

  fun startProbing() {
    if (!_uiState.value.hasMicPermission) return
    if (captureJob?.isActive == true) return

    detector.resetState()
    _uiState.update { it.copy(isProbing = true, errorMessage = null) }
    val preference = _uiState.value.inputPreference

    captureJob =
      viewModelScope.launch {
        frameFlowProvider(preference)
          .catch { err ->
            _uiState.update {
              it.copy(
                isProbing = false,
                errorMessage = err.message ?: "Microphone stream stopped unexpectedly.",
                snapshot = it.snapshot.copy(status = AcStatus.STANDBY),
              )
            }
          }
          .collect { frame ->
            val currentConfig = _uiState.value.config
            val analysis =
              detector.analyzeFrame(
                samples = frame.samples,
                sampleRateHz = frame.sampleRateHz,
                config = currentConfig,
                timestampMs = frame.timestampMs,
              )

            if (analysis.status != AcStatus.CALIBRATING) {
              if (historyBuffer.size >= MAX_HISTORY_POINTS) {
                historyBuffer.removeFirst()
              }
              historyBuffer.addLast(
                FrequencyPoint(
                  timestampMs = analysis.timestampMs,
                  peakFrequencyHz = analysis.peakFrequencyHz,
                  mainsSnrDb = analysis.mainsSnrDb,
                  isAcPresent = analysis.status == AcStatus.AC_PRESENT,
                )
              )
            }

            _uiState.update {
              it.copy(
                snapshot = analysis,
                frequencyHistory = historyBuffer.toList(),
                processingStatus = frame.processingStatus,
                errorMessage = null,
              )
            }
          }
      }
  }

  private fun restartProbing() {
    captureJob?.cancel()
    captureJob = null
    startProbing()
  }

  fun stopProbing() {
    captureJob?.cancel()
    captureJob = null
    detector.resetState()
    _uiState.update {
      it.copy(
        isProbing = false,
        snapshot = it.snapshot.copy(status = AcStatus.STANDBY),
      )
    }
  }

  fun toggleProbing() {
    if (_uiState.value.isProbing) {
      stopProbing()
    } else {
      startProbing()
    }
  }

  fun setInputPreference(preference: InputSourcePreference) {
    if (_uiState.value.inputPreference == preference) return
    _uiState.update { it.copy(inputPreference = preference) }
    if (_uiState.value.isProbing) {
      restartProbing()
    }
  }

  fun calibrateNoiseFloor() {
    if (!_uiState.value.isProbing && _uiState.value.hasMicPermission) {
      startProbing()
    }
    detector.startBaselineCalibration(frames = 24)
  }

  fun resetBaselineToAuto() {
    detector.clearBaselineCalibration()
  }

  fun updateSnrThreshold(thresholdDb: Float) {
    val clamped = thresholdDb.coerceIn(6f, 24f)
    _uiState.update {
      it.copy(config = it.config.copy(snrThresholdDb = clamped))
    }
  }

  fun updateMainsFrequency(freq: MainsFrequency) {
    _uiState.update {
      it.copy(config = it.config.copy(mainsFrequency = freq))
    }
  }

  fun setGraphMode(mode: GraphMode) {
    _uiState.update { it.copy(graphMode = mode) }
  }

  fun toggleGraphRange() {
    _uiState.update { state ->
      val nextMax = if (state.graphMaxHz < 500f) 600f else 350f
      state.copy(graphMaxHz = nextMax)
    }
  }

  fun clearHistory() {
    historyBuffer.clear()
    _uiState.update { it.copy(frequencyHistory = emptyList()) }
  }

  override fun onCleared() {
    super.onCleared()
    captureJob?.cancel()
  }

  companion object {
    const val MAX_HISTORY_POINTS = 140
  }
}
