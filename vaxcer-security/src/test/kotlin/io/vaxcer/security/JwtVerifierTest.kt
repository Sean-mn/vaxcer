package io.vaxcer.security

import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.Date
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JwtVerifierTest {
    private val settings = SecurityProperties("https://issuer.example", "orders", "https://issuer.example/keys")

    @Test
    fun `when an access token verifies then its subject scopes and roles form the principal`() = runBlocking {
        val verifier = JwtVerifier(settings, ImmutableJWKSet(JWKSet(key.toPublicJWK())))
        assertEquals(SecurityPrincipal("user", setOf("read", "write"), setOf("operator")), verifier.verify(token()))
    }

    @Test
    fun `when a token violates signature or claim requirements then verification rejects it`() = runBlocking {
        val verifier = JwtVerifier(settings, ImmutableJWKSet(JWKSet(key.toPublicJWK())))
        assertNull(verifier.verify(token(type = "JWT")))
        assertNull(verifier.verify(token(algorithm = JWSAlgorithm.PS256)))
        assertNull(verifier.verify(token { issuer("https://other.example") }))
        assertNull(verifier.verify(token { audience("other-api") }))
        assertNull(verifier.verify(token { expirationTime(null) }))
        assertNull(verifier.verify(token { expirationTime(Date(0)) }))
        assertNull(verifier.verify(token { notBeforeTime(Date.from(Instant.now().plusSeconds(3600))) }))
        val otherKeys = ImmutableJWKSet<SecurityContext>(JWKSet(RSAKeyGenerator(2048).generate().toPublicJWK()))
        assertNull(JwtVerifier(settings, otherKeys).verify(token()))
    }

    private fun token(
        type: String = "at+jwt",
        algorithm: JWSAlgorithm = JWSAlgorithm.RS256,
        configure: JWTClaimsSet.Builder.() -> Unit = {},
    ): String {
        val claims = JWTClaimsSet.Builder().issuer(settings.issuer).audience(settings.audience).subject("user")
            .expirationTime(Date.from(Instant.now().plusSeconds(3600)))
            .claim("scope", "read write").claim("roles", listOf("operator")).apply(configure).build()
        return SignedJWT(JWSHeader.Builder(algorithm).type(JOSEObjectType(type)).build(), claims)
            .apply { sign(RSASSASigner(key)) }.serialize()
    }

    private companion object {
        val key = RSAKeyGenerator(2048).generate()
    }
}
