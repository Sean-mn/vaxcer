package io.vaxcer.core

/** Starts after the server binds. [stop] returns after in-flight work has been cleaned up. */
public interface ApplicationWorker {
    public fun start()
    /** Requests that the worker stop accepting new work and returns immediately. */
    public fun beginShutdown() {}
    public fun stop()
}
