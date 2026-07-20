package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.analysis

import java.io.BufferedInputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking

class AnalysisApiTest {

  @Test
  fun sendsMultipartFieldsAndParsesSuccessResponse() = withFakeServer(
      FakeResponse(
          statusCode = 200,
          body = """{"foodName":"Bibimbap","recipe":"Mix rice and toppings.","requestId":"req-1"}""",
      )) { port, requests ->
        val api = AnalysisApi("http://127.0.0.1:$port/")
        val result = runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }

        assertEquals("Bibimbap", result.response.foodName)
        assertEquals("Mix rice and toppings.", result.response.recipe)
        assertEquals("req-1", result.response.requestId)
        val request = requests.single()
        assertEquals("POST", request.method)
        assertContains(request.bodyText, "name=\"image\"; filename=\"capture.jpg\"")
        assertContains(request.bodyText, "name=\"locale\"")
        assertContains(request.bodyText, AnalysisRequest.DEFAULT_LOCALE)
        assertContains(request.bodyText, "name=\"maxRecipeChars\"")
        assertContains(request.bodyText, AnalysisRequest.DEFAULT_MAX_RECIPE_CHARS.toString())
        assertEquals(result.correlationId, request.headers["x-correlation-id"])
      }

  @Test
  fun mapsHttpServerAndNotFoodErrors() {
    withFakeServer(
        FakeResponse(
            statusCode = 400,
            body = """{"message":"bad request","requestId":"req-0"}""",
        )) { port, _ ->
          val api = AnalysisApi("http://127.0.0.1:$port/")
          val httpException =
              assertFailsWith<AnalysisException> {
                runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }
              }
          assertEquals(AnalysisFailureCategory.HTTP, httpException.category)
          assertEquals("req-0", httpException.requestId)
        }

    withFakeServer(
        FakeResponse(
            statusCode = 503,
            body = """{"message":"temporary","requestId":"req-2"}""",
        )) { port, _ ->
          val api = AnalysisApi("http://127.0.0.1:$port/")
          val serverException =
              assertFailsWith<AnalysisException> {
                runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }
              }
          assertEquals(AnalysisFailureCategory.SERVER, serverException.category)
          assertEquals("req-2", serverException.requestId)
        }

    withFakeServer(
        FakeResponse(
            statusCode = 422,
            body = """{"code":"not_food","message":"not food","requestId":"req-5"}""",
        )) { port, _ ->
          val api = AnalysisApi("http://127.0.0.1:$port/")
          val notFoodException =
              assertFailsWith<AnalysisException> {
                runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }
              }
          assertEquals(AnalysisFailureCategory.NOT_FOOD, notFoodException.category)
          assertEquals("req-5", notFoodException.requestId)
        }
  }

  @Test
  fun rejectsInvalidResponseAndRecipeOverflow() {
    withFakeServer(
        FakeResponse(
            statusCode = 200,
            body = """{"foodName":"","recipe":"ok","requestId":"req-3"}""",
        )) { port, _ ->
          val api = AnalysisApi("http://127.0.0.1:$port/")
          val invalidResponse =
              assertFailsWith<AnalysisException> {
                runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }
              }
          assertEquals(AnalysisFailureCategory.INVALID_RESPONSE, invalidResponse.category)
        }

    val overflow =
        assertFailsWith<AnalysisException> {
          validateAnalysisResponseContract(
              AnalysisResponse(
                  foodName = "Soup",
                  recipe = "\uAC00".repeat(501),
                  requestId = "req-4",
              ))
        }
    assertEquals(AnalysisFailureCategory.CONTRACT_VIOLATION, overflow.category)
  }

  @Test
  fun mapsReadTimeout() {
    withFakeServer(
        FakeResponse(
            statusCode = 200,
            body = """{"foodName":"Bibimbap","recipe":"Late","requestId":"req-timeout"}""",
            delayBeforeResponseMs = 200,
        )) { port, _ ->
          val api = AnalysisApi("http://127.0.0.1:$port/", connectTimeoutMs = 50, readTimeoutMs = 50)
          val exception =
              assertFailsWith<AnalysisException> {
                runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }
              }
          assertEquals(AnalysisFailureCategory.TIMEOUT, exception.category)
        }
  }

  @Test
  fun mapsNetworkFailure() {
    val api = AnalysisApi("http://127.0.0.1:9/")
    val exception =
        assertFailsWith<AnalysisException> {
          runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }
        }
    assertEquals(AnalysisFailureCategory.NETWORK, exception.category)
  }

  private fun withFakeServer(
      response: FakeResponse,
      block: (port: Int, requests: List<CapturedRequest>) -> Unit,
  ) {
    ServerSocket(0).use { serverSocket ->
      val requests = mutableListOf<CapturedRequest>()
      val handler =
          thread {
            serverSocket.accept().use { socket ->
              requests += socket.captureRequest()
              socket.respond(response)
            }
          }

      try {
        block(serverSocket.localPort, requests)
      } finally {
        handler.join(5_000)
      }
    }
  }

  private fun Socket.captureRequest(): CapturedRequest {
    val input = BufferedInputStream(getInputStream())
    val headerBytes = readUntilHeaderEnd(input)
    val headerText = headerBytes.toString(StandardCharsets.ISO_8859_1)
    val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
    val requestLine = lines.first().split(" ")
    val headers =
        lines.drop(1).associate { line ->
          val separator = line.indexOf(':')
          val key = line.substring(0, separator).trim().lowercase()
          val value = line.substring(separator + 1).trim()
          key to value
        }
    val contentLength = headers["content-length"]?.toInt() ?: 0
    val body = ByteArray(contentLength)
    var offset = 0
    while (offset < contentLength) {
      val read = input.read(body, offset, contentLength - offset)
      if (read < 0) {
        break
      }
      offset += read
    }

    return CapturedRequest(
        method = requestLine[0],
        headers = headers,
        bodyText = body.copyOf(offset).toString(StandardCharsets.ISO_8859_1),
    )
  }

  private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray {
    val buffer = ArrayList<Byte>()
    while (true) {
      val value = input.read()
      if (value < 0) {
        break
      }
      buffer += value.toByte()
      val size = buffer.size
      if (
          size >= 4 &&
              buffer[size - 4] == '\r'.code.toByte() &&
              buffer[size - 3] == '\n'.code.toByte() &&
              buffer[size - 2] == '\r'.code.toByte() &&
              buffer[size - 1] == '\n'.code.toByte()
      ) {
        break
      }
    }
    return buffer.toByteArray()
  }

  private fun Socket.respond(response: FakeResponse) {
    if (response.delayBeforeResponseMs > 0) {
      Thread.sleep(response.delayBeforeResponseMs)
    }
    val bodyBytes = response.body.toByteArray(StandardCharsets.UTF_8)
    val output = getOutputStream()
    val writer = output.bufferedWriter(StandardCharsets.UTF_8)
    writer.write("HTTP/1.1 ${response.statusCode} ${response.reasonPhrase}\r\n")
    writer.write("Content-Type: application/json\r\n")
    writer.write("Content-Length: ${bodyBytes.size}\r\n")
    writer.write("Connection: close\r\n")
    writer.write("\r\n")
    writer.flush()
    output.write(bodyBytes)
    output.flush()
  }

  private fun fakeJpegBytes(): ByteArray =
      byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())

  private data class FakeResponse(
      val statusCode: Int,
      val body: String,
      val delayBeforeResponseMs: Long = 0,
      val reasonPhrase: String =
          when (statusCode) {
            200 -> "OK"
            400 -> "Bad Request"
            422 -> "Unprocessable Entity"
            503 -> "Service Unavailable"
            else -> "Response"
          },
  )

  private data class CapturedRequest(
      val method: String,
      val headers: Map<String, String>,
      val bodyText: String,
  )
}
