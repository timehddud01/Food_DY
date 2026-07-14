package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

object VoiceCommandMatcher {
  private const val CAPTURE_COMMAND = "사진찍어줘"
  private val ignoredCharacters = Regex("[\\p{Punct}\\s]+")

  fun normalize(text: String): String = text.trim().lowercase().replace(ignoredCharacters, "")

  fun isCaptureCommand(text: String): Boolean = normalize(text) == CAPTURE_COMMAND

  fun dedupeKey(sessionId: Long, text: String): String = "$sessionId:${normalize(text)}"
}
