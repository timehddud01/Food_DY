package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.analysis

import android.graphics.Bitmap
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.AnalysisResult
import com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.PhotoAnalyzer
import java.io.ByteArrayOutputStream

class FoodAnalysisRepository(
    private val analysisApi: AnalysisApi,
    private val locale: String = AnalysisRequest.DEFAULT_LOCALE,
    private val maxRecipeChars: Int = AnalysisRequest.DEFAULT_MAX_RECIPE_CHARS,
    private val maxJpegBytes: Int = DEFAULT_MAX_JPEG_BYTES,
    private val maxImageDimension: Int = DEFAULT_MAX_IMAGE_DIMENSION,
) : PhotoAnalyzer {

  override suspend fun analyze(bitmap: Bitmap): AnalysisResult {
    val preparedBitmap = resizeBitmap(bitmap)
    val response =
        analysisApi.analyze(
            AnalysisRequest(
                imageBytes = preparedBitmap.toJpeg(maxJpegBytes),
                locale = locale,
                maxRecipeChars = maxRecipeChars,
            ))

    validateAnalysisResponseContract(response.response, maxRecipeChars)
    return AnalysisResult(
        summary = "${response.response.foodName}\n${response.response.recipe}",
        foodName = response.response.foodName,
        recipe = response.response.recipe,
        requestId = response.response.requestId,
        correlationId = response.correlationId,
    )
  }

  private fun resizeBitmap(bitmap: Bitmap): Bitmap {
    val largestSide = maxOf(bitmap.width, bitmap.height)
    if (largestSide <= maxImageDimension) {
      return bitmap
    }

    val scale = maxImageDimension.toFloat() / largestSide.toFloat()
    val targetWidth = (bitmap.width * scale).toInt().coerceAtLeast(1)
    val targetHeight = (bitmap.height * scale).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
  }

  private fun Bitmap.toJpeg(maxBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    var quality = 90
    do {
      output.reset()
      compress(Bitmap.CompressFormat.JPEG, quality, output)
      if (output.size() <= maxBytes || quality <= MIN_JPEG_QUALITY) {
        return output.toByteArray()
      }
      quality -= 10
    } while (true)
  }

  companion object {
    private const val MIN_JPEG_QUALITY = 50
    private const val DEFAULT_MAX_JPEG_BYTES = 1_024 * 1_024
    private const val DEFAULT_MAX_IMAGE_DIMENSION = 1280
  }
}
