package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoiceCommandMatcherTest {

  @Test
  fun matchesCaptureCommandAfterWhitespaceAndPunctuationNormalization() {
    assertTrue(VoiceCommandMatcher.isCaptureCommand("사진 찍어줘"))
    assertTrue(VoiceCommandMatcher.isCaptureCommand("사진찍어줘"))
    assertTrue(VoiceCommandMatcher.isCaptureCommand("사진, 찍어줘!"))
  }

  @Test
  fun rejectsSimilarButDifferentCommands() {
    assertFalse(VoiceCommandMatcher.isCaptureCommand("사진 보여줘"))
    assertFalse(VoiceCommandMatcher.isCaptureCommand("사진 찍어 줄래"))
  }

  @Test
  fun dedupeKeyUsesSessionIdAndNormalizedTranscript() {
    val key = VoiceCommandMatcher.dedupeKey(7L, "사진 찍어줘")

    assertEquals("7:사진찍어줘", key)
  }
}
