package network

import com.sun.net.httpserver.HttpServer
import data.SearchResult
import data.currentStoreNames
import data.normalizeCardName
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MirageGamingSearchTest {
    /** Splits the payload in two: the site cuts its data at arbitrary points. */
    private fun page(data: String): String = data.chunked(data.length / 2 + 1)
        .joinToString("", "<html><body>", "</body></html>") { "<script>self.__next_f.push([1,${JsonPrimitive(it)}])</script>" }

    private fun tile(slug: String, name: String, prices: String) =
        """["$","${'$'}L10","id",{"href":"/products/$slug","children":[["$","${'$'}L11",null,{"src":"/x.jpg","alt":${JsonPrimitive(name)}}],$prices]}]"""

    private fun price(p: String, cls: String = "font-semibold") = """["$","span",null,{"className":"$cls","children":"$p"}]"""

    private fun count(n: String) = """{"className":"mb-6","children":"$n results for \"x\""}"""

    private fun search(card: String, qty: Int = 1, respond: (path: String, query: String) -> String): List<SearchResult> = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") {
            val html = respond(it.requestURI.path, it.requestURI.query.orEmpty()).toByteArray()
            it.sendResponseHeaders(200, html.size.toLong()); it.responseBody.use { o -> o.write(html) }
        }
        server.start()
        try {
            HttpClient(OkHttp).use { searchMirageGaming(it, "http://127.0.0.1:${server.address.port}", card, qty) }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `reads names, prices and sets, and skips other games`() {
        val results = search("Shock") { _, _ ->
            page(count("4") + tile("shock-aer", "Shock - Aether Revolt-(098)", price("R\u00a08,00")) +
                tile("shock-8ed", "Shock — 8th Edition — Common", price("R\u00a02\u00a0300,00", "line-through") + "," + price("R\u00a01\u00a0250,00")) +
                tile("shock-yugioh-yugioh-x", "Shock — Some Set — Common", price("R 5,00")) +
                tile("shock-2", "Shock - (Duel Overload) - (DUOV-EN003) - (Ultra Rare)", price("R 5,00")))
        }
        assertEquals(listOf(8.0, 1250.0), results.map { it.priceZar })
        assertEquals(listOf<String?>("Aether Revolt", "8th Edition"), results.map { it.setHint })
        assertTrue(results.all { normalizeCardName(it.title!!) == "Shock" && it.available == true })
        assertTrue(results[0].url.endsWith("/products/shock-aer"))
    }

    @Test
    fun `follows result pages`() {
        val results = search("Opt") { _, q ->
            val p = if ("page=2" in q) 2 else 1
            page(count("21") + tile("opt-$p", "Opt - Set $p-(001)", price("R 8,00")))
        }
        assertEquals(2, results.size)
    }

    @Test
    fun `looks up stock only when several copies are wanted`() {
        val respond = { path: String, _: String ->
            if (path == "/search") page(count("1").replace("results", "result") + tile("opt", "Opt - Dominaria-(060)", price("R 8,00")))
            else page(""""product":{"id":"a","stockQuantity":4,"inStock":true}""")
        }
        assertEquals(null, search("Opt", 1, respond).single().stockQty)
        assertEquals(4, search("Opt", 3, respond).single().stockQty)
    }

    @Test
    fun `no results is empty but an unreadable page is an error`() {
        assertEquals(emptyList(), search("Opt") { _, _ -> page(count("No")) })
        assertFailsWith<IllegalStateException> { search("Opt") { _, _ -> "<html><body>redesigned</body></html>" } }
    }

    @Test
    fun `titles without spaces around the hyphen split only at the searched name`() {
        assertEquals("Thousand-year storm - double masters-390-foil" to "double masters",
            mirageTitle("Thousand-Year Storm", "Thousand-year storm- double masters-390-foil"))
        assertEquals("Lim-Dûl's Vault - Alliances-(107)" to "Alliances", mirageTitle("Lim", "Lim-Dûl's Vault - Alliances-(107)"))
    }

    @Test
    fun `saved settings follow the store's new name`() {
        assertEquals(setOf("Mirage Gaming", "Dracoti"), currentStoreNames(listOf("Andres Side Hustle", "", "Dracoti")))
    }
}
