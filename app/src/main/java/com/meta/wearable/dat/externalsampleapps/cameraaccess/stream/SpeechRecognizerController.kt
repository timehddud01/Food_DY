package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class SpeechRecognizerController(
    context: Context,
    private val listener: Listener,
) {
  interface Listener {
    fun onListeningStarted(sessionId: Long)

    fun onPartialResult(sessionId: Long, transcript: String)

    fun onFinalResult(sessionId: Long, transcript: String)

    fun onRecoverableError(sessionId: Long, errorCode: Int)

    fun onTerminalError(sessionId: Long, errorCode: Int)
  }

  private val appContext = context.applicationContext
  private val mainHandler = Handler(Looper.getMainLooper())
  private var recognizer: SpeechRecognizer? = null
  private var currentSessionId = 0L
  private var isDestroyed = false
  private var ignoreCallbacks = false
  private var isListening = false
  private val restartRunnable = Runnable { if (!isDestroyed) startListening() }

  fun startListening() {
    if (isDestroyed) {
      return
    }
    mainHandler.post {
      if (isDestroyed || isListening) {
        return@post
      }
      mainHandler.removeCallbacks(restartRunnable)
      if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
        listener.onTerminalError(currentSessionId, SpeechRecognizer.ERROR_CLIENT)
        return@post
      }

      val speechRecognizer =
          recognizer ?: SpeechRecognizer.createSpeechRecognizer(appContext).also { created ->
            created.setRecognitionListener(createRecognitionListener())
            recognizer = created
          }

      ignoreCallbacks = false
      isListening = true
      currentSessionId += 1
      listener.onListeningStarted(currentSessionId)
      speechRecognizer.startListening(buildIntent())
    }
  }

  fun restartListening() {
    if (isDestroyed) {
      return
    }
    mainHandler.post {
      if (isDestroyed) {
        return@post
      }
      ignoreCallbacks = true
      isListening = false
      recognizer?.cancel()
      mainHandler.removeCallbacks(restartRunnable)
      mainHandler.postDelayed(restartRunnable, RESTART_DELAY_MS)
    }
  }

  fun stopListening() {
    mainHandler.post {
      ignoreCallbacks = true
      isListening = false
      mainHandler.removeCallbacks(restartRunnable)
      recognizer?.cancel()
    }
  }

  fun destroy() {
    mainHandler.post {
      isDestroyed = true
      ignoreCallbacks = true
      isListening = false
      mainHandler.removeCallbacks(restartRunnable)
      recognizer?.cancel()
      recognizer?.destroy()
      recognizer = null
    }
  }

  private fun createRecognitionListener(): RecognitionListener =
      object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
          if (ignoreCallbacks || !isListening) {
            return
          }
          isListening = false
          if (error in recoverableErrors) {
            listener.onRecoverableError(currentSessionId, error)
          } else {
            listener.onTerminalError(currentSessionId, error)
          }
        }

        override fun onResults(results: Bundle?) {
          if (ignoreCallbacks || !isListening) {
            return
          }
          isListening = false
          bestResult(results)?.let { listener.onFinalResult(currentSessionId, it) }
              ?: listener.onRecoverableError(currentSessionId, SpeechRecognizer.ERROR_NO_MATCH)
        }

        override fun onPartialResults(partialResults: Bundle?) {
          if (ignoreCallbacks || !isListening) {
            return
          }
          bestResult(partialResults)?.let { listener.onPartialResult(currentSessionId, it) }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
      }

  private fun buildIntent(): Intent =
      Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE_KOREAN)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, LANGUAGE_KOREAN)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
      }

  private fun bestResult(results: Bundle?): String? =
      results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()

  companion object {
    private const val LANGUAGE_KOREAN = "ko-KR"
    private const val RESTART_DELAY_MS = 250L
    private val recoverableErrors =
        setOf(
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        )
  }
}
