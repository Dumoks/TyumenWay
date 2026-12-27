package ru.tyumen.way.data.map

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class TileFallbackTest {
    private fun response(request: Request, code: Int) = Response.Builder().request(request)
        .protocol(Protocol.HTTP_1_1).code(code).message("OK")
        .body(request.url.toString().toResponseBody()).build()

    private fun load(path: String, status: Int, delay: Long = 0): String {
        val primary = OkHttpClient.Builder().addInterceptor {
            Thread.sleep(delay)
            response(it.request(), status)
        }.build()
        val client = OkHttpClient.Builder().addInterceptor(TileFallback(primary, 150))
            .addInterceptor { response(it.request(), 200) }.build()
        val request = Request.Builder().url("https://tiles.openfreemap.org/planet$path").build()
        return client.newCall(request).execute().use { it.body.string() }
    }

    @Test fun timeoutAndErrorsSelectEquivalentTileOrTileJson() {
        val path = "/edition/14/11174/5007.pbf"
        val backup = "https://tiles.versatiles.org/tiles/osm-vector/14/11174/5007"
        assertEquals(backup, load(path, 503))
        assertEquals(backup, load(path, 200, 400))
        assertTrue(load("", 502).contains("osm-vector/{z}/{x}/{y}"))
        assertTrue(load(path, 200).endsWith(path))
    }
}
