package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.audio.AudioProcessingStatus
import com.example.audio.InputSourcePreference
import com.example.audio.WiredMicHardwareState
import com.example.dsp.AcAnalysisSnapshot
import com.example.dsp.AcStatus
import com.example.dsp.HarmonicReading
import com.example.dsp.MainsFrequency
import com.example.ui.theme.AcPresentAmber
import com.example.ui.theme.AcPresentBorder
import com.example.ui.theme.AcPresentHot
import com.example.ui.theme.AcPresentSurface
import com.example.ui.theme.CalibratingViolet
import com.example.ui.theme.InstrumentBg
import com.example.ui.theme.InstrumentBorder
import com.example.ui.theme.InstrumentSurface
import com.example.ui.theme.InstrumentSurfaceElevated
import com.example.ui.theme.MonoNumericLarge
import com.example.ui.theme.MonoNumericMedium
import com.example.ui.theme.MonoNumericSmall
import com.example.ui.theme.NoAcBorder
import com.example.ui.theme.NoAcSurface
import com.example.ui.theme.NoAcTeal
import com.example.ui.theme.ScopeCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun AcProbeRoute(
  viewModel: AcProbeViewModel,
  autoRequestPermission: Boolean = true,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var permissionRequestedOnce by remember { mutableStateOf(false) }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      viewModel.onPermissionResult(granted)
    }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        val granted =
          ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionResult(granted)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(autoRequestPermission) {
    val granted =
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    viewModel.onPermissionResult(granted)
    if (!granted && autoRequestPermission && !permissionRequestedOnce) {
      permissionRequestedOnce = true
      permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
  }

  // Trigger tactile pulse when AC status locks onto AC_PRESENT
  val haptics = LocalHapticFeedback.current
  var previousStatus by remember { mutableStateOf(AcStatus.STANDBY) }
  LaunchedEffect(uiState.snapshot.status) {
    if (uiState.snapshot.status == AcStatus.AC_PRESENT && previousStatus != AcStatus.AC_PRESENT) {
      haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    previousStatus = uiState.snapshot.status
  }

  AcProbeScreen(
    uiState = uiState,
    onRequestMicPermission = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
    onOpenSettings = {
      val intent =
        Intent(
          Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
          Uri.fromParts("package", context.packageName, null),
        )
      context.startActivity(intent)
    },
    onToggleProbing = viewModel::toggleProbing,
    onCalibrateFloor = viewModel::calibrateNoiseFloor,
    onResetFloor = viewModel::resetBaselineToAuto,
    onSnrThresholdChange = viewModel::updateSnrThreshold,
    onMainsFrequencyChange = viewModel::updateMainsFrequency,
    onSelectGraphMode = viewModel::setGraphMode,
    onToggleGraphRange = viewModel::toggleGraphRange,
    onInputPreferenceChange = viewModel::setInputPreference,
  )
}

@Composable
fun AcProbeScreen(
  uiState: AcProbeUiState,
  onRequestMicPermission: () -> Unit,
  onOpenSettings: () -> Unit,
  onToggleProbing: () -> Unit,
  onCalibrateFloor: () -> Unit,
  onResetFloor: () -> Unit,
  onSnrThresholdChange: (Float) -> Unit,
  onMainsFrequencyChange: (MainsFrequency) -> Unit,
  onSelectGraphMode: (GraphMode) -> Unit,
  onToggleGraphRange: () -> Unit,
  onInputPreferenceChange: (InputSourcePreference) -> Unit = {},
) {
  Scaffold(
    containerColor = InstrumentBg,
    contentWindowInsets = WindowInsets.safeDrawing,
  ) { innerPadding ->
    BoxWithConstraints(
      modifier =
        Modifier.fillMaxSize()
          .background(
            Brush.verticalGradient(
              colors = listOf(Color(0xFF0D131A), InstrumentBg),
            )
          )
          .padding(innerPadding)
    ) {
      val isWideLayout = maxWidth >= 760.dp

      Column(modifier = Modifier.fillMaxSize()) {
        InstrumentTopBar(
          isProbing = uiState.isProbing,
          hasPermission = uiState.hasMicPermission,
          processingStatus = uiState.processingStatus,
          wiredMicState = uiState.wiredMicState,
          onToggleProbing = onToggleProbing,
        )

        if (isWideLayout) {
          Row(
            modifier =
              Modifier.fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            Column(
              modifier =
                Modifier.weight(0.46f)
                  .verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              if (!uiState.hasMicPermission) {
                PermissionCard(
                  onRequestMicPermission = onRequestMicPermission,
                  onOpenSettings = onOpenSettings,
                )
              }
              uiState.errorMessage?.let { ErrorBanner(it) }
              WiredInputStatusStrip(
                wiredMicState = uiState.wiredMicState,
                processingStatus = uiState.processingStatus,
                inputPreference = uiState.inputPreference,
                isProbing = uiState.isProbing,
                onInputPreferenceChange = onInputPreferenceChange,
              )
              HeroStatusCard(
                snapshot = uiState.snapshot,
                hasPermission = uiState.hasMicPermission,
                isProbing = uiState.isProbing,
                snrThresholdDb = uiState.config.snrThresholdDb,
              )
              TelemetryReadoutRow(snapshot = uiState.snapshot)
              CalibrationControlsCard(
                snapshot = uiState.snapshot,
                isProbing = uiState.isProbing,
                hasPermission = uiState.hasMicPermission,
                snrThresholdDb = uiState.config.snrThresholdDb,
                mainsFrequency = uiState.config.mainsFrequency,
                processingStatus = uiState.processingStatus,
                onCalibrateFloor = onCalibrateFloor,
                onResetFloor = onResetFloor,
                onSnrThresholdChange = onSnrThresholdChange,
                onMainsFrequencyChange = onMainsFrequencyChange,
              )
            }

            Column(
              modifier =
                Modifier.weight(0.54f)
                  .verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              FrequencyGraphCard(
                graphMode = uiState.graphMode,
                onSelectGraphMode = onSelectGraphMode,
                frequencyHistory = uiState.frequencyHistory,
                spectrum = uiState.snapshot.spectrum,
                mainsFrequency = uiState.config.mainsFrequency,
                graphMaxHz = uiState.graphMaxHz,
                onToggleRange = onToggleGraphRange,
                isProbing = uiState.isProbing,
              )
              HarmonicsMatrixCard(
                harmonics = uiState.snapshot.harmonics,
                mainsFrequency = uiState.config.mainsFrequency,
                snrThresholdDb = uiState.config.snrThresholdDb,
              )
            }
          }
        } else {
          Column(
            modifier =
              Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Column(
              modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              if (!uiState.hasMicPermission) {
                PermissionCard(
                  onRequestMicPermission = onRequestMicPermission,
                  onOpenSettings = onOpenSettings,
                )
              }
              uiState.errorMessage?.let { ErrorBanner(it) }

              WiredInputStatusStrip(
                wiredMicState = uiState.wiredMicState,
                processingStatus = uiState.processingStatus,
                inputPreference = uiState.inputPreference,
                isProbing = uiState.isProbing,
                onInputPreferenceChange = onInputPreferenceChange,
              )

              HeroStatusCard(
                snapshot = uiState.snapshot,
                hasPermission = uiState.hasMicPermission,
                isProbing = uiState.isProbing,
                snrThresholdDb = uiState.config.snrThresholdDb,
              )

              TelemetryReadoutRow(snapshot = uiState.snapshot)

              FrequencyGraphCard(
                graphMode = uiState.graphMode,
                onSelectGraphMode = onSelectGraphMode,
                frequencyHistory = uiState.frequencyHistory,
                spectrum = uiState.snapshot.spectrum,
                mainsFrequency = uiState.config.mainsFrequency,
                graphMaxHz = uiState.graphMaxHz,
                onToggleRange = onToggleGraphRange,
                isProbing = uiState.isProbing,
              )

              HarmonicsMatrixCard(
                harmonics = uiState.snapshot.harmonics,
                mainsFrequency = uiState.config.mainsFrequency,
                snrThresholdDb = uiState.config.snrThresholdDb,
              )

              CalibrationControlsCard(
                snapshot = uiState.snapshot,
                isProbing = uiState.isProbing,
                hasPermission = uiState.hasMicPermission,
                snrThresholdDb = uiState.config.snrThresholdDb,
                mainsFrequency = uiState.config.mainsFrequency,
                processingStatus = uiState.processingStatus,
                onCalibrateFloor = onCalibrateFloor,
                onResetFloor = onResetFloor,
                onSnrThresholdChange = onSnrThresholdChange,
                onMainsFrequencyChange = onMainsFrequencyChange,
              )

              Spacer(modifier = Modifier.height(12.dp))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun InstrumentTopBar(
  isProbing: Boolean,
  hasPermission: Boolean,
  processingStatus: AudioProcessingStatus,
  wiredMicState: WiredMicHardwareState,
  onToggleProbing: () -> Unit,
) {
  Surface(
    color = InstrumentBg.copy(alpha = 0.92f),
    border = BorderStroke(0.5.dp, InstrumentBorder),
  ) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Bolt,
            contentDescription = null,
            tint = AcPresentAmber,
            modifier = Modifier.size(22.dp),
          )
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
          )
        }
        Spacer(modifier = Modifier.height(2.dp))
        val activeSourceSummary =
          if (processingStatus.isWiredJackRouted || wiredMicState.isWired35mmConnected) {
            wiredMicState.wiredDeviceLabel ?: processingStatus.activeInputLabel
          } else {
            processingStatus.activeInputLabel
          }
        Text(
          text =
            "$activeSourceSummary • ${processingStatus.audioSourceLabel} • AEC/NS/AGC OFF",
          style = MaterialTheme.typography.labelSmall,
          color = if (processingStatus.isWiredJackRouted) ScopeCyan else NoAcTeal,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (hasPermission) {
        Button(
          onClick = onToggleProbing,
          modifier = Modifier.testTag("toggle_probe_button"),
          shape = RoundedCornerShape(12.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = if (isProbing) InstrumentSurfaceElevated else ScopeCyan,
              contentColor = if (isProbing) TextPrimary else InstrumentBg,
            ),
          border = if (isProbing) BorderStroke(1.dp, InstrumentBorder) else null,
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        ) {
          Icon(
            imageVector = if (isProbing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text =
              if (isProbing) stringResource(R.string.action_stop_probe)
              else stringResource(R.string.action_start_probe),
            style = MaterialTheme.typography.labelMedium,
          )
        }
      }
    }
  }
}

@Composable
private fun PermissionCard(
  onRequestMicPermission: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("permission_card"),
    shape = RoundedCornerShape(16.dp),
    color = InstrumentSurface,
    border = BorderStroke(1.dp, ScopeCyan.copy(alpha = 0.5f)),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Surface(
          shape = CircleShape,
          color = ScopeCyan.copy(alpha = 0.16f),
          modifier = Modifier.size(40.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.Mic,
              contentDescription = null,
              tint = ScopeCyan,
              modifier = Modifier.size(22.dp),
            )
          }
        }
        Text(
          text = stringResource(R.string.permission_rationale_title),
          style = MaterialTheme.typography.titleMedium,
          color = TextPrimary,
        )
      }

      Text(
        text = stringResource(R.string.permission_rationale_body),
        style = MaterialTheme.typography.bodyMedium,
        color = TextSecondary,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = onRequestMicPermission,
          modifier = Modifier.weight(1f).testTag("enable_mic_button"),
          shape = RoundedCornerShape(12.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = ScopeCyan,
              contentColor = InstrumentBg,
            ),
        ) {
          Text(
            text = stringResource(R.string.action_enable_mic),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
          )
        }
        OutlinedButton(
          onClick = onOpenSettings,
          modifier = Modifier.testTag("open_settings_button"),
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, InstrumentBorder),
        ) {
          Text(
            text = stringResource(R.string.action_open_settings),
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
          )
        }
      }
    }
  }
}

@Composable
private fun ErrorBanner(message: String) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("error_banner"),
    shape = RoundedCornerShape(12.dp),
    color = AcPresentHot.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, AcPresentHot.copy(alpha = 0.5f)),
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.MicOff,
        contentDescription = null,
        tint = AcPresentHot,
        modifier = Modifier.size(20.dp),
      )
      Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = TextPrimary,
      )
    }
  }
}

@Composable
private fun WiredInputStatusStrip(
  wiredMicState: WiredMicHardwareState,
  processingStatus: AudioProcessingStatus,
  inputPreference: InputSourcePreference,
  isProbing: Boolean,
  onInputPreferenceChange: (InputSourcePreference) -> Unit,
) {
  val wiredActive =
    inputPreference == InputSourcePreference.WIRED_35MM_PREFERRED &&
      (processingStatus.isWiredJackRouted || wiredMicState.isWired35mmConnected)
  val wiredMissing =
    inputPreference == InputSourcePreference.WIRED_35MM_PREFERRED && !wiredActive

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("wired_input_strip"),
    shape = RoundedCornerShape(14.dp),
    color =
      when {
        wiredActive -> ScopeCyan.copy(alpha = 0.10f)
        wiredMissing -> AcPresentSurface.copy(alpha = 0.7f)
        else -> InstrumentSurface
      },
    border =
      BorderStroke(
        1.dp,
        when {
          wiredActive -> ScopeCyan.copy(alpha = 0.55f)
          wiredMissing -> AcPresentBorder.copy(alpha = 0.75f)
          else -> InstrumentBorder
        },
      ),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector =
              if (wiredActive) Icons.Rounded.HeadsetMic else Icons.Rounded.Mic,
            contentDescription = null,
            tint =
              when {
                wiredActive -> ScopeCyan
                wiredMissing -> AcPresentAmber
                else -> TextSecondary
              },
            modifier = Modifier.size(18.dp),
          )
          Text(
            text =
              when {
                wiredActive ->
                  if (isProbing && !processingStatus.isWiredJackRouted)
                    "${wiredMicState.wiredDeviceLabel ?: "3.5mm Wired Mic"} (Routing)"
                  else wiredMicState.wiredDeviceLabel ?: stringResource(R.string.wired_mic_active)
                wiredMissing -> stringResource(R.string.wired_mic_missing)
                else -> stringResource(R.string.input_builtin)
              },
            style = MaterialTheme.typography.labelMedium,
            color =
              when {
                wiredActive -> ScopeCyan
                wiredMissing -> AcPresentAmber
                else -> TextPrimary
              },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("wired_input_status_text"),
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          InputSourceChip(
            label = stringResource(R.string.input_prefer_wired),
            selected = inputPreference == InputSourcePreference.WIRED_35MM_PREFERRED,
            onClick = { onInputPreferenceChange(InputSourcePreference.WIRED_35MM_PREFERRED) },
            testTag = "input_wired_chip",
          )
          InputSourceChip(
            label = stringResource(R.string.input_builtin),
            selected = inputPreference == InputSourcePreference.BUILTIN_MIC,
            onClick = { onInputPreferenceChange(InputSourcePreference.BUILTIN_MIC) },
            testTag = "input_builtin_chip",
          )
        }
      }

      if (wiredMissing) {
        Text(
          text = stringResource(R.string.wired_mic_hint),
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
        )
      }
    }
  }
}

@Composable
private fun InputSourceChip(
  label: String,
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
    color = if (selected) ScopeCyan.copy(alpha = 0.18f) else InstrumentSurfaceElevated,
    border =
      BorderStroke(
        1.dp,
        if (selected) ScopeCyan.copy(alpha = 0.7f) else InstrumentBorder,
      ),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = if (selected) ScopeCyan else TextSecondary,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
    )
  }
}

@Composable
private fun HeroStatusCard(
  snapshot: AcAnalysisSnapshot,
  hasPermission: Boolean,
  isProbing: Boolean,
  snrThresholdDb: Float,
) {
  val effectiveStatus =
    when {
      !hasPermission -> AcStatus.STANDBY
      !isProbing && snapshot.status != AcStatus.CALIBRATING -> AcStatus.STANDBY
      else -> snapshot.status
    }

  val containerColor by
    animateColorAsState(
      targetValue =
        when (effectiveStatus) {
          AcStatus.AC_PRESENT -> AcPresentSurface
          AcStatus.NO_AC_DETECTED -> NoAcSurface
          AcStatus.CALIBRATING -> Color(0xFF1E1930)
          AcStatus.STANDBY -> InstrumentSurface
        },
      animationSpec = spring(),
      label = "statusContainer",
    )

  val borderColor by
    animateColorAsState(
      targetValue =
        when (effectiveStatus) {
          AcStatus.AC_PRESENT -> AcPresentBorder
          AcStatus.NO_AC_DETECTED -> NoAcBorder
          AcStatus.CALIBRATING -> CalibratingViolet.copy(alpha = 0.6f)
          AcStatus.STANDBY -> InstrumentBorder
        },
      animationSpec = spring(),
      label = "statusBorder",
    )

  val accentColor =
    when (effectiveStatus) {
      AcStatus.AC_PRESENT -> AcPresentAmber
      AcStatus.NO_AC_DETECTED -> NoAcTeal
      AcStatus.CALIBRATING -> CalibratingViolet
      AcStatus.STANDBY -> TextMuted
    }

  val statusLabel =
    when {
      !hasPermission -> stringResource(R.string.status_permission_needed)
      effectiveStatus == AcStatus.AC_PRESENT -> stringResource(R.string.status_ac_present)
      effectiveStatus == AcStatus.NO_AC_DETECTED -> stringResource(R.string.status_no_ac)
      effectiveStatus == AcStatus.CALIBRATING -> stringResource(R.string.status_calibrating)
      else -> stringResource(R.string.status_standby)
    }

  val infiniteTransition = rememberInfiniteTransition(label = "acPulse")
  val pulseAlpha by
    infiniteTransition.animateFloat(
      initialValue = 0.25f,
      targetValue = 0.85f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "pulseAlpha",
    )

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("status_banner"),
    shape = RoundedCornerShape(18.dp),
    color = containerColor,
    border = BorderStroke(1.5.dp, borderColor),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(14.dp),
          modifier = Modifier.weight(1f),
        ) {
          Box(
            modifier = Modifier.size(52.dp),
            contentAlignment = Alignment.Center,
          ) {
            if (effectiveStatus == AcStatus.AC_PRESENT) {
              Box(
                modifier =
                  Modifier.size(52.dp)
                    .clip(CircleShape)
                    .background(AcPresentAmber.copy(alpha = pulseAlpha * 0.35f))
              )
            }
            Surface(
              modifier = Modifier.size(42.dp),
              shape = CircleShape,
              color = accentColor.copy(alpha = 0.18f),
              border = BorderStroke(1.5.dp, accentColor),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector =
                    when (effectiveStatus) {
                      AcStatus.AC_PRESENT -> Icons.Rounded.Bolt
                      AcStatus.NO_AC_DETECTED -> Icons.Rounded.CheckCircle
                      AcStatus.CALIBRATING -> Icons.Rounded.Tune
                      AcStatus.STANDBY -> Icons.Rounded.Mic
                    },
                  contentDescription = statusLabel,
                  tint = accentColor,
                  modifier = Modifier.size(24.dp),
                )
              }
            }
          }

          Column {
            Text(
              text = statusLabel,
              style = MaterialTheme.typography.displaySmall,
              color = if (effectiveStatus == AcStatus.STANDBY) TextSecondary else accentColor,
              modifier = Modifier.testTag("status_text"),
            )
            Spacer(modifier = Modifier.height(2.dp))
            val subtitle =
              when (effectiveStatus) {
                AcStatus.AC_PRESENT ->
                  String.format(
                    Locale.US,
                    "Mains SNR %+.1f dB (thresh %.0f dB)",
                    snapshot.mainsSnrDb,
                    snrThresholdDb,
                  )
                AcStatus.NO_AC_DETECTED ->
                  String.format(
                    Locale.US,
                    "Ambient suppressed • SNR %+.1f dB (< %.0f dB)",
                    snapshot.mainsSnrDb,
                    snrThresholdDb,
                  )
                AcStatus.CALIBRATING -> "Sampling room ambient baseline..."
                AcStatus.STANDBY ->
                  if (hasPermission) "Tap Start Probe to begin live FFT analysis"
                  else "Grant microphone permission to begin sensing"
              }
            Text(
              text = subtitle,
              style = MaterialTheme.typography.bodyMedium,
              color = TextSecondary,
            )
          }
        }
      }

      if (effectiveStatus == AcStatus.CALIBRATING) {
        Spacer(modifier = Modifier.height(12.dp))
        LinearProgressIndicator(
          progress = { snapshot.calibrationProgress },
          modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
          color = CalibratingViolet,
          trackColor = InstrumentSurfaceElevated,
        )
      }
    }
  }
}

@Composable
private fun TelemetryReadoutRow(snapshot: AcAnalysisSnapshot) {
  Row(
    modifier = Modifier.fillMaxWidth().testTag("telemetry_row"),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Dominant / Max Peak Frequency card
    Surface(
      modifier = Modifier.weight(1f).testTag("peak_frequency_card"),
      shape = RoundedCornerShape(16.dp),
      color = InstrumentSurface,
      border = BorderStroke(1.dp, InstrumentBorder),
    ) {
      Column(modifier = Modifier.padding(14.dp)) {
        Text(
          text = stringResource(R.string.label_peak_frequency),
          style = MaterialTheme.typography.labelSmall,
          color = TextMuted,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
          Text(
            text =
              if (snapshot.peakFrequencyHz > 0f)
                String.format(Locale.US, "%.1f", snapshot.peakFrequencyHz)
              else "--.-",
            style = MonoNumericLarge,
            color = if (snapshot.status == AcStatus.AC_PRESENT) AcPresentAmber else ScopeCyan,
            modifier = Modifier.testTag("peak_frequency_value"),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = "Hz",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 4.dp),
          )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text =
            if (snapshot.peakFrequencyHz > 0f)
              String.format(Locale.US, "Peak %.1f dBFS", snapshot.peakMagnitudeDb)
            else "Waiting for signal",
          style = MonoNumericSmall,
          color = TextSecondary,
        )
      }
    }

    // Signal Level & Noise Floor card
    Surface(
      modifier = Modifier.weight(1f).testTag("signal_level_card"),
      shape = RoundedCornerShape(16.dp),
      color = InstrumentSurface,
      border = BorderStroke(1.dp, InstrumentBorder),
    ) {
      Column(modifier = Modifier.padding(14.dp)) {
        Text(
          text = stringResource(R.string.label_signal_level),
          style = MaterialTheme.typography.labelSmall,
          color = TextMuted,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
          Text(
            text =
              if (snapshot.status != AcStatus.STANDBY)
                String.format(Locale.US, "%.1f", snapshot.signalLevelDbfs)
              else "--.-",
            style = MonoNumericLarge,
            color = TextPrimary,
            modifier = Modifier.testTag("signal_level_value"),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = "dBFS",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 4.dp),
          )
        }
        Spacer(modifier = Modifier.height(8.dp))
        SignalLevelBar(
          signalDbfs = snapshot.signalLevelDbfs,
          floorDbfs = snapshot.noiseFloorDbfs,
          isAcPresent = snapshot.status == AcStatus.AC_PRESENT,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text =
            if (snapshot.status != AcStatus.STANDBY)
              String.format(
                Locale.US,
                "Floor %.1f dB%s",
                snapshot.noiseFloorDbfs,
                if (snapshot.isBaselineCalibrated) " (Cal)" else "",
              )
            else "Floor: Auto",
          style = MonoNumericSmall,
          color = TextSecondary,
        )
      }
    }
  }
}

@Composable
private fun SignalLevelBar(
  signalDbfs: Float,
  floorDbfs: Float,
  isAcPresent: Boolean,
) {
  Canvas(
    modifier =
      Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
  ) {
    val minDb = -96f
    val maxDb = 0f
    val signalNorm = ((signalDbfs.coerceIn(minDb, maxDb) - minDb) / (maxDb - minDb))
    val floorNorm = ((floorDbfs.coerceIn(minDb, maxDb) - minDb) / (maxDb - minDb))

    drawRoundRect(
      color = InstrumentBg,
      topLeft = Offset.Zero,
      size = size,
      cornerRadius = CornerRadius(4.dp.toPx()),
    )

    drawRoundRect(
      color = if (isAcPresent) AcPresentAmber else ScopeCyan,
      topLeft = Offset.Zero,
      size = Size(width = size.width * signalNorm, height = size.height),
      cornerRadius = CornerRadius(4.dp.toPx()),
    )

    // Noise floor marker tick
    val tickX = (size.width * floorNorm).coerceIn(2f, size.width - 2f)
    drawLine(
      color = NoAcTeal,
      start = Offset(tickX, 0f),
      end = Offset(tickX, size.height),
      strokeWidth = 2.dp.toPx(),
    )
  }
}

@Composable
private fun HarmonicsMatrixCard(
  harmonics: List<HarmonicReading>,
  mainsFrequency: MainsFrequency,
  snrThresholdDb: Float,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("harmonics_card"),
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
        Text(
          text = stringResource(R.string.label_harmonics),
          style = MaterialTheme.typography.titleSmall,
          color = TextPrimary,
        )
        Text(
          text = "Fundamental ${mainsFrequency.label} + Overtones",
          style = MaterialTheme.typography.labelSmall,
          color = TextMuted,
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      val items =
        if (harmonics.isNotEmpty()) harmonics
        else (1..6).map { order ->
          HarmonicReading(
            order = order,
            nominalHz = mainsFrequency.hz * order,
            measuredHz = 0f,
            magnitudeDb = -96f,
            noiseFloorDb = -96f,
            snrDb = 0f,
            isDetected = false,
          )
        }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items.forEach { h ->
          val active = h.isDetected
          val barNorm = (h.snrDb.coerceIn(0f, 32f) / 32f)
          Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(10.dp),
            color = if (active) AcPresentSurface else InstrumentSurfaceElevated,
            border = BorderStroke(1.dp, if (active) AcPresentBorder else InstrumentBorder),
          ) {
            Column(
              modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Text(
                text = "${h.nominalHz.toInt()}",
                style = MonoNumericSmall,
                color = if (active) AcPresentAmber else TextSecondary,
              )
              Spacer(modifier = Modifier.height(6.dp))
              Box(
                modifier =
                  Modifier.width(8.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(InstrumentBg),
                contentAlignment = Alignment.BottomCenter,
              ) {
                Box(
                  modifier =
                    Modifier.fillMaxWidth()
                      .height((44f * barNorm).dp)
                      .clip(RoundedCornerShape(4.dp))
                      .background(if (active) AcPresentAmber else ScopeCyan.copy(alpha = 0.55f))
                )
              }
              Spacer(modifier = Modifier.height(6.dp))
              Text(
                text =
                  if (harmonics.isNotEmpty()) "${h.snrDb.toInt()}dB"
                  else "--",
                style = MaterialTheme.typography.labelSmall,
                color = if (h.snrDb >= snrThresholdDb) AcPresentAmber else TextMuted,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CalibrationControlsCard(
  snapshot: AcAnalysisSnapshot,
  isProbing: Boolean,
  hasPermission: Boolean,
  snrThresholdDb: Float,
  mainsFrequency: MainsFrequency,
  processingStatus: AudioProcessingStatus,
  onCalibrateFloor: () -> Unit,
  onResetFloor: () -> Unit,
  onSnrThresholdChange: (Float) -> Unit,
  onMainsFrequencyChange: (MainsFrequency) -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("calibration_card"),
    shape = RoundedCornerShape(16.dp),
    color = InstrumentSurface,
    border = BorderStroke(1.dp, InstrumentBorder),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "CALIBRATION & THRESHOLDS",
          style = MaterialTheme.typography.titleSmall,
          color = TextPrimary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          MainsFrequency.entries.forEach { freq ->
            val selected = mainsFrequency == freq
            Surface(
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .clip(RoundedCornerShape(8.dp))
                  .clickable { onMainsFrequencyChange(freq) }
                  .testTag("mains_${freq.hz.toInt()}_chip"),
              shape = RoundedCornerShape(8.dp),
              color = if (selected) ScopeCyan.copy(alpha = 0.18f) else InstrumentSurfaceElevated,
              border =
                BorderStroke(
                  1.dp,
                  if (selected) ScopeCyan.copy(alpha = 0.7f) else InstrumentBorder,
                ),
            ) {
              Text(
                text = freq.label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) ScopeCyan else TextSecondary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              )
            }
          }
        }
      }

      // SNR Threshold slider
      Column {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = stringResource(R.string.label_snr_threshold),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
          )
          Text(
            text = String.format(Locale.US, "%.0f dB", snrThresholdDb),
            style = MonoNumericMedium,
            color = ScopeCyan,
            modifier = Modifier.testTag("snr_threshold_value"),
          )
        }
        Slider(
          value = snrThresholdDb,
          onValueChange = onSnrThresholdChange,
          valueRange = 6f..24f,
          steps = 17,
          modifier = Modifier.fillMaxWidth().testTag("snr_threshold_slider"),
          colors =
            SliderDefaults.colors(
              thumbColor = ScopeCyan,
              activeTrackColor = ScopeCyan,
              inactiveTrackColor = InstrumentSurfaceElevated,
            ),
        )
      }

      // Noise-floor calibration action row
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Button(
          onClick = onCalibrateFloor,
          enabled = hasPermission && snapshot.status != AcStatus.CALIBRATING,
          modifier = Modifier.weight(1f).testTag("calibrate_button"),
          shape = RoundedCornerShape(12.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = InstrumentSurfaceElevated,
              contentColor = ScopeCyan,
              disabledContainerColor = InstrumentSurfaceElevated.copy(alpha = 0.5f),
            ),
          border = BorderStroke(1.dp, ScopeCyan.copy(alpha = 0.5f)),
        ) {
          Icon(
            imageVector = Icons.Rounded.Tune,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text =
              if (snapshot.status == AcStatus.CALIBRATING) "Sampling Ambient..."
              else stringResource(R.string.action_calibrate),
            style = MaterialTheme.typography.labelMedium,
          )
        }

        if (snapshot.isBaselineCalibrated) {
          IconButton(
            onClick = onResetFloor,
            modifier = Modifier.testTag("reset_floor_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = stringResource(R.string.action_reset_baseline),
              tint = NoAcTeal,
              modifier = Modifier.size(22.dp),
            )
          }
        }
      }

      // Audio DSP bypass status summary
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = InstrumentBg,
        border = BorderStroke(1.dp, InstrumentBorder),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Input: ${processingStatus.activeInputLabel} (${processingStatus.audioSourceLabel})",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text =
              buildString {
                append(if (processingStatus.aecDisabled) "AEC:OFF " else "AEC:ON ")
                append(if (processingStatus.nsDisabled) "NS:OFF " else "NS:ON ")
                append(if (processingStatus.agcDisabled) "AGC:OFF" else "AGC:ON")
              },
            style = MaterialTheme.typography.labelSmall,
            color = NoAcTeal,
          )
        }
      }

      if (isProbing && !snapshot.isBaselineCalibrated) {
        Text(
          text = "Tip: Hold away from AC outlets and tap Calibrate Floor to lock ambient room noise.",
          style = MaterialTheme.typography.bodyMedium,
          color = TextMuted,
        )
      }
    }
  }
}
