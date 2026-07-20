/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

// StreamUiState - DAT Camera Streaming UI State
//
// This data class manages UI state for camera streaming operations using the DAT API.

package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import android.graphics.Bitmap
import com.meta.wearable.dat.camera.types.StreamState

enum class CaptureTrigger {
  BUTTON,
  VOICE,
}

enum class CapturePipelineState {
  IDLE,
  CAPTURING,
  ANALYZING,
  ANALYSIS_FAILED,
  ANALYSIS_SUCCEEDED,
}

enum class VoiceRecognitionState {
  IDLE,
  REQUESTING_PERMISSION,
  LISTENING,
  RESTARTING,
  DISABLED,
  ERROR,
}

data class StreamUiState(
    val streamState: StreamState = StreamState.STOPPED,
    val videoFrame: Bitmap? = null,
    val videoFrameCount: Int = 0,
    val capturedPhoto: Bitmap? = null,
    val isShareDialogVisible: Boolean = false,
    val isCapturing: Boolean = false,
    val isAnalyzing: Boolean = false,
    val lastCaptureTrigger: CaptureTrigger? = null,
    val pipelineState: CapturePipelineState = CapturePipelineState.IDLE,
    val analysisSummary: String? = null,
    val interactionPhase: InteractionPhase = InteractionPhase.IDLE,
    val voiceRecognitionState: VoiceRecognitionState = VoiceRecognitionState.IDLE,
    val voiceTranscript: String? = null,
    val voiceStatusMessage: String? = null,
    val shouldRequestAudioPermission: Boolean = false,
)
