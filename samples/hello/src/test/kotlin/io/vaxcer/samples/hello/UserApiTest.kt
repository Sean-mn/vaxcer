package io.vaxcer.samples.hello

import io.vaxcer.test.TestClient
import io.vaxcer.test.VaxcerTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

@VaxcerTest(HelloApplication::class)
class UserApiTest(private val client: TestClient, private val users: UserRepository) {
    @Test
    fun `사용자를 만들고 조회한다`() {
        val created = client.post("/users", CreateUserRequest("kim"))
            .expectStatus(201)
            .expectJson("/name", "kim")
            .body<User>()

        client.get("/users/${created.id}").expectStatus(200).expectBody(created)
    }

    @Test
    fun `없는 사용자는 404`() {
        client.get("/users/9999").expectStatus(404)
    }

    @Test
    fun `저장소 빈을 직접 받아 상태를 확인한다`() {
        client.post("/users", CreateUserRequest("lee")).expectStatus(201)
        val names = kotlinx.coroutines.runBlocking { users.findAll(100).map { it.name } }
        assertEquals(true, "lee" in names)
    }
}
