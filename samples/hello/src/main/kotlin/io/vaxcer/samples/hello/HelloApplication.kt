package io.vaxcer.samples.hello

import io.vaxcer.runVaxcer
import io.vaxcer.web.http.HttpResponse

class HelloApplication

fun main() {
    // 포트 등 서버 설정은 application.toml에서 읽는다. 환경 변수 VAXCER_SERVER_PORT나 -Dvaxcer.server.port로 덮어쓸 수 있다.
    runVaxcer<HelloApplication> {
        // 컨트롤러와 함께 람다 라우트도 쓸 수 있다.
        routes {
            get("/health") { HttpResponse.ok("UP") }
        }
    }.awaitTermination()
}
