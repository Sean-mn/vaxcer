package io.vaxcer.web.routing

import io.vaxcer.web.http.HttpMethod.DELETE
import io.vaxcer.web.http.HttpMethod.GET
import io.vaxcer.web.http.HttpMethod.HEAD
import io.vaxcer.web.http.HttpMethod.POST
import io.vaxcer.web.http.HttpMethod.PUT
import io.vaxcer.web.http.HttpResponse
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

class RouterTest {
    private val ok = RouteHandler { HttpResponse.ok("") }

    @Test
    fun `정적 경로와 경로 변수를 매칭한다`() {
        val router = Router()
        val users = router.add(GET, "/users", ok)
        val user = router.add(GET, "/users/{id}", ok)

        assertSame(users, assertIs<RouteMatch.Found>(router.match(GET, "/users")).route)
        val found = assertIs<RouteMatch.Found>(router.match(GET, "/users/42"))
        assertSame(user, found.route)
        assertEquals(mapOf("id" to "42"), found.pathVariables)
    }

    @Test
    fun `정적 세그먼트가 경로 변수보다 우선한다`() {
        val router = Router()
        val me = router.add(GET, "/users/me", ok)
        router.add(GET, "/users/{id}", ok)

        assertSame(me, assertIs<RouteMatch.Found>(router.match(GET, "/users/me")).route)
    }

    @Test
    fun `정적 경로가 막다른 길이면 경로 변수로 되돌아간다`() {
        val router = Router()
        router.add(GET, "/files/static/meta", ok)
        val byName = router.add(GET, "/files/{name}/raw", ok)

        val found = assertIs<RouteMatch.Found>(router.match(GET, "/files/static/raw"))
        assertSame(byName, found.route)
        assertEquals(mapOf("name" to "static"), found.pathVariables)
    }

    @Test
    fun `여러 경로 변수를 순서대로 채운다`() {
        val router = Router()
        router.add(GET, "/users/{userId}/posts/{postId}", ok)

        val found = assertIs<RouteMatch.Found>(router.match(GET, "/users/1/posts/2"))
        assertEquals(mapOf("userId" to "1", "postId" to "2"), found.pathVariables)
    }

    @Test
    fun `경로가 있지만 메서드가 없으면 405 와 허용 메서드를 돌려준다`() {
        val router = Router()
        router.add(GET, "/users/me", ok)
        router.add(PUT, "/users/me", ok)
        router.add(POST, "/users/{id}", ok)

        val result = assertIs<RouteMatch.MethodNotAllowed>(router.match(DELETE, "/users/me"))
        assertEquals(setOf(GET, HEAD, PUT, POST), result.allowed)
    }

    @Test
    fun `경로가 없으면 404`() {
        val router = Router()
        router.add(GET, "/users/{id}", ok)

        assertEquals(RouteMatch.NotFound, router.match(GET, "/users"))
        assertEquals(RouteMatch.NotFound, router.match(GET, "/users/1/extra"))
    }

    @Test
    fun `HEAD 는 GET 핸들러로 처리한다`() {
        val router = Router()
        val get = router.add(GET, "/users", ok)

        assertSame(get, assertIs<RouteMatch.Found>(router.match(HEAD, "/users")).route)
    }

    @Test
    fun `경로 변수는 디코딩하고 인코딩된 슬래시를 구분자로 보지 않는다`() {
        val router = Router()
        router.add(GET, "/files/{name}", ok)

        val found = assertIs<RouteMatch.Found>(router.match(GET, "/files/a%2Fb%20c+d"))
        assertEquals("a/b c+d", found.pathVariables["name"])
        assertEquals(mapOf("name" to "한글"), assertIs<RouteMatch.Found>(router.match(GET, "/files/%ED%95%9C%EA%B8%80")).pathVariables)
    }

    @Test
    fun `잘못된 퍼센트 인코딩은 InvalidPathException`() {
        val router = Router()
        router.add(GET, "/files/{name}", ok)

        assertFailsWith<InvalidPathException> { router.match(GET, "/files/%zz") }
        assertFailsWith<InvalidPathException> { router.match(GET, "/files/%ff") }
    }

    @Test
    fun `끝 슬래시와 빈 세그먼트는 무시한다`() {
        val router = Router()
        router.add(GET, "/users", ok)

        assertIs<RouteMatch.Found>(router.match(GET, "/users/"))
        assertIs<RouteMatch.Found>(router.match(GET, "//users"))
    }

    @Test
    fun `중복 등록과 이름이 다른 경로 변수 충돌은 시작 시점에 실패한다`() {
        val router = Router()
        router.add(GET, "/users/{id}", ok)

        assertFailsWith<IllegalStateException> { router.add(GET, "/users/{id}", ok) }
        assertFailsWith<IllegalStateException> { router.add(DELETE, "/users/{userId}", ok) }
    }

    @Test
    fun `잘못된 패턴은 거부한다`() {
        assertFailsWith<IllegalArgumentException> { PathPattern.parse("users") }
        assertFailsWith<IllegalArgumentException> { PathPattern.parse("/users/a{id}") }
        assertFailsWith<IllegalArgumentException> { PathPattern.parse("/users/{1id}") }
        assertFailsWith<IllegalArgumentException> { PathPattern.parse("/a/{id}/b/{id}") }
    }

    @Test
    fun `DSL prefix 는 경로를 이어 붙인다`() {
        val router = Router().routes {
            prefix("/api") {
                prefix("v1/") {
                    get("/users") { HttpResponse.ok("") }
                }
            }
        }
        assertIs<RouteMatch.Found>(router.match(GET, "/api/v1/users"))
    }
}
