package com.meta.wearable.dat.externalsampleapps.cameraaccess.stream.analysis

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.runBlocking

class AnalysisApiTest {

  @Test
  fun sendsMultipartFieldsAndParsesSuccessResponse() = withServer { server, requests ->
    server.createContext("/v1/food/analyze") { exchange ->
      requests += exchange.capture()
      exchange.respond(
          statusCode = 200,
          body = """{"foodName":"Bibimbap","recipe":"Mix rice and toppings.","requestId":"req-1"}""",
      )
    }

    val api = AnalysisApi("http://127.0.0.1:${server.address.port}/")
    val result = runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }

    assertEquals("Bibimbap", result.response.foodName)
    assertEquals("Mix rice and toppings.", result.response.recipe)
    assertEquals("req-1", result.response.requestId)
    val request = requests.single()
    assertContains(request.bodyText, "name=\"image\"; filename=\"capture.jpg\"")
    assertContains(request.bodyText, "name=\"locale\"")
    assertContains(request.bodyText, AnalysisRequest.DEFAULT_LOCALE)
    assertContains(request.bodyText, "name=\"maxRecipeChars\"")
    assertContains(request.bodyText, AnalysisRequest.DEFAULT_MAX_RECIPE_CHARS.toString())
    assertEquals("POST", request.method)
    assertEquals(result.correlationId, request.headers["X-correlation-id"])
  }

  @Test
  fun mapsServerAndNotFoodErrors() = withServer { server, _ ->
    server.createContext("/v1/food/analyze") { exchange ->
      exchange.respond(
          statusCode = 503,
          body = """{"message":"temporary","requestId":"req-2"}""",
      )
    }

    val api = AnalysisApi("http://127.0.0.1:${server.address.port}/")
    val serverException =
        assertFailsWith<AnalysisException> {
          runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }
        }
    assertEquals(AnalysisFailureCategory.SERVER, serverException.category)
    assertEquals("req-2", serverException.requestId)
  }

  @Test
  fun rejectsInvalidResponseAndRecipeOverflow() = withServer { server, _ ->
    var step = 0
    server.createContext("/v1/food/analyze") { exchange ->
      step += 1
      val body =
          when (step) {
            1 -> """{"foodName":"","recipe":"ok","requestId":"req-3"}"""
            else -> """{"foodName":"Soup","recipe":"${"가".repeat(501)}","requestId":"req-4"}"""
          }
      exchange.respond(statusCode = 200, body = body)
    }

    val api = AnalysisApi("http://127.0.0.1:${server.address.port}/")

    val invalidResponse =
        assertFailsWith<AnalysisException> {
          runBlocking { api.analyze(AnalysisRequest(imageBytes = fakeJpegBytes())) }
        }
    assertEquals(AnalysisFailureCategory.INVALID_RESPONSE, invalidResponse.category)

    val overflow =
        assertFailsWith<AnalysisException> {
          validateAnalysisResponseContract(
              AnalysisResponse(
                  foodName = "Soup",
                  recipe = "가".repeat(501),
                  requestId = "req-4",
              ))
        }
    assertEquals(AnalysisFailureCategory.CONTRACT_VIOLATION, overflow.category)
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

  private fun withServer(block: (HttpServer, MutableList<CapturedRequest>) -> Unit) {
    val requests = mutableListOf<CapturedRequest>()
    val server = HttpServer.create(InetSocketAddress(0), 0)
    server.start()
    try {
      block(server, requests)
    } finally {
      server.stop(0)
    }
  }

  private fun fakeJpegBytes(): ByteArray =
      byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())

  private fun HttpExchange.capture(): CapturedRequest {
    val body = requestBody.use { it.readBytes() }
    return CapturedRequest(
        method = requestMethod,
        headers = requestHeaders.mapValues { it.value.joinToString(",") },
        bodyText = body.toString(StandardCharsets.ISO_8859_1),
    )
  }

  private fun HttpExchange.respond(statusCode: Int, body: String) {
    val bytes = body.toByteArray(StandardCharsets.UTF_8)
    responseHeaders.add("Content-Type", "application/json")
    sendResponseHeaders(statusCode, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
  }

  private data class CapturedRequest(
      val method: String,
      val headers: Map<String, String>,
      val bodyText: String,
  )
}
