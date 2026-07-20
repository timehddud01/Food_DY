package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.core.session.DeviceSessionState

enum class InteractionPhase {
  IDLE,
  SPEAKING,
}

enum class VoiceOrchestrationAction {
  NONE,
  SUSPEND_STT_AND_SPEAK,
  RESUME_STT,
}

class VoiceOrchestrationStateMachine {
  var interactionPhase: InteractionPhase = InteractionPhase.IDLE
    private set

  fun onAnalysisSucceeded(): VoiceOrchestrationAction {
    interactionPhase = InteractionPhase.SPEAKING
    return VoiceOrchestrationAction.SUSPEND_STT_AND_SPEAK
  }

  fun onSpeechPlaybackEnded(
      streamState: StreamState,
      sessionState: DeviceSessionState?,
      hasAudioPermission: Boolean,
  ): VoiceOrchestrationAction {
    interactionPhase = InteractionPhase.IDLE
    return if (
        streamState == StreamState.STREAMING &&
            sessionState == DeviceSessionState.STARTED &&
            hasAudioPermission
    ) {
      VoiceOrchestrationAction.RESUME_STT
    } else {
      VoiceOrchestrationAction.NONE
    }
  }

  fun shouldIgnoreVoiceCommand(): Boolean = interactionPhase == InteractionPhase.SPEAKING

  fun reset() {
    interactionPhase = InteractionPhase.IDLE
  }
}
