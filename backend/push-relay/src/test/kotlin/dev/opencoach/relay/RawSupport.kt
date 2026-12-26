package dev.opencoach.relay

import java.net.Socket

/** A request written by hand, for what the JDK's client would not send (a half body, a doubled header, a target it would change). */
fun rawRequest(
    method: String,
    target: String,
    headers: List<String> = emptyList(),
    contentLength: Int? = null,
    encoding: String? = "aes128gcm",
): ByteArray {
    val lines = mutableListOf("$method $target HTTP/1.1", "Host: relay")
    encoding?.let { lines += "Content-Encoding: $it" }
    contentLength?.let { lines += "Content-Length: $it" }
    lines += headers
    return (lines.joinToString("\r\n") + "\r\n\r\n").toByteArray()
}

/** Opens a connection to the relay on [port] with a read timeout of [timeoutMillis]. */
fun openSocket(port: Int, timeoutMillis: Int = 10_000): Socket = Socket("127.0.0.1", port).also { it.soTimeout = timeoutMillis }

/** Writes [bytes] and returns the status line of the answer. */
fun Socket.exchange(vararg bytes: ByteArray): String {
    bytes.forEach { getOutputStream().write(it) }
    getOutputStream().flush()
    return statusLine()
}

fun Socket.statusLine(): String = getInputStream().bufferedReader().readLine() ?: "(closed)"
