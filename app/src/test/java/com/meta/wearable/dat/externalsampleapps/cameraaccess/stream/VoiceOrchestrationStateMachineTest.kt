package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.core.session.DeviceSessionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceOrchestrationStateMachineTest {

  @Test
  fun analysisSuccess_entersSpeakingAndSuspendsStt() {
    val stateMachine = VoiceOrchestrationStateMachine()

    val action = stateMachine.onAnalysisSucceeded()

    assertEquals(VoiceOrchestrationAction.SUSPEND_STT_AND_SPEAK, action)
    assertEquals(InteractionPhase.SPEAKING, stateMachine.interactionPhase)
    assertTrue(stateMachine.shouldIgnoreVoiceCommand())
  }

  @Test
  fun speechPlaybackEnded_resumesOnlyWhenStreamingSessionStartedAndPermitted() {
    val stateMachine = VoiceOrchestrationStateMachine()
    stateMachine.onAnalysisSucceeded()

    val action =
        stateMachine.onSpeechPlaybackEnded(
            streamState = StreamState.STREAMING,
            sessionState = DeviceSessionState.STARTED,
            hasAudioPermission = true,
        )

    assertEquals(VoiceOrchestrationAction.RESUME_STT, action)
    assertEquals(InteractionPhase.IDLE, stateMachine.interactionPhase)
    assertFalse(stateMachine.shouldIgnoreVoiceCommand())
  }

  @Test
  fun speechPlaybackEnded_doesNotResumeWhenStreamStopped() {
    val stateMachine = VoiceOrchestrationStateMachine()
    stateMachine.onAnalysisSucceeded()

    val action =
        stateMachine.onSpeechPlaybackEnded(
            streamState = StreamState.STOPPED,
            sessionState = DeviceSessionState.STARTED,
            hasAudioPermission = true,
        )

    assertEquals(VoiceOrchestrationAction.NONE, action)
    assertEquals(InteractionPhase.IDLE, stateMachine.interactionPhase)
  }

  @Test
  fun speechPlaybackEnded_doesNotResumeWithoutPermission() {
    val stateMachine = VoiceOrchestrationStateMachine()
    stateMachine.onAnalysisSucceeded()

    val action =
        stateMachine.onSpeechPlaybackEnded(
            streamState = StreamState.STREAMING,
            sessionState = DeviceSessionState.STARTED,
            hasAudioPermission = false,
        )

    assertEquals(VoiceOrchestrationAction.NONE, action)
    assertEquals(InteractionPhase.IDLE, stateMachine.interactionPhase)
  }
}
