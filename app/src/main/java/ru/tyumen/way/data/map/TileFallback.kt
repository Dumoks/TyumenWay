package ru.tyumen.way.data.map

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** A separate deadline also bounds waits for a blocking system DNS lookup. */
internal class TileFallback(
    private val primary: Call.Factory = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 })
        .callTimeout(3, TimeUnit.SECONDS).build(),
    private val timeoutMs: Long = 3000,
) : Interceptor {
    private val tilePath = Regex("""/planet/[^/]+/(\d+/\d+/\d+)\.pbf""")

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        val xyz = tilePath.matchEntire(path)?.groupValues?.get(1)
        if (request.url.host != "tiles.openfreemap.org" || (xyz == null && path != "/planet"))
            return chain.proceed(request)
        fetch(request)?.let { return it }
        if (chain.call().isCanceled()) throw IOException("Canceled")
        if (xyz == null) {
            val json = """{"tilejson":"3.0.0","tiles":["https://tiles.versatiles.org/tiles/osm-vector/{z}/{x}/{y}"],"minzoom":0,"maxzoom":14}"""
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .header("Cache-Control", "max-age=60").code(200).message("OK")
                .body(json.toResponseBody("application/json".toMediaType())).build()
        }
        val alternative = Request.Builder()
            .url("https://tiles.versatiles.org/tiles/osm-vector/$xyz").build()
        return chain.proceed(alternative).newBuilder().request(request)
            .header("Cache-Control", "max-age=300").build()
    }

    private fun fetch(request: Request): Response? {
        val result = CompletableFuture<Response?>()
        val call = primary.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { result.complete(null) }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        val bytes = it.body.bytes()
                        val valid = it.code == 304 || (it.isSuccessful && bytes.isNotEmpty())
                        result.complete(if (valid) it.newBuilder()
                            .body(bytes.toResponseBody(it.body.contentType())).build() else null)
                    }
                } catch (_: IOException) {
                    result.complete(null)
                }
            }
        })
        return try {
            result.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            call.cancel()
            null
        } catch (e: InterruptedException) {
            call.cancel()
            Thread.currentThread().interrupt()
            throw IOException(e)
        } catch (e: ExecutionException) {
            throw IOException(e)
        }
    }
}
