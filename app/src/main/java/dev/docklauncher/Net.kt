package dev.docklauncher

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpException(val code: Int, val body: String, url: String) : IOException("HTTP $code for $url: ${body.take(300)}")

object Net {
    const val UA = "android:dev.docklauncher:v0.1 (personal TV launcher)"

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        return c
    }

    private fun read(c: HttpURLConnection, url: String): ByteArray {
        val code = c.responseCode
        if (code !in 200..299) {
            val err = try { c.errorStream?.use { String(it.readBytes(), Charsets.UTF_8) } ?: "" } catch (_: Exception) { "" }
            throw HttpException(code, err, url)
        }
        return c.inputStream.use { it.readBytes() }
    }

    fun bytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray {
        val c = open(url, headers)
        try { return read(c, url) } finally { c.disconnect() }
    }

    fun get(url: String, headers: Map<String, String> = emptyMap()): String =
        String(bytes(url, headers), Charsets.UTF_8)

    fun post(url: String, body: String, headers: Map<String, String> = emptyMap()): String {
        val c = open(url, headers)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            return String(read(c, url), Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }
}
