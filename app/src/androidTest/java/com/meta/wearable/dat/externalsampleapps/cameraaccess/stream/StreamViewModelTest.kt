package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import android.app.Application
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.externalsampleapps.cameraaccess.wearables.WearablesViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StreamViewModelTest {

  private val application =
      InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application

  @Test
  fun retryLastAnalysis_keepsCaptureAndSurfacesFailureSeparately() {
    val wearablesViewModel = WearablesViewModel(application)
    val viewModel =
        StreamViewModel(
            application = application,
            wearablesViewModel = wearablesViewModel,
            photoAnalyzer = PhotoAnalyzer { throw IllegalStateException("analysis boom") },
        )
    val bitmap = Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888)

    viewModel.seedCapturedPhotoForTest(bitmap)
    viewModel.retryLastAnalysis()

    waitForAnalysis(viewModel)

    assertSame(bitmap, viewModel.uiState.value.capturedPhoto)
    assertEquals(CapturePipelineState.ANALYSIS_FAILED, viewModel.uiState.value.pipelineState)
    assertEquals(false, viewModel.uiState.value.isCapturing)
    assertEquals(false, viewModel.uiState.value.isAnalyzing)
  }

  @Test
  fun retryLastAnalysis_updatesSuccessStateWithoutRecapture() {
    val wearablesViewModel = WearablesViewModel(application)
    val fakeSpeechOutput = FakeSpeechOutputController()
    val viewModel =
        StreamViewModel(
            application = application,
            wearablesViewModel = wearablesViewModel,
            photoAnalyzer = PhotoAnalyzer { AnalysisResult("ok") },
            speechOutputControllerFactory = { _, listener ->
              fakeSpeechOutput.listener = listener
              fakeSpeechOutput
            },
            audioPermissionChecker = { true },
        )
    val bitmap = Bitmap.createBitmap(10, 4, Bitmap.Config.ARGB_8888)
    viewModel.seedVoiceEnvironmentForTest(
        streamState = StreamState.STREAMING,
        sessionState = DeviceSessionState.STARTED,
    )

    viewModel.seedCapturedPhotoForTest(bitmap, CaptureTrigger.VOICE)
    viewModel.retryLastAnalysis()

    waitForAnalysis(viewModel)

    assertSame(bitmap, viewModel.uiState.value.capturedPhoto)
    assertEquals(CapturePipelineState.ANALYSIS_SUCCEEDED, viewModel.uiState.value.pipelineState)
    assertEquals("ok", viewModel.uiState.value.analysisSummary)
    assertEquals(CaptureTrigger.VOICE, viewModel.uiState.value.lastCaptureTrigger)
    assertEquals(InteractionPhase.SPEAKING, viewModel.uiState.value.interactionPhase)
    assertEquals(1, fakeSpeechOutput.speakCalls.size)
  }

  @Test
  fun audioPermissionDenied_disablesVoiceWithoutAffectingCapturePipeline() {
    val wearablesViewModel = WearablesViewModel(application)
    val viewModel = StreamViewModel(application = application, wearablesViewModel = wearablesViewModel)

    viewModel.onAudioPermissionResult(granted = false)

    assertEquals(VoiceRecognitionState.DISABLED, viewModel.uiState.value.voiceRecognitionState)
    assertEquals(CapturePipelineState.IDLE, viewModel.uiState.value.pipelineState)
  }

  @Test
  fun speaking_finalVoiceCommandIsIgnored() {
    val wearablesViewModel = WearablesViewModel(application)
    val fakeSpeechOutput = FakeSpeechOutputController()
    val viewModel =
        StreamViewModel(
            application = application,
            wearablesViewModel = wearablesViewModel,
            photoAnalyzer = PhotoAnalyzer { AnalysisResult("soup") },
            speechOutputControllerFactory = { _, listener ->
              fakeSpeechOutput.listener = listener
              fakeSpeechOutput
            },
            audioPermissionChecker = { true },
        )
    val bitmap = Bitmap.createBitmap(6, 6, Bitmap.Config.ARGB_8888)
    viewModel.seedVoiceEnvironmentForTest(
        streamState = StreamState.STREAMING,
        sessionState = DeviceSessionState.STARTED,
    )

    viewModel.seedCapturedPhotoForTest(bitmap)
    viewModel.retryLastAnalysis()
    waitForAnalysis(viewModel)
    viewModel.handleVoiceFinalResult(sessionId = 9L, transcript = "사진 찍어줘")

    assertEquals(InteractionPhase.SPEAKING, viewModel.uiState.value.interactionPhase)
    assertFalse(viewModel.uiState.value.isCapturing)
    assertEquals(CapturePipelineState.ANALYSIS_SUCCEEDED, viewModel.uiState.value.pipelineState)
  }

  @Test
  fun ttsCompletion_resumesVoiceOnlyWhenStreamStillReady() {
    val wearablesViewModel = WearablesViewModel(application)
    val fakeSpeechOutput = FakeSpeechOutputController()
    val viewModel =
        StreamViewModel(
            application = application,
            wearablesViewModel = wearablesViewModel,
            photoAnalyzer = PhotoAnalyzer { AnalysisResult("ramen") },
            speechOutputControllerFactory = { _, listener ->
              fakeSpeechOutput.listener = listener
              fakeSpeechOutput
            },
            audioPermissionChecker = { true },
        )
    val bitmap = Bitmap.createBitmap(7, 7, Bitmap.Config.ARGB_8888)
    viewModel.seedVoiceEnvironmentForTest(
        streamState = StreamState.STREAMING,
        sessionState = DeviceSessionState.STARTED,
    )

    viewModel.seedCapturedPhotoForTest(bitmap)
    viewModel.retryLastAnalysis()
    waitForAnalysis(viewModel)

    fakeSpeechOutput.listener?.onCompleted("utt-1")

    assertEquals(InteractionPhase.IDLE, viewModel.uiState.value.interactionPhase)
    assertTrue(
        viewModel.uiState.value.voiceRecognitionState == VoiceRecognitionState.IDLE ||
            viewModel.uiState.value.voiceRecognitionState == VoiceRecognitionState.LISTENING)
  }

  @Test
  fun ttsCompletion_doesNotResumeVoiceWhenStreamStopped() {
    val wearablesViewModel = WearablesViewModel(application)
    val fakeSpeechOutput = FakeSpeechOutputController()
    val viewModel =
        StreamViewModel(
            application = application,
            wearablesViewModel = wearablesViewModel,
            photoAnalyzer = PhotoAnalyzer { AnalysisResult("rice") },
            speechOutputControllerFactory = { _, listener ->
              fakeSpeechOutput.listener = listener
              fakeSpeechOutput
            },
            audioPermissionChecker = { true },
        )
    val bitmap = Bitmap.createBitmap(5, 5, Bitmap.Config.ARGB_8888)
    viewModel.seedVoiceEnvironmentForTest(
        streamState = StreamState.STREAMING,
        sessionState = DeviceSessionState.STARTED,
    )

    viewModel.seedCapturedPhotoForTest(bitmap)
    viewModel.retryLastAnalysis()
    waitForAnalysis(viewModel)
    viewModel.seedVoiceEnvironmentForTest(
        streamState = StreamState.STOPPED,
        sessionState = DeviceSessionState.STOPPED,
    )

    fakeSpeechOutput.listener?.onCompleted("utt-2")

    assertEquals(InteractionPhase.IDLE, viewModel.uiState.value.interactionPhase)
    assertEquals(VoiceRecognitionState.IDLE, viewModel.uiState.value.voiceRecognitionState)
  }

  private class FakeSpeechOutputController : SpeechOutputController {
    var listener: TextToSpeechController.Listener? = null
    val speakCalls = mutableListOf<String>()

    override fun speak(text: String) {
      speakCalls += text
      listener?.onStarted("fake-${speakCalls.size}")
    }

    override fun stop() = Unit

    override fun shutdown() = Unit
  }

  private fun waitForAnalysis(viewModel: StreamViewModel) {
    repeat(50) {
      if (!viewModel.uiState.value.isAnalyzing) {
        return
      }
      Thread.sleep(20)
    }
    throw AssertionError("analysis did not finish in time")
  }
}
