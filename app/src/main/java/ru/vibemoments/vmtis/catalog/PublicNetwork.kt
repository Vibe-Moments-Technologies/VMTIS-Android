package ru.vibemoments.vmtis.catalog

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import ru.vibemoments.vmtis.sources.isLocalOrPrivateHost
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

internal const val ICON_BYTES = 4L * 1024 * 1024
internal const val FEED_BYTES = 1024L * 1024

internal fun requirePublicHttps(raw: String) {
    val url = raw.toHttpUrlOrNull()
    val uri = runCatching { URI(raw) }.getOrNull()
    require(url != null && url.isHttps && uri?.host != null && uri.userInfo == null &&
        uri.host.equals(url.host, ignoreCase = true) && !isLocalOrPrivateHost(url.host.trimEnd('.'))) {
        "Нужна публичная HTTPS-ссылка без логина и пароля."
    }
    // OkHttp can use numeric addresses without consulting Dns.
    if (url.host.all { it.isDigit() || it == '.' }) {
        val parts = url.host.split('.')
        require(parts.size == 4 && parts.all { it.toIntOrNull()?.toString() == it && it.toInt() in 0..255 } &&
            isPublicAddress(InetAddress.getByAddress(ByteArray(4) { parts[it].toInt().toByte() }))) {
            "Недопустимый IP-адрес."
        }
    }
}

internal fun isPublicAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isSiteLocalAddress ||
        address.isLinkLocalAddress || address.isMulticastAddress) return false
    val bytes = address.address
    val first = bytes[0].toInt() and 255
    val second = bytes[1].toInt() and 255
    if (bytes.size == 16) return first in 0x20..0x3f && !(first == 0x20 && second == 2)
    return first in 1..223 && !(first == 100 && second in 64..127) &&
        !(first == 198 && second in 18..19)
}

internal fun OkHttpClient.Builder.publicHttps(): OkHttpClient.Builder =
    followRedirects(false).followSslRedirects(false)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                Dns.SYSTEM.lookup(hostname).filter(::isPublicAddress).ifEmpty {
                    throw UnknownHostException("Недоступный адрес источника.")
                }
        })
        .addInterceptor { chain ->
            val request = chain.request()
            try {
                requirePublicHttps(request.url.toString())
            } catch (_: IllegalArgumentException) {
                throw IOException("Недопустимый адрес источника.")
            }
            chain.proceed(request)
        }

// Limit the decoded stream too, including gzip and responses without Content-Length.
internal fun ResponseBody.requireWithin(limit: Long) {
    if (contentLength() > limit || source().request(limit + 1)) throw IOException("Слишком большой ответ.")
}

internal fun iconClient(): OkHttpClient = OkHttpClient.Builder().publicHttps()
    .callTimeout(15, TimeUnit.SECONDS)
    .addInterceptor { chain ->
        val response = chain.proceed(chain.request())
        try {
            response.body.requireWithin(ICON_BYTES)
            response
        } catch (e: IOException) {
            response.close()
            throw e
        }
    }
    .build()
