package io.vaxcer.web.routing

import io.vaxcer.web.http.HttpMethod
import java.util.EnumMap

/**
 * 세그먼트 트라이 기반 라우터.
 *
 * - 등록은 시작 시점에만 한다. 등록이 끝난 뒤의 [match] 는 여러 스레드에서 동시에 호출해도 안전하다.
 * - 같은 위치에서는 정적 세그먼트가 경로 변수보다 우선한다. 정적 경로가 막다른 길이면 경로 변수로 되돌아가 다시 찾는다.
 * - HEAD 핸들러가 없으면 GET 핸들러로 처리한다. 본문 제거는 전송 계층의 몫이다.
 */
public class Router {
    private val root = Node()
    private val registered = mutableListOf<Route>()

    public val routes: List<Route> get() = registered.toList()

    public fun add(method: HttpMethod, pattern: String, handler: RouteHandler): Route {
        val parsed = PathPattern.parse(pattern)
        var node = root
        for (segment in parsed.segments) {
            node = when (segment) {
                is PathPattern.Segment.Literal -> node.literals.getOrPut(segment.value) { Node() }
                is PathPattern.Segment.Variable -> {
                    val existing = node.variable
                    if (existing == null) {
                        Node().also { node.variable = it; node.variableName = segment.name }
                    } else {
                        check(node.variableName == segment.name) {
                            "같은 위치의 경로 변수 이름이 다릅니다: '{${node.variableName}}' 와 '{${segment.name}}' ($pattern)"
                        }
                        existing
                    }
                }
            }
        }
        val duplicate = node.routes[method]
        check(duplicate == null) { "이미 등록된 경로입니다: $method $pattern (기존: ${duplicate!!.pattern})" }
        val route = Route(method, parsed, handler)
        node.routes[method] = route
        registered += route
        return route
    }

    /** [rawPath] 는 쿼리 문자열을 뺀, 디코딩되지 않은 경로다. */
    public fun match(method: HttpMethod, rawPath: String): RouteMatch {
        val segments = PathPattern.splitPath(rawPath).map(PathDecoder::decode)
        val search = Search(method, segments)
        search.walk(root, 0)
        search.found?.let { return it }
        search.allowed?.let { return RouteMatch.MethodNotAllowed(it) }
        return RouteMatch.NotFound
    }

    private class Node {
        val literals = HashMap<String, Node>()
        var variable: Node? = null
        var variableName: String? = null
        val routes = EnumMap<HttpMethod, Route>(HttpMethod::class.java)

        fun routeFor(method: HttpMethod): Route? =
            routes[method] ?: if (method == HttpMethod.HEAD) routes[HttpMethod.GET] else null
    }

    private class Search(val method: HttpMethod, val segments: List<String>) {
        var found: RouteMatch.Found? = null
        var allowed: Set<HttpMethod>? = null
        private val values = ArrayList<String>()

        fun walk(node: Node, index: Int): Boolean {
            if (index == segments.size) {
                if (node.routes.isEmpty()) return false
                val route = node.routeFor(method)
                if (route == null) {
                    if (allowed == null) allowed = allowedMethods(node)
                    return false
                }
                found = RouteMatch.Found(route, route.pattern.variableNames.zip(values).toMap())
                return true
            }
            val segment = segments[index]
            node.literals[segment]?.let { if (walk(it, index + 1)) return true }
            val variable = node.variable ?: return false
            values += segment
            if (walk(variable, index + 1)) return true
            values.removeAt(values.lastIndex)
            return false
        }

        private fun allowedMethods(node: Node): Set<HttpMethod> {
            val methods = node.routes.keys.toMutableSet()
            if (HttpMethod.GET in methods) methods += HttpMethod.HEAD
            return methods
        }
    }
}

public class Route internal constructor(
    public val method: HttpMethod,
    public val pattern: PathPattern,
    public val handler: RouteHandler,
) {
    override fun toString(): String = "$method $pattern"
}

public sealed interface RouteMatch {
    public class Found(public val route: Route, public val pathVariables: Map<String, String>) : RouteMatch
    public data object NotFound : RouteMatch
    public class MethodNotAllowed(public val allowed: Set<HttpMethod>) : RouteMatch
}
