package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.analysis

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext

data class ApiSuccessResponse(
    val response: AnalysisResponse,
    val correlationId: String,
)

class AnalysisApi(
    baseUrl: String,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
) {
  private val endpointUrl: URL = buildEndpointUrl(baseUrl)

  suspend fun analyze(request: AnalysisRequest): ApiSuccessResponse = withContext(Dispatchers.IO) {
    currentCoroutineContext().ensureActive()
    val correlationId = UUID.randomUUID().toString()
    val boundary = "foodclient-${UUID.randomUUID()}"
    val body = buildMultipartBody(boundary, request)
    var connection: HttpURLConnection? = null
    val cancellationHandle =
        currentCoroutineContext().job.invokeOnCompletion { cause ->
          if (cause is CancellationException) {
            connection?.disconnect()
          }
        }

    try {
      connection =
          (endpointUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            doOutput = true
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("X-Correlation-ID", correlationId)
            setRequestProperty("Content-Length", body.size.toString())
          }

      connection.outputStream.use { output ->
        output.write(body)
        output.flush()
      }

      currentCoroutineContext().ensureActive()

      val statusCode = connection.responseCode
      val payload = readBody(statusCode, connection)
      if (statusCode in 200..299) {
        return@withContext ApiSuccessResponse(
            response = parseSuccessResponse(payload),
            correlationId = correlationId,
        )
      }

      throw mapErrorResponse(statusCode, payload)
    } catch (exception: SocketTimeoutException) {
      throw AnalysisException(
          category = AnalysisFailureCategory.TIMEOUT,
          message = "Timed out calling analysis server.",
          cause = exception,
      )
    } catch (exception: IOException) {
      throw AnalysisException(
          category = AnalysisFailureCategory.NETWORK,
          message = "Failed to connect to analysis server.",
          cause = exception,
      )
    } finally {
      cancellationHandle.dispose()
      connection?.disconnect()
    }
  }

  private fun buildMultipartBody(boundary: String, request: AnalysisRequest): ByteArray {
    val lineBreak = "\r\n"
    val output = ByteArrayOutputStream()

    output.write("--$boundary$lineBreak".toByteArray(StandardCharsets.UTF_8))
    output.write(
        "Content-Disposition: form-data; name=\"image\"; filename=\"capture.jpg\"$lineBreak"
            .toByteArray(StandardCharsets.UTF_8))
    output.write("Content-Type: image/jpeg$lineBreak$lineBreak".toByteArray(StandardCharsets.UTF_8))
    output.write(request.imageBytes)
    output.write(lineBreak.toByteArray(StandardCharsets.UTF_8))

    writeTextPart(output, boundary, "locale", request.locale)
    writeTextPart(output, boundary, "maxRecipeChars", request.maxRecipeChars.toString())
    output.write("--$boundary--$lineBreak".toByteArray(StandardCharsets.UTF_8))
    return output.toByteArray()
  }

  private fun writeTextPart(
      output: ByteArrayOutputStream,
      boundary: String,
      name: String,
      value: String,
  ) {
    val lineBreak = "\r\n"
    output.write("--$boundary$lineBreak".toByteArray(StandardCharsets.UTF_8))
    output.write(
        "Content-Disposition: form-data; name=\"$name\"$lineBreak$lineBreak"
            .toByteArray(StandardCharsets.UTF_8))
    output.write(value.toByteArray(StandardCharsets.UTF_8))
    output.write(lineBreak.toByteArray(StandardCharsets.UTF_8))
  }

  private fun parseSuccessResponse(payload: String): AnalysisResponse {
    val foodName = extractJsonString(payload, "foodName")
    val recipe = extractJsonString(payload, "recipe")
    val requestId = extractJsonString(payload, "requestId")
    if (foodName.isBlank() || recipe.isBlank() || requestId.isBlank()) {
      throw AnalysisException(
          category = AnalysisFailureCategory.INVALID_RESPONSE,
          message = "Analysis response is missing required fields.",
          requestId = requestId.ifBlank { null },
      )
    }
    return AnalysisResponse(foodName = foodName, recipe = recipe, requestId = requestId)
  }

  private fun mapErrorResponse(statusCode: Int, payload: String): AnalysisException {
    val error = parseErrorResponse(payload)
    val code = error.code?.lowercase()
    val category =
        when {
          code == "not_food" -> AnalysisFailureCategory.NOT_FOOD
          statusCode >= 500 -> AnalysisFailureCategory.SERVER
          else -> AnalysisFailureCategory.HTTP
        }

    return AnalysisException(
        category = category,
        message = error.message ?: "Analysis request failed with HTTP $statusCode.",
        requestId = error.requestId,
        statusCode = statusCode,
    )
  }

  private fun parseErrorResponse(payload: String): AnalysisErrorResponse =
      AnalysisErrorResponse(
          requestId = extractJsonStringOrNull(payload, "requestId"),
          code = extractJsonStringOrNull(payload, "code")
              ?: extractJsonStringOrNull(payload, "errorCode")
              ?: extractJsonStringOrNull(payload, "category"),
          message = extractJsonStringOrNull(payload, "message")
              ?: extractJsonStringOrNull(payload, "error"),
      )

  private fun extractJsonString(payload: String, field: String): String =
      extractJsonStringOrNull(payload, field)
          ?: throw AnalysisException(
              category = AnalysisFailureCategory.INVALID_RESPONSE,
              message = "Analysis response is not valid JSON.",
          )

  private fun extractJsonStringOrNull(payload: String, field: String): String? {
    val pattern = Regex("\"$field\"\\s*:\\s*\"((?:\\\\.|[^\\\\\"])*)\"")
    val match = pattern.find(payload) ?: return null
    return unescapeJson(match.groupValues[1])
  }

  private fun unescapeJson(value: String): String {
    val builder = StringBuilder(value.length)
    var index = 0
    while (index < value.length) {
      val current = value[index]
      if (current != '\\' || index == value.length - 1) {
        builder.append(current)
        index += 1
        continue
      }

      when (val escaped = value[index + 1]) {
        '\\', '"', '/' -> builder.append(escaped)
        'b' -> builder.append('\b')
        'f' -> builder.append('\u000C')
        'n' -> builder.append('\n')
        'r' -> builder.append('\r')
        't' -> builder.append('\t')
        'u' -> {
          if (index + 5 >= value.length) {
            throw AnalysisException(
                category = AnalysisFailureCategory.INVALID_RESPONSE,
                message = "Analysis response includes malformed unicode.",
            )
          }
          val hex = value.substring(index + 2, index + 6)
          builder.append(hex.toInt(16).toChar())
          index += 4
        }
        else ->
            throw AnalysisException(
                category = AnalysisFailureCategory.INVALID_RESPONSE,
                message = "Analysis response includes malformed escaping.",
            )
      }
      index += 2
    }
    return builder.toString()
  }

  private fun readBody(statusCode: Int, connection: HttpURLConnection): String {
    val stream =
        if (statusCode in 200..299) {
          connection.inputStream
        } else {
          connection.errorStream ?: connection.inputStream
        }
    return stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
  }

  private fun buildEndpointUrl(baseUrl: String): URL {
    val trimmed = baseUrl.trim()
    if (trimmed.isBlank()) {
      throw AnalysisException(
          category = AnalysisFailureCategory.CONFIG,
          message = "ANALYZE_SERVER_URL is empty.",
      )
    }
    val normalized = if (trimmed.endsWith("/")) trimmed else "$trimmed/"
    return URI(normalized).resolve("v1/food/analyze").toURL()
  }
}
