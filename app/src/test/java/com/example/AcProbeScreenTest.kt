package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import com.example.dsp.AcAnalysisSnapshot
import com.example.dsp.AcStatus
import com.example.dsp.FrequencyPoint
import com.example.dsp.HarmonicReading
import com.example.ui.AcProbeScreen
import com.example.ui.AcProbeUiState
import com.example.ui.theme.ACProbeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AcProbeScreenTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun `displays permission prompt when mic permission is not granted`() {
    composeTestRule.setContent {
      ACProbeTheme {
        AcProbeScreen(
          uiState = AcProbeUiState(hasMicPermission = false),
          onRequestMicPermission = {},
          onOpenSettings = {},
          onToggleProbing = {},
          onCalibrateFloor = {},
          onResetFloor = {},
          onSnrThresholdChange = {},
          onMainsFrequencyChange = {},
          onSelectGraphMode = {},
          onToggleGraphRange = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("permission_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("enable_mic_button").assertIsDisplayed()
  }

  @Test
  fun `displays AC PRESENT status and live peak frequency when mains hum detected`() {
    val snapshot =
      AcAnalysisSnapshot(
        status = AcStatus.AC_PRESENT,
        peakFrequencyHz = 50.0f,
        peakMagnitudeDb = -32.4f,
        signalLevelDbfs = -38.1f,
        noiseFloorDbfs = -68.5f,
        mainsSnrDb = 22.4f,
        harmonics =
          listOf(
            HarmonicReading(1, 50f, 50.0f, -32.4f, -65.0f, 32.6f, true),
            HarmonicReading(2, 100f, 100.0f, -44.0f, -68.0f, 24.0f, true),
          ),
      )

    composeTestRule.setContent {
      ACProbeTheme {
        AcProbeScreen(
          uiState =
            AcProbeUiState(
              hasMicPermission = true,
              isProbing = true,
              snapshot = snapshot,
              frequencyHistory =
                listOf(
                  FrequencyPoint(1000L, 49.9f, 20f, true),
                  FrequencyPoint(1050L, 50.0f, 22.4f, true),
                ),
            ),
          onRequestMicPermission = {},
          onOpenSettings = {},
          onToggleProbing = {},
          onCalibrateFloor = {},
          onResetFloor = {},
          onSnrThresholdChange = {},
          onMainsFrequencyChange = {},
          onSelectGraphMode = {},
          onToggleGraphRange = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("status_text").assertTextContains("AC PRESENT")
    composeTestRule.onNodeWithTag("peak_frequency_value").assertTextContains("50.0")
    composeTestRule
      .onNodeWithTag("frequency_graph_card")
      .performScrollTo()
      .assertIsDisplayed()
  }

  @Test
  fun `displays NO AC DETECTED status in ambient noise`() {
    val snapshot =
      AcAnalysisSnapshot(
        status = AcStatus.NO_AC_DETECTED,
        peakFrequencyHz = 312.4f,
        peakMagnitudeDb = -74.0f,
        signalLevelDbfs = -66.2f,
        noiseFloorDbfs = -67.0f,
        mainsSnrDb = 2.1f,
      )

    composeTestRule.setContent {
      ACProbeTheme {
        AcProbeScreen(
          uiState =
            AcProbeUiState(
              hasMicPermission = true,
              isProbing = true,
              snapshot = snapshot,
            ),
          onRequestMicPermission = {},
          onOpenSettings = {},
          onToggleProbing = {},
          onCalibrateFloor = {},
          onResetFloor = {},
          onSnrThresholdChange = {},
          onMainsFrequencyChange = {},
          onSelectGraphMode = {},
          onToggleGraphRange = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("status_text").assertTextContains("NO AC DETECTED")
    composeTestRule.onNodeWithTag("wired_input_status_text").assertTextContains("3.5mm Earphone Mic Not Connected")
  }

  @Test
  fun `displays 3_5mm wired mic active when wired headset mic is connected`() {
    composeTestRule.setContent {
      ACProbeTheme {
        AcProbeScreen(
          uiState =
            AcProbeUiState(
              hasMicPermission = true,
              isProbing = true,
              wiredMicState =
                com.example.audio.WiredMicHardwareState(
                  isWired35mmConnected = true,
                  wiredDeviceLabel = "3.5mm Wired Headset Mic",
                  wiredDeviceId = 12,
                ),
              processingStatus =
                com.example.audio.AudioProcessingStatus(
                  activeInputLabel = "3.5mm Wired Headset Mic",
                  isWiredJackRouted = true,
                ),
            ),
          onRequestMicPermission = {},
          onOpenSettings = {},
          onToggleProbing = {},
          onCalibrateFloor = {},
          onResetFloor = {},
          onSnrThresholdChange = {},
          onMainsFrequencyChange = {},
          onSelectGraphMode = {},
          onToggleGraphRange = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("wired_input_status_text").assertTextContains("3.5mm Wired Headset Mic")
  }
}
