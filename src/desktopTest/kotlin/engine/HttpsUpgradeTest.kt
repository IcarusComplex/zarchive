package engine

import io.ktor.client.request.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertEquals

class HttpsUpgradeTest {
    @Test
    fun `an http store url is contacted over TLS`() = runBlocking {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 20_000
            val firstByte = async(Dispatchers.IO) { server.accept().use { it.getInputStream().read() } }
            val client = buildHttpClient(PerHostRateLimiter(emptyMap()))
            // The bare socket never answers the handshake, so the call itself is expected to fail.
            runCatching { client.get("http://127.0.0.1:${server.localPort}/") }
            assertEquals(0x16, firstByte.await(), "expected a TLS ClientHello, not a plain HTTP request")
            client.close()
        }
    }
}
