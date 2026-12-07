package io.vaxcer.web.server

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** HTTP server transport interface. The default implementation uses Netty. */
public interface HttpServer {
    /** The bound port. Reading before startup throws. When the configured port is 0, the OS selects an available port. */
    public val port: Int

    public val isRunning: Boolean

    public fun start(): HttpServer

    /** Stops accepting new connections and waits up to [gracePeriod] for active requests to finish before shutdown. */
    public fun stop(gracePeriod: Duration = 10.seconds)

    /** Blocks the calling thread until the server stops. Use this in the main function. */
    public fun awaitTermination()
}

/** Socket I/O transport. Native transports require the matching platform-specific Netty dependency. */
public enum class Transport {
    /** Tries epoll on Linux, kqueue on macOS/BSD, then NIO. Select io_uring explicitly. */
    AUTO,
    NIO,
    EPOLL,
    KQUEUE,
    IO_URING,
}

public class ServerConfig(
    public val host: String = "0.0.0.0",
    public val port: Int = 8080,
    /** Zero uses the transport default, usually twice the number of CPU cores. */
    public val ioThreads: Int = 0,
    public val maxContentLength: Int = 10 * 1024 * 1024,
    public val maxInitialLineLength: Int = 4096,
    public val maxHeaderSize: Int = 8192,
    public val installShutdownHook: Boolean = true,
    /**
     * Logs a warning and stack trace when a block of code runs on the event loop longer than this threshold. Null disables detection.
     * Measures execution time only, so high load alone does not trigger a warning.
     */
    public val blockedThreadThreshold: Duration? = 200.milliseconds,
    public val transport: Transport = Transport.AUTO,
    /** Maximum streaming request body size in bytes. A negative value disables this limit. Buffered routes use [maxContentLength]. */
    public val maxStreamingContentLength: Long = -1,
) {
    init {
        require(port in 0..65535) { "Invalid port: $port" }
        require(ioThreads >= 0) { "ioThreads must be nonnegative: $ioThreads" }
        require(maxContentLength > 0) { "maxContentLength must be positive: $maxContentLength" }
    }
}
