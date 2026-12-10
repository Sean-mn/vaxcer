package io.vaxcer.netty

import io.netty.handler.codec.http.HttpContentCompressor
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpResponse
import io.netty.handler.codec.compression.StandardCompressionOptions
import io.vaxcer.web.server.CompressionConfig

/** Compresses responses whose media type [CompressionConfig.compresses] accepts. Leaves an already encoded response unchanged. */
internal class ResponseCompressor(private val config: CompressionConfig) :
    HttpContentCompressor(config.minResponseSize, StandardCompressionOptions.gzip(), StandardCompressionOptions.deflate()) {
    override fun beginEncode(response: HttpResponse, acceptEncoding: String): Result? {
        if (response.headers().contains(HttpHeaderNames.CONTENT_ENCODING)) return null
        if (!config.compresses(response.headers().get(HttpHeaderNames.CONTENT_TYPE))) return null
        return super.beginEncode(response, acceptEncoding)
    }
}
