package io.vaxcer.web.routing

/**
 * `/users/{id}/posts` 같은 경로 패턴.
 *
 * 세그먼트는 정적 문자열이거나 `{name}` 형태의 경로 변수 하나다.
 * `a{b}` 처럼 섞인 세그먼트는 허용하지 않는다.
 */
public class PathPattern private constructor(
    public val raw: String,
    internal val segments: List<Segment>,
) {
    public val variableNames: List<String> get() = segments.filterIsInstance<Segment.Variable>().map { it.name }

    override fun toString(): String = raw

    internal sealed interface Segment {
        data class Literal(val value: String) : Segment
        data class Variable(val name: String) : Segment
    }

    public companion object {
        private val VARIABLE_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")

        public fun parse(pattern: String): PathPattern {
            require(pattern.startsWith("/")) { "경로 패턴은 '/' 로 시작해야 합니다: '$pattern'" }
            val segments = splitPath(pattern).map { parseSegment(it, pattern) }
            val duplicated = segments.filterIsInstance<Segment.Variable>()
                .groupBy { it.name }.filterValues { it.size > 1 }.keys
            require(duplicated.isEmpty()) { "경로 변수 이름이 중복됩니다 $duplicated: '$pattern'" }
            return PathPattern(pattern, segments)
        }

        private fun parseSegment(segment: String, pattern: String): Segment {
            if (segment.startsWith("{") && segment.endsWith("}")) {
                val name = segment.substring(1, segment.length - 1)
                require(VARIABLE_NAME.matches(name)) { "잘못된 경로 변수 이름 '$name': '$pattern'" }
                return Segment.Variable(name)
            }
            require('{' !in segment && '}' !in segment) {
                "세그먼트 하나에 경로 변수와 문자열을 섞을 수 없습니다 '$segment': '$pattern'"
            }
            return Segment.Literal(PathDecoder.decode(segment))
        }

        /** 빈 세그먼트는 무시한다. 따라서 `/a/`, `/a`, `//a` 는 같은 경로다. */
        internal fun splitPath(path: String): List<String> = path.split('/').filter { it.isNotEmpty() }
    }
}
