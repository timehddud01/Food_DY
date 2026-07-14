package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import com.meta.wearable.dat.camera.types.StreamState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CapturePipelineTest {

  @Test
  fun rejectsCaptureWhenStreamIsNotStreaming() {
    val state = StreamUiState(streamState = StreamState.STARTING)

    assertEquals(CaptureRequestBlock.STREAM_NOT_READY, CapturePipeline.requestBlockFor(state))
  }

  @Test
  fun rejectsCaptureWhenBusy() {
    val capturingState = StreamUiState(streamState = StreamState.STREAMING, isCapturing = true)
    val analyzingState = StreamUiState(streamState = StreamState.STREAMING, isAnalyzing = true)

    assertEquals(
        CaptureRequestBlock.CAPTURE_IN_PROGRESS,
        CapturePipeline.requestBlockFor(capturingState),
    )
    assertEquals(
        CaptureRequestBlock.ANALYSIS_IN_PROGRESS,
        CapturePipeline.requestBlockFor(analyzingState),
    )
  }

  @Test
  fun allowsCaptureWhenStreamingAndIdle() {
    val state = StreamUiState(streamState = StreamState.STREAMING)

    assertNull(CapturePipeline.requestBlockFor(state))
  }
}
