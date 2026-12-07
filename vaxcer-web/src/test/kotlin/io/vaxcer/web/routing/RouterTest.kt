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
    fun `matches literal paths and path variables`() {
        val router = Router()
        val users = router.add(GET, "/users", ok)
        val user = router.add(GET, "/users/{id}", ok)

        assertSame(users, assertIs<RouteMatch.Found>(router.match(GET, "/users")).route)
        val found = assertIs<RouteMatch.Found>(router.match(GET, "/users/42"))
        assertSame(user, found.route)
        assertEquals(mapOf("id" to "42"), found.pathVariables)
    }

    @Test
    fun `prefers literal segments over path variables`() {
        val router = Router()
        val me = router.add(GET, "/users/me", ok)
        router.add(GET, "/users/{id}", ok)

        assertSame(me, assertIs<RouteMatch.Found>(router.match(GET, "/users/me")).route)
    }

    @Test
    fun `backtracks to a variable when the literal branch has no match`() {
        val router = Router()
        router.add(GET, "/files/static/meta", ok)
        val byName = router.add(GET, "/files/{name}/raw", ok)

        val found = assertIs<RouteMatch.Found>(router.match(GET, "/files/static/raw"))
        assertSame(byName, found.route)
        assertEquals(mapOf("name" to "static"), found.pathVariables)
    }

    @Test
    fun `binds multiple path variables in order`() {
        val router = Router()
        router.add(GET, "/users/{userId}/posts/{postId}", ok)

        val found = assertIs<RouteMatch.Found>(router.match(GET, "/users/1/posts/2"))
        assertEquals(mapOf("userId" to "1", "postId" to "2"), found.pathVariables)
    }

    @Test
    fun `returns 405 and the allowed methods when the path matches`() {
        val router = Router()
        router.add(GET, "/users/me", ok)
        router.add(PUT, "/users/me", ok)
        router.add(POST, "/users/{id}", ok)

        val result = assertIs<RouteMatch.MethodNotAllowed>(router.match(DELETE, "/users/me"))
        assertEquals(setOf(GET, HEAD, PUT, POST), result.allowed)
    }

    @Test
    fun `returns 404 for an unknown path`() {
        val router = Router()
        router.add(GET, "/users/{id}", ok)

        assertEquals(RouteMatch.NotFound, router.match(GET, "/users"))
        assertEquals(RouteMatch.NotFound, router.match(GET, "/users/1/extra"))
    }

    @Test
    fun `falls back to GET for HEAD requests`() {
        val router = Router()
        val get = router.add(GET, "/users", ok)

        assertSame(get, assertIs<RouteMatch.Found>(router.match(HEAD, "/users")).route)
    }

    @Test
    fun `decodes path variables and keeps encoded slashes in a segment`() {
        val router = Router()
        router.add(GET, "/files/{name}", ok)

        val found = assertIs<RouteMatch.Found>(router.match(GET, "/files/a%2Fb%20c+d"))
        assertEquals("a/b c+d", found.pathVariables["name"])
        assertEquals(mapOf("name" to "\uD55C\uAE00"), assertIs<RouteMatch.Found>(router.match(GET, "/files/%ED%95%9C%EA%B8%80")).pathVariables)
    }

    @Test
    fun `rejects invalid percent encoding with InvalidPathException`() {
        val router = Router()
        router.add(GET, "/files/{name}", ok)

        assertFailsWith<InvalidPathException> { router.match(GET, "/files/%zz") }
        assertFailsWith<InvalidPathException> { router.match(GET, "/files/%ff") }
    }

    @Test
    fun `ignores trailing slashes and empty segments`() {
        val router = Router()
        router.add(GET, "/users", ok)

        assertIs<RouteMatch.Found>(router.match(GET, "/users/"))
        assertIs<RouteMatch.Found>(router.match(GET, "//users"))
    }

    @Test
    fun `rejects duplicate routes and conflicting variable names at startup`() {
        val router = Router()
        router.add(GET, "/users/{id}", ok)

        assertFailsWith<IllegalStateException> { router.add(GET, "/users/{id}", ok) }
        assertFailsWith<IllegalStateException> { router.add(DELETE, "/users/{userId}", ok) }
    }

    @Test
    fun `rejects invalid patterns`() {
        assertFailsWith<IllegalArgumentException> { PathPattern.parse("users") }
        assertFailsWith<IllegalArgumentException> { PathPattern.parse("/users/a{id}") }
        assertFailsWith<IllegalArgumentException> { PathPattern.parse("/users/{1id}") }
        assertFailsWith<IllegalArgumentException> { PathPattern.parse("/a/{id}/b/{id}") }
    }

    @Test
    fun `joins paths with the DSL prefix`() {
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
