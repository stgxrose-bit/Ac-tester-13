package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.example.dsp.FftProcessor
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

enum class InputSourcePreference {
  WIRED_35MM_PREFERRED,
  BUILTIN_MIC,
}

data class WiredMicHardwareState(
  val isWired35mmConnected: Boolean = false,
  val wiredDeviceLabel: String? = null,
  val wiredDeviceId: Int? = null,
)

data class AudioProcessingStatus(
  val audioSourceLabel: String = "UNPROCESSED",
  val sampleRateHz: Int = 44100,
  val aecDisabled: Boolean = true,
  val nsDisabled: Boolean = true,
  val agcDisabled: Boolean = true,
  val isFloatPcm: Boolean = true,
  val activeInputLabel: String = "Built-in Mic",
  val isWiredJackRouted: Boolean = false,
)

data class AudioFrame(
  val samples: FloatArray,
  val sampleRateHz: Int,
  val processingStatus: AudioProcessingStatus,
  val timestampMs: Long,
)

/**
 * Captures raw, unprocessed microphone PCM frames while prioritizing a wired 3.5mm earphone/headset
 * microphone via [AudioRecord.setPreferredDevice] and bypassing OS voice processing (AEC, NS, AGC)
 * so low-frequency 50 Hz mains hum and harmonics are preserved intact.
 */
class RawAudioCaptureEngine(
  private val context: Context,
  private val fftSize: Int = FftProcessor.DEFAULT_FFT_SIZE,
  private val hopSize: Int = DEFAULT_HOP_SIZE,
) {

  private val audioManager: AudioManager?
    get() = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

  /**
   * Emits live updates whenever a 3.5mm wired headset microphone (or USB-C 3.5mm adapter) is
   * plugged in or unplugged.
   */
  fun observeWiredMicState(): Flow<WiredMicHardwareState> =
    callbackFlow {
      val manager = audioManager
      trySend(readWiredMicState(manager))

      if (manager == null) {
        awaitClose {}
        return@callbackFlow
      }

      val callback =
        object : AudioDeviceCallback() {
          override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            trySend(readWiredMicState(manager))
          }

          override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            trySend(readWiredMicState(manager))
          }
        }

      manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
      awaitClose { manager.unregisterAudioDeviceCallback(callback) }
    }.distinctUntilChanged()

  fun currentWiredMicState(): WiredMicHardwareState = readWiredMicState(audioManager)

  @SuppressLint("MissingPermission")
  fun captureFrames(
    preference: InputSourcePreference = InputSourcePreference.WIRED_35MM_PREFERRED
  ): Flow<AudioFrame> =
    flow {
      val manager = audioManager
      val supportsUnprocessed =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
          manager?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        } else {
          false
        }

      val nativeRate =
        manager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()

      val candidateSources = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
          add(
            MediaRecorder.AudioSource.UNPROCESSED to
              if (supportsUnprocessed) "UNPROCESSED" else "UNPROCESSED (HAL)"
          )
        }
        add(MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION")
        add(MediaRecorder.AudioSource.MIC to "MIC (RAW)")
      }

      val candidateRates = buildList {
        if (nativeRate != null && nativeRate in listOf(44100, 48000)) {
          add(nativeRate)
        }
        if (44100 !in this) add(44100)
        if (48000 !in this) add(48000)
      }

      val preferredDevice = findPreferredInputDevice(manager, preference)

      var audioRecord: AudioRecord? = null
      var selectedSourceLabel = "MIC"
      var selectedSampleRate = 44100
      var usingFloat = true

      outer@ for ((source, label) in candidateSources) {
        for (rate in candidateRates) {
          for (encoding in listOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)) {
            val minBufBytes =
              AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, encoding)
            if (minBufBytes <= 0) continue

            val bytesPerSample = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
            val bufferBytes = max(minBufBytes * 2, hopSize * bytesPerSample * 4)

            val candidate =
              try {
                AudioRecord.Builder()
                  .setAudioSource(source)
                  .setAudioFormat(
                    AudioFormat.Builder()
                      .setEncoding(encoding)
                      .setSampleRate(rate)
                      .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                      .build()
                  )
                  .setBufferSizeInBytes(bufferBytes)
                  .build()
              } catch (_: Throwable) {
                null
              }

            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
              if (preferredDevice != null) {
                candidate.setPreferredDevice(preferredDevice)
              }
              audioRecord = candidate
              selectedSourceLabel = label
              selectedSampleRate = rate
              usingFloat = encoding == AudioFormat.ENCODING_PCM_FLOAT
              break@outer
            } else {
              candidate?.release()
            }
          }
        }
      }

      val record =
        audioRecord
          ?: throw IllegalStateException("Unable to initialize microphone AudioRecord stream.")

      var aec: AcousticEchoCanceler? = null
      var ns: NoiseSuppressor? = null
      var agc: AutomaticGainControl? = null

      val sessionId = record.audioSessionId
      var aecDisabled = true
      var nsDisabled = true
      var agcDisabled = true

      try {
        if (AcousticEchoCanceler.isAvailable()) {
          aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = false }
          aecDisabled = aec == null || !aec.enabled
        }
        if (NoiseSuppressor.isAvailable()) {
          ns = NoiseSuppressor.create(sessionId)?.apply { enabled = false }
          nsDisabled = ns == null || !ns.enabled
        }
        if (AutomaticGainControl.isAvailable()) {
          agc = AutomaticGainControl.create(sessionId)?.apply { enabled = false }
          agcDisabled = agc == null || !agc.enabled
        }
      } catch (_: Throwable) {
        // Some HALs throw when querying/attaching effects on UNPROCESSED source (already bypassed).
      }

      val currentRoutedDevice = AtomicReference<AudioDeviceInfo?>(record.routedDevice ?: preferredDevice)
      val routingListener =
        AudioRouting.OnRoutingChangedListener { router ->
          currentRoutedDevice.set(router?.routedDevice ?: preferredDevice)
        }
      runCatching {
        record.addOnRoutingChangedListener(routingListener, Handler(Looper.getMainLooper()))
      }

      val ringBuffer = FloatArray(fftSize)
      var ringWriteIndex = 0
      var totalSamplesCollected = 0
      var samplesSinceLastHop = 0

      val floatReadBuf = if (usingFloat) FloatArray(hopSize) else FloatArray(0)
      val shortReadBuf = if (!usingFloat) ShortArray(hopSize) else ShortArray(0)
      val orderedWindow = FloatArray(fftSize)

      try {
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
          throw IllegalStateException("Microphone stream failed to enter recording state.")
        }

        // Re-check actual routed device once recording starts
        record.routedDevice?.let { currentRoutedDevice.set(it) }

        while (currentCoroutineContext().isActive) {
          val samplesRead =
            if (usingFloat) {
              record.read(floatReadBuf, 0, hopSize, AudioRecord.READ_BLOCKING)
            } else {
              record.read(shortReadBuf, 0, hopSize)
            }

          if (samplesRead <= 0) {
            if (samplesRead < 0) {
              throw IllegalStateException("AudioRecord read error code: $samplesRead")
            }
            continue
          }

          for (i in 0 until samplesRead) {
            val sample =
              if (usingFloat) {
                floatReadBuf[i]
              } else {
                shortReadBuf[i].toFloat() / 32768f
              }
            ringBuffer[ringWriteIndex] = sample
            ringWriteIndex = (ringWriteIndex + 1) % fftSize
          }

          totalSamplesCollected += samplesRead
          samplesSinceLastHop += samplesRead

          if (totalSamplesCollected >= fftSize && samplesSinceLastHop >= hopSize) {
            samplesSinceLastHop = 0
            val tailLen = fftSize - ringWriteIndex
            System.arraycopy(ringBuffer, ringWriteIndex, orderedWindow, 0, tailLen)
            if (ringWriteIndex > 0) {
              System.arraycopy(ringBuffer, 0, orderedWindow, tailLen, ringWriteIndex)
            }

            val routed = record.routedDevice ?: currentRoutedDevice.get()
            val wiredRouted = isWiredInputDevice(routed)
            val inputLabel = describeInputDevice(routed, preferredDevice)

            emit(
              AudioFrame(
                samples = orderedWindow.copyOf(),
                sampleRateHz = selectedSampleRate,
                processingStatus =
                  AudioProcessingStatus(
                    audioSourceLabel = selectedSourceLabel,
                    sampleRateHz = selectedSampleRate,
                    aecDisabled = aecDisabled,
                    nsDisabled = nsDisabled,
                    agcDisabled = agcDisabled,
                    isFloatPcm = usingFloat,
                    activeInputLabel = inputLabel,
                    isWiredJackRouted = wiredRouted,
                  ),
                timestampMs = System.currentTimeMillis(),
              )
            )
          }
        }
      } finally {
        runCatching { record.removeOnRoutingChangedListener(routingListener) }
        runCatching {
          if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
            record.stop()
          }
        }
        runCatching { record.release() }
        runCatching { aec?.release() }
        runCatching { ns?.release() }
        runCatching { agc?.release() }
      }
    }.flowOn(Dispatchers.IO)

  private fun readWiredMicState(manager: AudioManager?): WiredMicHardwareState {
    val device = findWiredInputDevice(manager)
    return WiredMicHardwareState(
      isWired35mmConnected = device != null,
      wiredDeviceLabel = device?.let { describeInputDevice(it, null) },
      wiredDeviceId = device?.id,
    )
  }

  private fun findPreferredInputDevice(
    manager: AudioManager?,
    preference: InputSourcePreference,
  ): AudioDeviceInfo? {
    val inputs = manager?.getDevices(AudioManager.GET_DEVICES_INPUTS) ?: return null
    return when (preference) {
      InputSourcePreference.WIRED_35MM_PREFERRED ->
        findWiredInputDevice(manager)
          ?: inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
      InputSourcePreference.BUILTIN_MIC ->
        inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
    }
  }

  private fun findWiredInputDevice(manager: AudioManager?): AudioDeviceInfo? {
    val inputs = manager?.getDevices(AudioManager.GET_DEVICES_INPUTS) ?: return null
    // Prioritize native 3.5mm TRRS wired headset mic, then analog line-in, then USB-C 3.5mm dongle
    return inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }
      ?: inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_LINE_ANALOG }
      ?: inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_AUX_LINE }
      ?: inputs.firstOrNull {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
          it.type == AudioDeviceInfo.TYPE_USB_HEADSET
      }
      ?: inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE }
  }

  private fun isWiredInputDevice(device: AudioDeviceInfo?): Boolean {
    if (device == null) return false
    return when (device.type) {
      AudioDeviceInfo.TYPE_WIRED_HEADSET,
      AudioDeviceInfo.TYPE_LINE_ANALOG,
      AudioDeviceInfo.TYPE_AUX_LINE,
      AudioDeviceInfo.TYPE_USB_DEVICE -> true
      else ->
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
          device.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }
  }

  private fun describeInputDevice(
    device: AudioDeviceInfo?,
    fallbackDevice: AudioDeviceInfo?,
  ): String {
    val target = device ?: fallbackDevice ?: return "Built-in Mic"
    return when (target.type) {
      AudioDeviceInfo.TYPE_WIRED_HEADSET -> "3.5mm Wired Headset Mic"
      AudioDeviceInfo.TYPE_LINE_ANALOG,
      AudioDeviceInfo.TYPE_AUX_LINE -> "3.5mm Analog Line-In"
      AudioDeviceInfo.TYPE_USB_DEVICE -> "USB 3.5mm Mic Adapter"
      AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in Mic"
      else ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
          target.type == AudioDeviceInfo.TYPE_USB_HEADSET
        ) {
          "USB-C 3.5mm Headset Mic"
        } else {
          target.productName?.toString()?.takeIf { it.isNotBlank() } ?: "External Mic"
        }
    }
  }

  companion object {
    const val DEFAULT_HOP_SIZE = 2048
  }
}
