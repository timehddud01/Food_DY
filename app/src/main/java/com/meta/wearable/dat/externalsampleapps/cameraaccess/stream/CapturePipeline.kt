package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import android.graphics.Bitmap
import com.meta.wearable.dat.camera.types.StreamState

enum class CaptureRequestBlock {
  STREAM_NOT_READY,
  CAPTURE_IN_PROGRESS,
  ANALYSIS_IN_PROGRESS,
}

data class AnalysisResult(
    val summary: String,
    val foodName: String? = null,
    val recipe: String? = null,
    val requestId: String? = null,
    val correlationId: String? = null,
)

fun interface PhotoAnalyzer {
  suspend fun analyze(bitmap: Bitmap): AnalysisResult
}

class LocalPhotoAnalyzer : PhotoAnalyzer {
  override suspend fun analyze(bitmap: Bitmap): AnalysisResult {
    val orientation = if (bitmap.width >= bitmap.height) "landscape" else "portrait"
    return AnalysisResult(
        summary = "Local analysis ready: ${bitmap.width}x${bitmap.height} $orientation image.")
  }
}

object CapturePipeline {
  fun requestBlockFor(state: StreamUiState): CaptureRequestBlock? =
      when {
        state.streamState != StreamState.STREAMING -> CaptureRequestBlock.STREAM_NOT_READY
        state.isCapturing -> CaptureRequestBlock.CAPTURE_IN_PROGRESS
        state.isAnalyzing -> CaptureRequestBlock.ANALYSIS_IN_PROGRESS
        else -> null
      }
}
