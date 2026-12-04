package io.vaxcer.runtime

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/**
 * 블로킹 코드를 이벤트루프 밖으로 넘기기 위한 디스패처.
 *
 * 이벤트루프 스레드에서 블로킹 호출을 하면 그 루프에 붙은 모든 커넥션이 멈춘다.
 * `@Blocking` 핸들러와 [blocking] 블록은 이 디스패처에서 실행된다.
 */
public object BlockingDispatcher {
    public const val DEFAULT_PARALLELISM: Int = 64

    @Volatile
    public var dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(DEFAULT_PARALLELISM)
        private set

    /** 애플리케이션 시작 시 한 번만 호출한다. */
    public fun configure(parallelism: Int) {
        require(parallelism > 0) { "parallelism 은 1 이상이어야 합니다: $parallelism" }
        dispatcher = Dispatchers.IO.limitedParallelism(parallelism)
    }
}

/** [block] 을 블로킹 전용 워커 풀에서 실행하고 결과를 돌려준다. */
public suspend fun <T> blocking(block: () -> T): T =
    withContext(BlockingDispatcher.dispatcher) { block() }
