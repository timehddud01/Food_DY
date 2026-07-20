package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.analysis

data class AnalysisRequest(
    val imageBytes: ByteArray,
    val locale: String = DEFAULT_LOCALE,
    val maxRecipeChars: Int = DEFAULT_MAX_RECIPE_CHARS,
) {
  companion object {
    const val DEFAULT_LOCALE = "ko-KR"
    const val DEFAULT_MAX_RECIPE_CHARS = 500
  }
}

data class AnalysisResponse(
    val foodName: String,
    val recipe: String,
    val requestId: String,
)

data class AnalysisErrorResponse(
    val requestId: String?,
    val code: String?,
    val message: String?,
)

enum class AnalysisFailureCategory {
  CONFIG,
  NETWORK,
  TIMEOUT,
  HTTP,
  SERVER,
  INVALID_RESPONSE,
  NOT_FOOD,
  CONTRACT_VIOLATION,
}

class AnalysisException(
    val category: AnalysisFailureCategory,
    message: String,
    val requestId: String? = null,
    val statusCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

fun validateAnalysisResponseContract(
    response: AnalysisResponse,
    maxRecipeChars: Int = AnalysisRequest.DEFAULT_MAX_RECIPE_CHARS,
) {
  if (response.foodName.isBlank() || response.recipe.isBlank()) {
    throw AnalysisException(
        category = AnalysisFailureCategory.INVALID_RESPONSE,
        message = "Analysis response is missing required text.",
        requestId = response.requestId,
    )
  }

  if (response.recipe.codePointCount(0, response.recipe.length) > maxRecipeChars) {
    throw AnalysisException(
        category = AnalysisFailureCategory.CONTRACT_VIOLATION,
        message = "Recipe exceeded $maxRecipeChars characters.",
        requestId = response.requestId,
    )
  }
}
