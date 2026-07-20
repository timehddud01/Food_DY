package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

interface SpeechOutputController {
  fun speak(text: String)

  fun stop()

  fun shutdown()
}

class TextToSpeechController(
    context: Context,
    private val listener: Listener,
) : SpeechOutputController {
  interface Listener {
    fun onReady(languageTag: String)

    fun onStarted(utteranceId: String)

    fun onCompleted(utteranceId: String)

    fun onFailed(category: TtsFailureCategory)

    fun onUnsupported()
  }

  private val appContext = context.applicationContext
  private val mainHandler = Handler(Looper.getMainLooper())

  private var textToSpeech: TextToSpeech? = null
  private var isReady = false
  private var isInitializing = false
  private var isShutdown = false
  private var pendingText: String? = null

  override fun speak(text: String) {
    mainHandler.post {
      if (isShutdown) {
        return@post
      }
      pendingText = text
      if (isReady) {
        speakInternal(text)
      } else {
        ensureInitialized()
      }
    }
  }

  override fun stop() {
    mainHandler.post {
      pendingText = null
      textToSpeech?.stop()
    }
  }

  override fun shutdown() {
    mainHandler.post {
      isShutdown = true
      pendingText = null
      isReady = false
      isInitializing = false
      textToSpeech?.stop()
      textToSpeech?.shutdown()
      textToSpeech = null
    }
  }

  private fun ensureInitialized() {
    if (isInitializing || textToSpeech != null || isShutdown) {
      return
    }

    isInitializing = true
    var created: TextToSpeech? = null
    created =
        TextToSpeech(appContext) { status ->
          mainHandler.post {
            isInitializing = false
            if (isShutdown) {
              created?.shutdown()
              return@post
            }
            if (status != TextToSpeech.SUCCESS) {
              textToSpeech?.shutdown()
              textToSpeech = null
              listener.onFailed(TtsFailureCategory.INIT)
              return@post
            }

            val locale = Locale.forLanguageTag(LANGUAGE_TAG_KOREAN)
            when (created?.setLanguage(locale)) {
              TextToSpeech.LANG_MISSING_DATA,
              TextToSpeech.LANG_NOT_SUPPORTED -> {
                textToSpeech?.shutdown()
                textToSpeech = null
                listener.onUnsupported()
              }
              else -> {
                isReady = true
                listener.onReady(LANGUAGE_TAG_KOREAN)
                pendingText?.let(::speakInternal)
              }
            }
          }
        }
    created?.setOnUtteranceProgressListener(createUtteranceProgressListener())
    textToSpeech = created
  }

  private fun createUtteranceProgressListener(): UtteranceProgressListener =
      object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) {
          mainHandler.post {
            if (!isShutdown) {
              listener.onStarted(utteranceId)
            }
          }
        }

        override fun onDone(utteranceId: String) {
          mainHandler.post {
            if (!isShutdown) {
              listener.onCompleted(utteranceId)
            }
          }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String) {
          mainHandler.post {
            if (!isShutdown) {
              listener.onFailed(TtsFailureCategory.SPEAK)
            }
          }
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onError(utteranceId: String, errorCode: Int) {
          mainHandler.post {
            if (!isShutdown) {
              listener.onFailed(TtsFailureCategory.SPEAK)
            }
          }
        }
      }

  private fun speakInternal(text: String) {
    val engine = textToSpeech ?: run {
      listener.onFailed(TtsFailureCategory.INIT)
      return
    }
    if (!isReady) {
      listener.onFailed(TtsFailureCategory.INIT)
      return
    }

    pendingText = null
    val utteranceId = UUID.randomUUID().toString()
    val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), utteranceId)
    if (result == TextToSpeech.ERROR) {
      listener.onFailed(TtsFailureCategory.SPEAK)
    }
  }

  companion object {
    private const val LANGUAGE_TAG_KOREAN = "ko-KR"
  }
}

enum class TtsFailureCategory {
  INIT,
  LANGUAGE,
  SPEAK,
}
