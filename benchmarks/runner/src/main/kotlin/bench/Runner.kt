package bench

import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.time.LocalDate
import java.util.Locale

data class Target(val name: String, val app: String)
data class Scenario(val name: String, val path: String, val connections: Int)
data class Row(val target: String, val scenario: Scenario, val result: LoadResult, val cpuMicrosPerRequest: Double)

private val TARGETS = listOf(
    Target("vaxcer", "vaxcer-app"),
    Target("Ktor (Netty)", "ktor-app"),
    Target("Spring WebFlux", "webflux-app"),
)

private val SCENARIOS = listOf(
    Scenario("plaintext", "/plaintext", 128),
    Scenario("json", "/json", 128),
    Scenario("path+query+json", "/users/42?q=hello", 128),
    Scenario("delay 10ms (suspend)", "/delay", 1000),
)

/**
 * 인자: `--duration 10 --warmup 5 --threads 4 --targets vaxcer,ktor --out docs/reference/benchmarks.md`
 */
fun main(args: Array<String>) {
    val options = args.toList().chunked(2).associate { (k, v) -> k.removePrefix("--") to v }
    val duration = options["duration"]?.toInt() ?: 10
    val warmup = options["warmup"]?.toInt() ?: 5
    val threads = options["threads"]?.toInt() ?: 6
    val selected = options["targets"]?.split(",")?.map { it.lowercase() }
    val out = File(options["out"] ?: "docs/reference/benchmarks.md")
    val targets = TARGETS.filter { t -> selected == null || selected.any { t.name.lowercase().startsWith(it) } }

    val rows = mutableListOf<Row>()
    val startup = mutableMapOf<String, Long>()
    val memory = mutableMapOf<String, Long>()
    LoadGenerator(threads).use { load ->
        for (target in targets) {
            val port = ServerSocket(0).use { it.localPort }
            val script = File("benchmarks/${target.app}/build/install/${target.app}/bin/${target.app}")
            require(script.exists()) { "$script 이 없습니다. ./gradlew :benchmarks:runner:bench 로 실행하세요" }
            val began = System.nanoTime()
            val process = ProcessBuilder(script.absolutePath)
                .apply {
                    environment()["PORT"] = port.toString()
                    environment()["JAVA_HOME"] = System.getProperty("java.home")
                    environment()["JAVA_OPTS"] = "-Xms1g -Xmx1g"
                }
                .redirectErrorStream(true)
                .redirectOutput(File("build/bench-${target.app}.log").apply { parentFile.mkdirs() })
                .start()
            try {
                waitUntilUp(port)
                startup[target.name] = (System.nanoTime() - began) / 1_000_000
                println("== ${target.name} (port $port, 기동 ${startup[target.name]}ms)")
                for (scenario in SCENARIOS) {
                    load.run("127.0.0.1", port, scenario.path, scenario.connections, warmup)
                    val cpuBefore = cpuSeconds(process.pid())
                    val result = load.run("127.0.0.1", port, scenario.path, scenario.connections, duration)
                    val cpuPerRequest = (cpuSeconds(process.pid()) - cpuBefore) * 1e6 / result.requests
                    rows += Row(target.name, scenario, result, cpuPerRequest)
                    println(String.format(Locale.ROOT, "  %-22s %10.0f req/s  p50 %6.2fms  p99 %7.2fms  p99.9 %7.2fms  cpu %5.1fus/req  errors %d",
                        scenario.name, result.rps, result.latency.percentile(0.5), result.latency.percentile(0.99),
                        result.latency.percentile(0.999), cpuPerRequest, result.errors))
                    result.errorCauses.forEach { (cause, n) -> println("      오류 ${n}건: $cause") }
                }
                memory[target.name] = rssKb(process.pid())
            } finally {
                process.destroy()
                process.waitFor()
            }
        }
    }
    out.parentFile?.mkdirs()
    out.writeText(report(rows, startup, memory, duration, warmup, threads))
    println("결과: ${out.path}")
}

private fun waitUntilUp(port: Int) {
    val deadline = System.nanoTime() + 60_000_000_000L
    while (System.nanoTime() < deadline) {
        try {
            val connection = URI.create("http://127.0.0.1:$port/plaintext").toURL().openConnection() as HttpURLConnection
            connection.connectTimeout = 200
            if (connection.responseCode == 200) return
        } catch (_: Exception) {
        }
        Thread.sleep(50)
    }
    error("서버가 60초 안에 뜨지 않았습니다 (port $port)")
}

/** 프로세스가 지금까지 쓴 CPU 시간 (user + sys), 초. `ps -o time=` 형식: [[dd-]hh:]mm:ss.ss */
private fun cpuSeconds(pid: Long): Double {
    val text = ProcessBuilder("ps", "-o", "time=", "-p", pid.toString()).start().inputStream.bufferedReader().readText().trim()
    val (days, rest) = if ("-" in text) text.substringBefore("-").toDouble() to text.substringAfter("-") else 0.0 to text
    return rest.split(":").fold(0.0) { acc, part -> acc * 60 + part.toDouble() } + days * 86_400
}

private fun rssKb(pid: Long): Long =
    ProcessBuilder("ps", "-o", "rss=", "-p", pid.toString()).start().inputStream.bufferedReader().readText().trim().toLongOrNull() ?: 0

private fun command(vararg cmd: String): String =
    runCatching { ProcessBuilder(*cmd).redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim() }.getOrDefault("?")

private fun report(rows: List<Row>, startup: Map<String, Long>, memory: Map<String, Long>, duration: Int, warmup: Int, threads: Int): String {
    val cpu = command("sysctl", "-n", "machdep.cpu.brand_string").ifEmpty { System.getProperty("os.arch") }
    val cores = Runtime.getRuntime().availableProcessors()
    val sb = StringBuilder()
    sb.appendLine("---")
    sb.appendLine("description: vaxcer, Ktor, Spring WebFlux 처리량과 서버 CPU 비교")
    sb.appendLine("---")
    sb.appendLine()
    sb.appendLine("# 벤치마크")
    sb.appendLine()
    sb.appendLine("`./gradlew :benchmarks:runner:bench` 로 다시 만들 수 있습니다. 측정일 ${LocalDate.now()}.")
    sb.appendLine()
    sb.appendLine("- 환경: $cpu ($cores 코어), ${System.getProperty("os.name")} ${System.getProperty("os.version")}, JDK ${System.getProperty("java.version")}")
    sb.appendLine("- 서버 JVM: `-Xms1g -Xmx1g`, 나머지는 각 프레임워크 기본값. 부하 생성기와 서버가 같은 머신에서 돕니다 (CPU 를 나눠 씁니다)")
    sb.appendLine("- 부하: 자체 Netty 클라이언트 ($threads 스레드), keep-alive 연결마다 응답을 받으면 다음 요청 (closed-loop), 워밍업 ${warmup}s 후 ${duration}s 측정")
    sb.appendLine("- 각 앱은 그 프레임워크의 관용적인 방식으로 작성: vaxcer 와 WebFlux 는 어노테이션 컨트롤러, Ktor 는 라우팅 DSL. JSON 은 모두 Jackson")
    sb.appendLine("- Ktor 의 JSON 시나리오는 `ContentNegotiation` + Jackson 조합으로 측정했습니다. Ktor 에서 관용적인 kotlinx.serialization 을 쓰면 결과가 다를 수 있고, 차이의 원인은 조사하지 않았습니다")
    sb.appendLine("- 서버 CPU / 요청: 측정 구간 동안 서버 프로세스가 쓴 CPU 시간(user+sys, GC 포함)을 처리한 요청 수로 나눈 값. 같은 머신에서는 req/s 가 부하 생성기에 막히기 쉬우므로 이 값이 서버 효율을 더 잘 보여줍니다")
    sb.appendLine()
    for (scenario in SCENARIOS) {
        sb.appendLine("## ${scenario.name} (`GET ${scenario.path}`, 연결 ${scenario.connections})")
        sb.appendLine()
        sb.appendLine("| 프레임워크 | req/s | p50 | p99 | p99.9 | 서버 CPU / 요청 | 오류 |")
        sb.appendLine("|---|---:|---:|---:|---:|---:|---:|")
        for (row in rows.filter { it.scenario == scenario }) {
            val r = row.result
            sb.appendLine(String.format(Locale.ROOT, "| %s | %,.0f | %.2f ms | %.2f ms | %.2f ms | %.1f µs | %d |",
                row.target, r.rps, r.latency.percentile(0.5), r.latency.percentile(0.99), r.latency.percentile(0.999), row.cpuMicrosPerRequest, r.errors))
        }
        sb.appendLine()
    }
    sb.appendLine("## 기동 시간과 메모리")
    sb.appendLine()
    sb.appendLine("| 프레임워크 | 첫 응답까지 | 측정 후 RSS |")
    sb.appendLine("|---|---:|---:|")
    for (name in startup.keys) {
        sb.appendLine("| $name | ${startup[name]} ms | ${(memory[name] ?: 0) / 1024} MB |")
    }
    sb.appendLine()
    sb.appendLine("기동 시간은 프로세스 시작부터 첫 200 응답까지(JVM 기동 포함)입니다.")
    return sb.toString()
}
