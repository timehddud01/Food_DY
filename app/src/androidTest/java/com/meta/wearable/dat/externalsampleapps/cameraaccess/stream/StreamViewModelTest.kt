package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import android.app.Application
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meta.wearable.dat.externalsampleapps.cameraaccess.wearables.WearablesViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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
    val viewModel =
        StreamViewModel(
            application = application,
            wearablesViewModel = wearablesViewModel,
            photoAnalyzer = PhotoAnalyzer { AnalysisResult("ok") },
        )
    val bitmap = Bitmap.createBitmap(10, 4, Bitmap.Config.ARGB_8888)

    viewModel.seedCapturedPhotoForTest(bitmap, CaptureTrigger.VOICE)
    viewModel.retryLastAnalysis()

    waitForAnalysis(viewModel)

    assertSame(bitmap, viewModel.uiState.value.capturedPhoto)
    assertEquals(CapturePipelineState.ANALYSIS_SUCCEEDED, viewModel.uiState.value.pipelineState)
    assertEquals("ok", viewModel.uiState.value.analysisSummary)
    assertEquals(CaptureTrigger.VOICE, viewModel.uiState.value.lastCaptureTrigger)
  }

  @Test
  fun audioPermissionDenied_disablesVoiceWithoutAffectingCapturePipeline() {
    val wearablesViewModel = WearablesViewModel(application)
    val viewModel = StreamViewModel(application = application, wearablesViewModel = wearablesViewModel)

    viewModel.onAudioPermissionResult(granted = false)

    assertEquals(VoiceRecognitionState.DISABLED, viewModel.uiState.value.voiceRecognitionState)
    assertEquals(CapturePipelineState.IDLE, viewModel.uiState.value.pipelineState)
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
