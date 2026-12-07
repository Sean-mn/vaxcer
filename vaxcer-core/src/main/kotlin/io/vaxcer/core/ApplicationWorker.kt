package io.vaxcer.core

/** 서버가 바인딩된 뒤 시작한다. stop은 처리 중인 작업을 정리한 뒤 반환한다. */
public interface ApplicationWorker {
    public fun start()
    /** 새 작업의 수신 중단을 요청하고 즉시 반환한다. */
    public fun beginShutdown() {}
    public fun stop()
}
