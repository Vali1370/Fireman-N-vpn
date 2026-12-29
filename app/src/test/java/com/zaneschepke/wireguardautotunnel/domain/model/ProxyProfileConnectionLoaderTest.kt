package com.zaneschepke.wireguardautotunnel.domain.model

import com.zaneschepke.wireguardautotunnel.domain.repository.ProxyProfileRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProxyProfileConnectionLoaderTest {
    private val validLink =
        "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?security=tls"

    @Test
    fun loadsEnabledProfileIntoValidatedConnectionInput() = runBlocking {
        val profile =
            ProxyProfile(
                id = "profile-1",
                name = "Primary",
                protocol = ProxyProtocol.VLESS,
                configuration = validLink,
                endpointHost = "edge.example",
                endpointPort = 443,
            )
        val result = ProxyProfileConnectionLoader(FakeRepository(profile)).load(profile.id)

        assertEquals(ProxyProtocol.VLESS, result.protocol)
        assertEquals("edge.example", result.server)
        assertEquals(443, result.port)
    }

    @Test
    fun rejectsDisabledProfile() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                val profile =
                    ProxyProfile(
                        id = "profile-1",
                        name = "Disabled",
                        protocol = ProxyProtocol.VLESS,
                        configuration = validLink,
                        enabled = false,
                    )
                ProxyProfileConnectionLoader(FakeRepository(profile)).load(profile.id)
            }
        }
    }

    @Test
    fun rejectsStoredProtocolMismatch() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                val profile =
                    ProxyProfile(
                        id = "profile-1",
                        name = "Mismatch",
                        protocol = ProxyProtocol.TROJAN,
                        configuration = validLink,
                    )
                ProxyProfileConnectionLoader(FakeRepository(profile)).load(profile.id)
            }
        }
    }

    @Test
    fun rejectsStoredEndpointMismatch() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                val profile =
                    ProxyProfile(
                        id = "profile-1",
                        name = "Mismatch",
                        protocol = ProxyProtocol.VLESS,
                        configuration = validLink,
                        endpointHost = "other.example",
                        endpointPort = 443,
                    )
                ProxyProfileConnectionLoader(FakeRepository(profile)).load(profile.id)
            }
        }
    }

    @Test
    fun rejectsUnknownProfile() {
        assertThrows(NoSuchElementException::class.java) {
            runBlocking {
                ProxyProfileConnectionLoader(FakeRepository(null)).load("missing")
            }
        }
    }

    private class FakeRepository(
        private val profile: ProxyProfile?,
    ) : ProxyProfileRepository {
        override val profiles: Flow<List<ProxyProfile>> = emptyFlow()

        override suspend fun getById(id: String): ProxyProfile? =
            profile?.takeIf { it.id == id }

        override suspend fun save(profile: ProxyProfile) = Unit

        override suspend fun delete(id: String) = Unit

        override suspend fun setEnabled(id: String, enabled: Boolean) = Unit

        override suspend fun updatePositions(orderedIds: List<String>) = Unit
    }
}
