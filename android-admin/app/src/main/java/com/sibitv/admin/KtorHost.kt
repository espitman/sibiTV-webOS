package com.sibitv.admin

import io.ktor.http.*
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.*
import io.ktor.server.cio.CIO
import io.ktor.server.engine.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.ByteArrayOutputStream

/** Ktor owns HTTP transport; blocking SAF reads run on the IO dispatcher. */
internal class KtorHost(private val routes: MediaServer) {
    private val engine = embeddedServer(CIO, host = "0.0.0.0", port = Credentials.PORT) {
        routing {
            route("/{path...}") {
                handle {
                    val headers = call.request.headers.entries().associate { it.key.lowercase() to it.value.joinToString(", ") }.toMutableMap()
                    headers.remove("x-sibi-media-ticket")
                    call.request.queryParameters["mediaTicket"]?.takeIf { it.length <= 128 }?.let { headers["x-sibi-media-ticket"] = it }
                    val body = ByteArrayOutputStream()
                    val channel = call.receiveChannel()
                    val buffer = ByteArray(8192)
                    while (headers.containsKey("content-length") || headers.containsKey("transfer-encoding")) {
                        val n = channel.readAvailable(buffer, 0, buffer.size)
                        if (n < 0) break
                        if (body.size() + n > 65536) {
                            call.respondText("{\"error\":\"Request body must be at most 64 KB\"}", ContentType.Application.Json, HttpStatusCode.PayloadTooLarge)
                            return@handle
                        }
                        body.write(buffer, 0, n)
                    }
                    val request = MediaServer.Request(android.net.Uri.decode(call.request.path()), call.request.httpMethod.value, headers, body.toString("UTF-8"))
                    val response = withContext(Dispatchers.IO) { routes.serve(request) }
                    try {
                        response.headers.forEach { (name, value) -> call.response.headers.append(name, value) }
                        val type = ContentType.parse(response.mime)
                        val status = HttpStatusCode.fromValue(response.status.code)
                        if (request.uri == "/api/v1/library-events" && status == HttpStatusCode.OK) {
                            call.respondTextWriter(ContentType.parse("text/event-stream"), status) {
                                val revision = Library.revision()
                                var last = -1L
                                while (currentCoroutineContext().isActive) {
                                    val next = withTimeoutOrNull(15_000) { revision.first { it != last } }
                                    val authorized = withContext(Dispatchers.IO) { routes.serve(request) }
                                    authorized.input.close()
                                    if (authorized.status.code != 200) break
                                    if (next == null) {
                                        write(": heartbeat\n\n")
                                    } else {
                                        last = next
                                        write("data: $next\n\n")
                                    }
                                    flush()
                                }
                            }
                        } else if (call.request.httpMethod == HttpMethod.Head) {
                            call.respond(object : OutgoingContent.NoContent() {
                                override val status = status
                                override val contentType = type
                                override val contentLength = response.length.takeIf { it >= 0 }
                            })
                        } else {
                            call.respondOutputStream(type, status, response.length.takeIf { it >= 0 }) {
                                withContext(Dispatchers.IO) {
                                    val bytes = ByteArray(64 * 1024)
                                    var remaining = response.length
                                    while (remaining != 0L) {
                                        val n = response.input.read(bytes, 0, if (remaining < 0) bytes.size else minOf(bytes.size.toLong(), remaining).toInt())
                                        if (n < 0) break
                                        write(bytes, 0, n)
                                        if (remaining > 0) remaining -= n
                                    }
                                }
                            }
                        }
                    } finally {
                        withContext(NonCancellable + Dispatchers.IO) { response.input.close() }
                    }
                }
            }
        }
    }
    fun start() { engine.start(wait = false); runBlocking { engine.resolvedConnectors() } }
    fun stop() { engine.stop(100, 1000) }
}
