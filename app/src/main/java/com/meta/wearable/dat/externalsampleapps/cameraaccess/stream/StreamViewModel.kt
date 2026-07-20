/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import android.annotation.SuppressLint
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.meta.wearable.dat.camera.Stream
import com.meta.wearable.dat.camera.addStream
import com.meta.wearable.dat.camera.types.PhotoData
import com.meta.wearable.dat.camera.types.StreamConfiguration
import com.meta.wearable.dat.camera.types.StreamError
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.camera.types.VideoFrame
import com.meta.wearable.dat.camera.types.VideoQuality
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.DeviceSelector
import com.meta.wearable.dat.core.session.DeviceSession
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.DeviceSessionError
import com.meta.wearable.dat.externalsampleapps.cameraaccess.BuildConfig
import com.meta.wearable.dat.externalsampleapps.cameraaccess.R
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.analysis.AnalysisApi
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.analysis.AnalysisException
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.analysis.AnalysisFailureCategory
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.analysis.FoodAnalysisRepository
import com.meta.wearable.dat.externalsampleapps.cameraaccess.wearables.WearablesViewModel
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private typealias SpeechOutputControllerFactory =
    (Application, TextToSpeechController.Listener) -> SpeechOutputController
private typealias AudioPermissionChecker = (Application) -> Boolean

@SuppressLint("AutoCloseableUse")
class StreamViewModel(
    application: Application,
    private val wearablesViewModel: WearablesViewModel,
    private val photoAnalyzer: PhotoAnalyzer = LocalPhotoAnalyzer(),
    private val speechOutputControllerFactory: SpeechOutputControllerFactory =
        { app, listener -> TextToSpeechController(app, listener) },
    private val audioPermissionChecker: AudioPermissionChecker =
        { app ->
          ContextCompat.checkSelfPermission(
              app,
              android.Manifest.permission.RECORD_AUDIO,
          ) == PackageManager.PERMISSION_GRANTED
        },
) : AndroidViewModel(application) {

  companion object {
    private const val TAG = "CameraAccess:StreamViewModel"
    private const val CAPTURE_TAG = "FoodCapture"
    private const val ANALYSIS_TAG = "FoodAnalysis"
    private const val VOICE_TAG = "FoodVoice"
    private val INITIAL_STATE = StreamUiState()
    private val SESSION_TERMINAL_STATES = setOf(StreamState.STOPPED, StreamState.CLOSED)
  }

  private val deviceSelector: DeviceSelector = wearablesViewModel.deviceSelector
  private var session: DeviceSession? = null

  private val _uiState = MutableStateFlow(INITIAL_STATE)
  val uiState: StateFlow<StreamUiState> = _uiState.asStateFlow()

  private var videoJob: Job? = null
  private var stateJob: Job? = null
  private var errorJob: Job? = null
  private var sessionErrorJob: Job? = null
  private var sessionStateJob: Job? = null
  private var captureJob: Job? = null
  private var analysisJob: Job? = null
  private var stream: Stream? = null
  private var speechRecognizerController: SpeechRecognizerController? = null
  private var speechOutputController: SpeechOutputController? = null
  private var previousDeviceSessionState: DeviceSessionState? = null
  private var presentationQueue: PresentationQueue? = null
  private var lastHandledVoiceCommandKey: String? = null
  private var latestAnalysisRequestToken: Long = 0L
  private val voiceOrchestrationStateMachine = VoiceOrchestrationStateMachine()

  fun startStream() {
    videoJob?.cancel()
    stateJob?.cancel()
    errorJob?.cancel()
    sessionErrorJob?.cancel()
    sessionStateJob?.cancel()
    captureJob?.cancel()
    analysisJob?.cancel()
    presentationQueue?.stop()
    presentationQueue = null
    previousDeviceSessionState = null
    stopVoiceRecognition(destroy = true)
    stopSpeechOutput(shutdown = true)
    voiceOrchestrationStateMachine.reset()
    syncInteractionPhase()
    lastHandledVoiceCommandKey = null

    val queue =
        PresentationQueue(
            bufferDelayMs = 100L,
            maxQueueSize = 15,
            onFrameReady = { frame ->
              viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                _uiState.update {
                  it.copy(videoFrame = frame.bitmap, videoFrameCount = it.videoFrameCount + 1)
                }
              }
            },
        )
    presentationQueue = queue
    queue.start()

    if (session == null) {
      previousDeviceSessionState = null
      Wearables.createSession(deviceSelector)
          .onSuccess { createdSession ->
            session = createdSession
            sessionErrorJob = viewModelScope.launch {
              createdSession.errors.collect { error -> handleSessionError(error) }
            }
            session?.start()
          }
          .onFailure { error, _ ->
            Log.e(TAG, "Failed to create session: ${error.description}")
            handleSessionError(error)
          }
      if (session == null) return
    }
    startStreamInternal()
  }

  private fun startStreamInternal() {
    Log.d(TAG, "startStreamInternal() - collecting session state")
    sessionStateJob = viewModelScope.launch {
      session?.state?.collect { currentState ->
        val prevState = previousDeviceSessionState
        previousDeviceSessionState = currentState

        if (currentState == DeviceSessionState.STARTED) {
          wearablesViewModel.setDatAppUpdateRequired(false)
          if (prevState == DeviceSessionState.PAUSED && stream != null) {
            Log.d(TAG, "Session resumed from PAUSED and stream stays alive")
            return@collect
          }

          videoJob?.cancel()
          stateJob?.cancel()
          errorJob?.cancel()
          stream?.stop()
          stream = null
          session
              ?.addStream(StreamConfiguration(videoQuality = VideoQuality.MEDIUM, frameRate = 24))
              ?.onSuccess { addedStream ->
                stream = addedStream
                videoJob = viewModelScope.launch {
                  Log.d(TAG, "Collecting video frames from stream")
                  stream?.videoStream?.collect { handleVideoFrame(it) }
                  Log.d(TAG, "Video stream collection ended")
                }
                stateJob = viewModelScope.launch {
                  stream?.state?.collect { streamState ->
                    val prevStreamState = _uiState.value.streamState
                    Log.d(TAG, "Stream state changed: $prevStreamState -> $streamState")
                    _uiState.update { it.copy(streamState = streamState) }

                    val wasActive = prevStreamState !in SESSION_TERMINAL_STATES
                    val isTerminated = streamState in SESSION_TERMINAL_STATES
                    if (streamState == StreamState.STREAMING) {
                      handleStreamingReady()
                    } else if (streamState != StreamState.STARTING) {
                      stopVoiceRecognition()
                      stopSpeechOutput()
                      voiceOrchestrationStateMachine.reset()
                      syncInteractionPhase()
                    }
                    if (wasActive && isTerminated) {
                      cancelActiveOperations()
                      Log.d(TAG, "Terminal state reached, navigating back")
                      stopStream()
                      wearablesViewModel.navigateToDeviceSelection()
                    }
                  }
                }
                errorJob = viewModelScope.launch {
                  stream?.errorStream?.collect { error ->
                    Log.d(TAG, "Stream error received: $error (description: ${error.description})")
                    if (error == StreamError.STREAM_ERROR) {
                      Log.d(TAG, "Non-critical error, stream continues")
                      return@collect
                    }
                    stopStream()
                    wearablesViewModel.navigateToDeviceSelection()
                    wearablesViewModel.setRecentError(
                        error.getLocalizedDescription(getApplication()))
                  }
                }
                addedStream.start().onFailure { error, _ ->
                  Log.e(TAG, "Failed to start stream: ${error.description}")
                  wearablesViewModel.setRecentError(error.getLocalizedDescription(getApplication()))
                }
              }
              ?.onFailure { error, _ ->
                Log.e(TAG, "Failed to add stream to session: ${error.description}")
              }
        } else if (currentState == DeviceSessionState.PAUSED) {
          Log.d(TAG, "Session paused and stream stays alive")
          stopVoiceRecognition()
          stopSpeechOutput()
          voiceOrchestrationStateMachine.reset()
          syncInteractionPhase()
        } else if (currentState == DeviceSessionState.STOPPED) {
          cancelActiveOperations()
          stopVoiceRecognition(destroy = true)
          stopSpeechOutput(shutdown = true)
          voiceOrchestrationStateMachine.reset()
          syncInteractionPhase()
        }
      }
    }
  }

  fun stopStream() {
    stopVoiceRecognition(destroy = true)
    stopSpeechOutput(shutdown = true)
    cancelActiveOperations()
    videoJob?.cancel()
    videoJob = null
    stateJob?.cancel()
    stateJob = null
    errorJob?.cancel()
    errorJob = null
    sessionErrorJob?.cancel()
    sessionErrorJob = null
    sessionStateJob?.cancel()
    sessionStateJob = null
    presentationQueue?.stop()
    presentationQueue = null
    voiceOrchestrationStateMachine.reset()
    syncInteractionPhase()
    _uiState.update { INITIAL_STATE }
    stream?.stop()
    stream = null
    session?.stop()
    session = null
  }

  fun requestCapture(trigger: CaptureTrigger = CaptureTrigger.BUTTON) {
    val currentState = uiState.value
    when (CapturePipeline.requestBlockFor(currentState)) {
      CaptureRequestBlock.STREAM_NOT_READY -> {
        Log.w(CAPTURE_TAG, "capture_rejected trigger=$trigger state=${currentState.streamState}")
        wearablesViewModel.setRecentError(getApplication<Application>().getString(R.string.capture_requires_streaming))
        return
      }
      CaptureRequestBlock.CAPTURE_IN_PROGRESS,
      CaptureRequestBlock.ANALYSIS_IN_PROGRESS -> {
        Log.d(CAPTURE_TAG, "capture_ignored trigger=$trigger reason=busy")
        return
      }
      null -> Unit
    }

    val activeStream = stream ?: run {
      Log.w(CAPTURE_TAG, "capture_rejected trigger=$trigger reason=no_stream")
      wearablesViewModel.setRecentError(getApplication<Application>().getString(R.string.capture_requires_streaming))
      return
    }

    Log.d(CAPTURE_TAG, "capture_requested trigger=$trigger")
    _uiState.update {
      it.copy(
          isCapturing = true,
          isAnalyzing = false,
          lastCaptureTrigger = trigger,
          pipelineState = CapturePipelineState.CAPTURING,
          analysisSummary = null,
      )
    }

    captureJob?.cancel()
    captureJob = viewModelScope.launch {
      activeStream
          .capturePhoto()
          .onSuccess { photoData ->
            val capturedPhoto = decodePhoto(photoData)
            Log.d(CAPTURE_TAG, "capture_success trigger=$trigger")
            _uiState.update {
              it.copy(
                  capturedPhoto = capturedPhoto,
                  isCapturing = false,
                  isShareDialogVisible = true,
                  pipelineState = CapturePipelineState.ANALYZING,
              )
            }
            startAnalysis(capturedPhoto)
          }
          .onFailure { error, _ ->
            Log.e(CAPTURE_TAG, "capture_failed trigger=$trigger error=${error.description}")
            _uiState.update {
              it.copy(
                  isCapturing = false,
                  isAnalyzing = false,
                  pipelineState = CapturePipelineState.IDLE,
              )
            }
            wearablesViewModel.setRecentError(getApplication<Application>().getString(R.string.capture_failed_message))
          }
    }
  }

  fun retryLastAnalysis() {
    val capturedPhoto = uiState.value.capturedPhoto ?: return
    if (uiState.value.isCapturing || uiState.value.isAnalyzing) {
      return
    }
    Log.d(ANALYSIS_TAG, "analysis_retried trigger=${uiState.value.lastCaptureTrigger}")
    startAnalysis(capturedPhoto)
  }

  @VisibleForTesting
  internal fun seedCapturedPhotoForTest(
      capturedPhoto: Bitmap,
      trigger: CaptureTrigger = CaptureTrigger.BUTTON,
  ) {
    _uiState.update {
      it.copy(
          capturedPhoto = capturedPhoto,
          lastCaptureTrigger = trigger,
          pipelineState = CapturePipelineState.IDLE,
      )
    }
  }

  fun onAudioPermissionRequestConsumed() {
    _uiState.update { it.copy(shouldRequestAudioPermission = false) }
  }

  fun onAudioPermissionResult(granted: Boolean) {
    if (granted) {
      Log.d(VOICE_TAG, "audio_permission_granted")
      startVoiceRecognition()
      return
    }

    Log.e(VOICE_TAG, "stt_stopped category=permission")
    _uiState.update {
      it.copy(
          voiceRecognitionState = VoiceRecognitionState.DISABLED,
          voiceStatusMessage = getApplication<Application>().getString(R.string.voice_permission_denied_message),
          voiceTranscript = null,
          shouldRequestAudioPermission = false,
      )
    }
    wearablesViewModel.setRecentError(
        getApplication<Application>().getString(R.string.voice_permission_denied_message))
  }

  fun showShareDialog() {
    _uiState.update { it.copy(isShareDialogVisible = true) }
  }

  fun hideShareDialog() {
    _uiState.update { it.copy(isShareDialogVisible = false) }
  }

  fun sharePhoto(bitmap: Bitmap) {
    val context = getApplication<Application>()
    val imagesFolder = File(context.cacheDir, "images")
    try {
      imagesFolder.mkdirs()
      val file = File(imagesFolder, "shared_image.png")
      FileOutputStream(file).use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 90, stream) }

      val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
      val intent = Intent(Intent.ACTION_SEND)
      intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
      intent.putExtra(Intent.EXTRA_STREAM, uri)
      intent.type = "image/png"
      intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

      val chooser = Intent.createChooser(intent, "Share Image")
      chooser.flags = Intent.FLAG_ACTIVITY_NEW_TASK
      context.startActivity(chooser)
    } catch (e: IOException) {
      Log.e(TAG, "Failed to share photo", e)
    }
  }

  private fun startAnalysis(capturedPhoto: Bitmap) {
    analysisJob?.cancel()
    val requestToken = ++latestAnalysisRequestToken
    analysisJob = viewModelScope.launch {
      _uiState.update {
        it.copy(
            isAnalyzing = true,
            pipelineState = CapturePipelineState.ANALYZING,
            analysisSummary = null,
        )
      }

      runCatching { photoAnalyzer.analyze(capturedPhoto) }
          .onSuccess { result ->
            if (requestToken != latestAnalysisRequestToken) {
              return@onSuccess
            }
            Log.d(
                ANALYSIS_TAG,
                "analysis_success correlationId=${result.correlationId} requestId=${result.requestId}")
            _uiState.update {
              it.copy(
                  isAnalyzing = false,
                  pipelineState = CapturePipelineState.ANALYSIS_SUCCEEDED,
                  analysisSummary = result.summary,
              )
            }
            speakAnalysisSummary(result.summary)
          }
          .onFailure { throwable ->
            if (requestToken != latestAnalysisRequestToken || throwable is CancellationException) {
              return@onFailure
            }
            val analysisException = throwable as? AnalysisException
            val category = analysisException?.category?.name?.lowercase() ?: "local"
            Log.e(
                ANALYSIS_TAG,
                "analysis_failed category=$category requestId=${analysisException?.requestId} " +
                    "status=${analysisException?.statusCode} message=${throwable.message}",
                throwable)
            _uiState.update {
              it.copy(
                  isAnalyzing = false,
                  pipelineState = CapturePipelineState.ANALYSIS_FAILED,
              )
            }
            wearablesViewModel.setRecentError(localizedAnalysisError(throwable))
          }
    }
  }

  private fun localizedAnalysisError(throwable: Throwable): String {
    val exception = throwable as? AnalysisException
    return when (exception?.category) {
      AnalysisFailureCategory.CONFIG ->
          getApplication<Application>().getString(R.string.analysis_config_missing_message)
      AnalysisFailureCategory.NETWORK,
      AnalysisFailureCategory.TIMEOUT ->
          getApplication<Application>().getString(R.string.analysis_network_failed_message)
      AnalysisFailureCategory.HTTP ->
          getApplication<Application>().getString(R.string.analysis_http_failed_message)
      AnalysisFailureCategory.SERVER ->
          getApplication<Application>().getString(R.string.analysis_server_failed_message)
      AnalysisFailureCategory.INVALID_RESPONSE ->
          getApplication<Application>().getString(R.string.analysis_invalid_response_message)
      AnalysisFailureCategory.NOT_FOOD ->
          getApplication<Application>().getString(R.string.analysis_not_food_message)
      AnalysisFailureCategory.CONTRACT_VIOLATION ->
          getApplication<Application>().getString(R.string.analysis_contract_violation_message)
      null -> getApplication<Application>().getString(R.string.analysis_failed_message)
    }
  }

  private fun cancelActiveOperations() {
    captureJob?.cancel()
    captureJob = null
    analysisJob?.cancel()
    analysisJob = null
    _uiState.update { it.copy(isCapturing = false, isAnalyzing = false) }
  }

  private fun handleStreamingReady() {
    if (_uiState.value.interactionPhase == InteractionPhase.SPEAKING) {
      return
    }
    if (hasAudioPermission()) {
      startVoiceRecognition()
    } else {
      _uiState.update {
        it.copy(
            voiceRecognitionState = VoiceRecognitionState.REQUESTING_PERMISSION,
            voiceStatusMessage =
                getApplication<Application>().getString(R.string.voice_requesting_permission_message),
            voiceTranscript = null,
            shouldRequestAudioPermission = true,
        )
      }
    }
  }

  private fun hasAudioPermission(): Boolean =
      audioPermissionChecker(getApplication())

  private fun getSpeechRecognizerController(): SpeechRecognizerController =
      speechRecognizerController
          ?: SpeechRecognizerController(getApplication(), createVoiceListener()).also {
            speechRecognizerController = it
          }

  private fun createVoiceListener(): SpeechRecognizerController.Listener =
      object : SpeechRecognizerController.Listener {
        override fun onListeningStarted(sessionId: Long) {
          Log.d(VOICE_TAG, "stt_started session=$sessionId")
          _uiState.update {
            it.copy(
                interactionPhase = InteractionPhase.IDLE,
                voiceRecognitionState = VoiceRecognitionState.LISTENING,
                voiceStatusMessage =
                    getApplication<Application>().getString(R.string.voice_listening_message),
                voiceTranscript = null,
                shouldRequestAudioPermission = false,
            )
          }
        }

        override fun onPartialResult(sessionId: Long, transcript: String) {
          _uiState.update {
            it.copy(
                voiceRecognitionState = VoiceRecognitionState.LISTENING,
                voiceTranscript = transcript,
                voiceStatusMessage =
                    getApplication<Application>().getString(R.string.voice_listening_message),
            )
          }
        }

        override fun onFinalResult(sessionId: Long, transcript: String) {
          handleVoiceFinalResult(sessionId, transcript)
        }

        override fun onRecoverableError(sessionId: Long, errorCode: Int) {
          val errorCategory = speechErrorCategory(errorCode)
          Log.w(VOICE_TAG, "stt_restarting reason=$errorCategory session=$sessionId")
          _uiState.update {
            it.copy(
                voiceRecognitionState = VoiceRecognitionState.RESTARTING,
                voiceStatusMessage =
                    getApplication<Application>().getString(R.string.voice_restarting_message),
                voiceTranscript = null,
            )
          }
          restartVoiceRecognition()
        }

        override fun onTerminalError(sessionId: Long, errorCode: Int) {
          val category = speechErrorCategory(errorCode)
          Log.e(VOICE_TAG, "stt_stopped category=$category session=$sessionId")
          _uiState.update {
            it.copy(
                voiceRecognitionState = VoiceRecognitionState.ERROR,
                voiceStatusMessage =
                    when (errorCode) {
                      SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                          getApplication<Application>().getString(R.string.voice_permission_denied_message)
                      else ->
                          getApplication<Application>().getString(R.string.voice_terminal_error_message)
                    },
                voiceTranscript = null,
                shouldRequestAudioPermission = false,
            )
          }
          wearablesViewModel.setRecentError(
              when (errorCode) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    getApplication<Application>().getString(R.string.voice_permission_denied_message)
                else ->
                    getApplication<Application>().getString(R.string.voice_terminal_error_message)
              })
        }
      }

  private fun startVoiceRecognition() {
    if (_uiState.value.streamState != StreamState.STREAMING) {
      return
    }
    if (_uiState.value.interactionPhase == InteractionPhase.SPEAKING) {
      return
    }
    if (!hasAudioPermission()) {
      return
    }
    if (
        _uiState.value.voiceRecognitionState == VoiceRecognitionState.LISTENING ||
            _uiState.value.voiceRecognitionState == VoiceRecognitionState.RESTARTING
    ) {
      return
    }
    getSpeechRecognizerController().startListening()
  }

  private fun restartVoiceRecognition() {
    if (
        _uiState.value.streamState != StreamState.STREAMING ||
            !hasAudioPermission() ||
            _uiState.value.interactionPhase == InteractionPhase.SPEAKING
    ) {
      return
    }
    getSpeechRecognizerController().restartListening()
  }

  private fun stopVoiceRecognition(destroy: Boolean = false) {
    _uiState.update {
      it.copy(
          voiceRecognitionState = VoiceRecognitionState.IDLE,
          voiceTranscript = null,
          voiceStatusMessage = null,
          shouldRequestAudioPermission = false,
      )
    }
    val controller = speechRecognizerController ?: return
    if (destroy) {
      controller.destroy()
      speechRecognizerController = null
    } else {
      controller.stopListening()
    }
  }

  @VisibleForTesting
  internal fun handleVoiceFinalResult(sessionId: Long, transcript: String) {
    if (voiceOrchestrationStateMachine.shouldIgnoreVoiceCommand()) {
      Log.d(VOICE_TAG, "voice_command_ignored phase=speaking session=$sessionId")
      return
    }
    val normalized = VoiceCommandMatcher.normalize(transcript)
    val dedupeKey = VoiceCommandMatcher.dedupeKey(sessionId, transcript)
    _uiState.update {
      it.copy(
          voiceRecognitionState = VoiceRecognitionState.LISTENING,
          voiceTranscript = transcript,
          voiceStatusMessage =
              getApplication<Application>().getString(R.string.voice_heard_message),
      )
    }

    if (!VoiceCommandMatcher.isCaptureCommand(transcript)) {
      restartVoiceRecognition()
      return
    }
    if (dedupeKey == lastHandledVoiceCommandKey) {
      Log.d(VOICE_TAG, "duplicate_final_ignored session=$sessionId")
      restartVoiceRecognition()
      return
    }

    lastHandledVoiceCommandKey = dedupeKey
    Log.d(VOICE_TAG, "command_matched session=$sessionId normalized=$normalized")
    requestCapture(CaptureTrigger.VOICE)
    restartVoiceRecognition()
  }

  private fun speakAnalysisSummary(summary: String) {
    if (summary.isBlank()) {
      return
    }

    if (voiceOrchestrationStateMachine.onAnalysisSucceeded() ==
        VoiceOrchestrationAction.SUSPEND_STT_AND_SPEAK) {
      Log.d(VOICE_TAG, "stt_suspended reason=tts")
      syncInteractionPhase()
      stopVoiceRecognition()
      getSpeechOutputController().speak(summary)
    }
  }

  private fun getSpeechOutputController(): SpeechOutputController =
      speechOutputController
          ?: speechOutputControllerFactory(getApplication(), createTtsListener()).also {
            speechOutputController = it
          }

  private fun createTtsListener(): TextToSpeechController.Listener =
      object : TextToSpeechController.Listener {
        override fun onReady(languageTag: String) = Unit

        override fun onStarted(utteranceId: String) {
          Log.d(VOICE_TAG, "tts_started utteranceId=$utteranceId")
        }

        override fun onCompleted(utteranceId: String) {
          Log.d(VOICE_TAG, "tts_completed utteranceId=$utteranceId")
          finishSpeechPlayback(resumeReason = "tts_done")
        }

        override fun onFailed(category: TtsFailureCategory) {
          Log.e(VOICE_TAG, "tts_failed category=${category.name.lowercase()}")
          wearablesViewModel.setRecentError(
              getApplication<Application>().getString(R.string.tts_failed_message))
          finishSpeechPlayback(resumeReason = "tts_failed")
        }

        override fun onUnsupported() {
          Log.e(VOICE_TAG, "tts_failed category=language")
          wearablesViewModel.setRecentError(
              getApplication<Application>().getString(R.string.tts_not_supported_message))
          finishSpeechPlayback(resumeReason = "tts_unsupported")
        }
      }

  private fun finishSpeechPlayback(resumeReason: String) {
    val action =
        voiceOrchestrationStateMachine.onSpeechPlaybackEnded(
            streamState = _uiState.value.streamState,
            sessionState = previousDeviceSessionState,
            hasAudioPermission = hasAudioPermission(),
        )
    syncInteractionPhase()
    if (action == VoiceOrchestrationAction.RESUME_STT) {
      Log.d(VOICE_TAG, "stt_resumed reason=$resumeReason")
      startVoiceRecognition()
    } else {
      Log.w(
          VOICE_TAG,
          "stt_not_resumed streamState=${_uiState.value.streamState} " +
              "sessionState=$previousDeviceSessionState")
    }
  }

  private fun stopSpeechOutput(shutdown: Boolean = false) {
    val controller = speechOutputController ?: return
    if (shutdown) {
      controller.shutdown()
      speechOutputController = null
    } else {
      controller.stop()
    }
  }

  private fun syncInteractionPhase() {
    _uiState.update { it.copy(interactionPhase = voiceOrchestrationStateMachine.interactionPhase) }
  }

  private fun speechErrorCategory(errorCode: Int): String =
      when (errorCode) {
        SpeechRecognizer.ERROR_NO_MATCH -> "no_match"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "speech_timeout"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permission"
        SpeechRecognizer.ERROR_CLIENT -> "client"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer_busy"
        else -> "repeated_error"
      }

  private fun handleSessionError(error: DeviceSessionError) {
    Log.e(TAG, "Session error: ${error.description}")
    val alreadyShowingUpdateRequired =
        wearablesViewModel.uiState.value.isFirmwareUpdateRequired ||
            wearablesViewModel.uiState.value.isDatAppUpdateRequired

    if (error == DeviceSessionError.DAT_APP_ON_THE_GLASSES_UPDATE_REQUIRED) {
      wearablesViewModel.setDatAppUpdateRequired(true)
    }
    if (alreadyShowingUpdateRequired && error == DeviceSessionError.SESSION_ENDED_BY_DEVICE) {
      stopStream()
      wearablesViewModel.navigateToDeviceSelection()
      return
    }

    wearablesViewModel.setRecentError(error.getLocalizedDescription(getApplication()))
    stopStream()
    wearablesViewModel.navigateToDeviceSelection()
  }

  private fun handleVideoFrame(videoFrame: VideoFrame) {
    val bitmap =
        YuvToBitmapConverter.convert(
            videoFrame.buffer,
            videoFrame.width,
            videoFrame.height,
        )
    if (bitmap != null) {
      presentationQueue?.enqueue(bitmap, videoFrame.presentationTimeUs)
    } else {
      Log.e(TAG, "Failed to convert YUV to bitmap")
    }
  }

  private fun decodePhoto(photo: PhotoData): Bitmap =
      when (photo) {
        is PhotoData.Bitmap -> photo.bitmap
        is PhotoData.HEIC -> {
          val byteArray = ByteArray(photo.data.remaining())
          photo.data.get(byteArray)
          val exifInfo = getExifInfo(byteArray)
          val transform = getTransform(exifInfo)
          decodeHeic(byteArray, transform)
        }
      }

  private fun decodeHeic(heicBytes: ByteArray, transform: Matrix): Bitmap {
    val bitmap = BitmapFactory.decodeByteArray(heicBytes, 0, heicBytes.size)
    return applyTransform(bitmap, transform)
  }

  private fun getExifInfo(heicBytes: ByteArray): ExifInterface? =
      try {
        ByteArrayInputStream(heicBytes).use { inputStream -> ExifInterface(inputStream) }
      } catch (e: IOException) {
        Log.w(TAG, "Failed to read EXIF from HEIC", e)
        null
      }

  private fun getTransform(exifInfo: ExifInterface?): Matrix {
    val matrix = Matrix()
    if (exifInfo == null) {
      return matrix
    }

    when (
        exifInfo.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    ) {
      ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
      ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
      ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
      ExifInterface.ORIENTATION_TRANSPOSE -> {
        matrix.postRotate(90f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
      ExifInterface.ORIENTATION_TRANSVERSE -> {
        matrix.postRotate(270f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
      ExifInterface.ORIENTATION_NORMAL,
      ExifInterface.ORIENTATION_UNDEFINED -> Unit
    }
    return matrix
  }

  private fun applyTransform(bitmap: Bitmap, matrix: Matrix): Bitmap {
    if (matrix.isIdentity) {
      return bitmap
    }

    return try {
      val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
      if (transformed != bitmap) {
        bitmap.recycle()
      }
      transformed
    } catch (e: OutOfMemoryError) {
      Log.e(TAG, "Failed to apply transformation due to memory", e)
      bitmap
    }
  }

  override fun onCleared() {
    super.onCleared()
    stopVoiceRecognition(destroy = true)
    stopSpeechOutput(shutdown = true)
    stopStream()
    session?.stop()
    session = null
  }

  class Factory(
      private val application: Application,
      private val wearablesViewModel: WearablesViewModel,
  ) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      if (modelClass.isAssignableFrom(StreamViewModel::class.java)) {
        @Suppress("UNCHECKED_CAST", "KotlinGenericsCast")
        return StreamViewModel(
            application = application,
            wearablesViewModel = wearablesViewModel,
            photoAnalyzer = defaultPhotoAnalyzer(),
        ) as T
      }
      throw IllegalArgumentException("Unknown ViewModel class")
    }

    private fun defaultPhotoAnalyzer(): PhotoAnalyzer {
      val baseUrl = BuildConfig.ANALYSIS_BASE_URL.trim()
      return if (baseUrl.isBlank()) {
        LocalPhotoAnalyzer()
      } else {
        FoodAnalysisRepository(AnalysisApi(baseUrl))
      }
    }
  }

  @VisibleForTesting
  internal fun seedVoiceEnvironmentForTest(
      streamState: StreamState,
      sessionState: DeviceSessionState = DeviceSessionState.STARTED,
  ) {
    previousDeviceSessionState = sessionState
    _uiState.update { it.copy(streamState = streamState) }
  }
}
