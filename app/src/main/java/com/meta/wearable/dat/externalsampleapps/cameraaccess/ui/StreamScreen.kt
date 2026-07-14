/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

// StreamScreen - DAT Camera Streaming UI
//
// This composable demonstrates the main streaming UI for DAT camera functionality. It shows how to
// display live video from wearable devices and handle photo capture.

package com.meta.wearable.dat.externalsampleapps.cameraaccess.ui

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.externalsampleapps.cameraaccess.R
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.CapturePipelineState
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.CaptureTrigger
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.StreamViewModel
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.VoiceRecognitionState
import com.meta.wearable.dat.externalsampleapps.cameraaccess.wearables.WearablesViewModel

@Composable
fun StreamScreen(
    wearablesViewModel: WearablesViewModel,
    modifier: Modifier = Modifier,
    streamViewModel: StreamViewModel =
        viewModel(
            factory =
                StreamViewModel.Factory(
                    application = (LocalActivity.current as ComponentActivity).application,
                    wearablesViewModel = wearablesViewModel,
                ),
        ),
) {
  val streamUiState by streamViewModel.uiState.collectAsStateWithLifecycle()
  val audioPermissionLauncher =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        streamViewModel.onAudioPermissionResult(granted)
      }
  val statusText =
      when (streamUiState.pipelineState) {
        CapturePipelineState.IDLE -> null
        CapturePipelineState.CAPTURING -> stringResource(R.string.capture_status_capturing)
        CapturePipelineState.ANALYZING -> stringResource(R.string.capture_status_analyzing)
        CapturePipelineState.ANALYSIS_FAILED ->
            stringResource(R.string.capture_status_analysis_failed)
        CapturePipelineState.ANALYSIS_SUCCEEDED ->
            streamUiState.analysisSummary ?: stringResource(R.string.capture_status_analysis_succeeded)
      }

  LaunchedEffect(Unit) { streamViewModel.startStream() }
  LaunchedEffect(streamUiState.shouldRequestAudioPermission) {
    if (streamUiState.shouldRequestAudioPermission) {
      streamViewModel.onAudioPermissionRequestConsumed()
      audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
  }

  Box(modifier = modifier.fillMaxSize()) {
    streamUiState.videoFrame?.let { videoFrame ->
      key(streamUiState.videoFrameCount) {
        Image(
            bitmap = videoFrame.asImageBitmap(),
            contentDescription = stringResource(R.string.live_stream),
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
      }
    }
    if (streamUiState.streamState == StreamState.STARTING) {
      CircularProgressIndicator(
          modifier = Modifier.align(Alignment.Center),
      )
    }

    statusText?.let { message ->
      Surface(
          modifier =
              Modifier.align(Alignment.TopCenter).padding(horizontal = 24.dp, vertical = 24.dp),
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
          shape = MaterialTheme.shapes.medium,
      ) {
        Text(
            text = message,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
      }
    }

    Box(modifier = Modifier.fillMaxSize().padding(all = 24.dp)) {
      Column(
          modifier =
              Modifier.align(Alignment.BottomCenter)
                  .navigationBarsPadding()
                  .fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (
            streamUiState.voiceRecognitionState != VoiceRecognitionState.IDLE &&
                (streamUiState.voiceStatusMessage != null || streamUiState.voiceTranscript != null)
        ) {
          Surface(
              modifier = Modifier.fillMaxWidth(),
              color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
              shape = MaterialTheme.shapes.medium,
          ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
              streamUiState.voiceStatusMessage?.let { voiceStatus ->
                Text(
                    text = voiceStatus,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
              }
              streamUiState.voiceTranscript?.let { transcript ->
                Text(
                    text = transcript,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        if (
            streamUiState.pipelineState == CapturePipelineState.ANALYSIS_FAILED &&
                streamUiState.capturedPhoto != null
        ) {
          SwitchButton(
              label = stringResource(R.string.retry_analysis_button_title),
              onClick = { streamViewModel.retryLastAnalysis() },
              modifier = Modifier.fillMaxWidth(),
          )
        }

        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          SwitchButton(
              label = stringResource(R.string.stop_stream_button_title),
              onClick = {
                streamViewModel.stopStream()
                wearablesViewModel.navigateToDeviceSelection()
              },
              isDestructive = true,
              modifier = Modifier.weight(1f),
          )

          CaptureButton(
              onClick = { streamViewModel.requestCapture(CaptureTrigger.BUTTON) },
              enabled =
                  streamUiState.streamState == StreamState.STREAMING &&
                      !streamUiState.isCapturing &&
                      !streamUiState.isAnalyzing,
          )
        }
      }
    }
  }

  streamUiState.capturedPhoto?.let { photo ->
    if (streamUiState.isShareDialogVisible) {
      SharePhotoDialog(
          photo = photo,
          onDismiss = { streamViewModel.hideShareDialog() },
          onShare = { bitmap ->
            streamViewModel.sharePhoto(bitmap)
            streamViewModel.hideShareDialog()
          },
      )
    }
  }
}
