package network

import com.sun.net.httpserver.HttpServer
import data.SearchResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A search with one match lands on the product page, which also lists related products. */
class WooProductPageTest {
    private fun search(summary: String): SearchResult = runBlocking {
        val html = """
            <html><head><link rel="canonical" href="https://shop.example/product/twinflame-tyrant/"></head><body>
            <div id="product-496511" class="product type-product">
              <div class="summary entry-summary"><h1 class="product_title">Twinflame Tyrant (Promo Pack)</h1>$summary</div>
              <section class="related products"><ul><li class="product post-470076">
                <span class="price"><del>R10.00</del> <ins>R8.50</ins></span>
                <p class="stock out-of-stock">Out of stock</p>
                <a class="button" data-product_id="470076">Add to cart</a>
              </li></ul></section>
            </div></body></html>
        """.toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { it.sendResponseHeaders(200, html.size.toLong()); it.responseBody.use { o -> o.write(html) } }
        server.start()
        try {
            HttpClient(OkHttp).use { searchWooCommerce(it, "http://127.0.0.1:${server.address.port}", "twinflame tyrant").single() }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `a related product on sale does not lend its price, stock or id`() {
        val r = search("""<p class="price">R680.00</p>""")
        assertEquals(680.0, r.priceZar)
        assertEquals(496511L, r.variantId)
        assertEquals(true, r.available)
    }

    @Test
    fun `the main product's own sale price is still used`() {
        val r = search("""<p class="price"><del>R680.00</del> <ins>R600.00</ins></p><button name="add-to-cart" value="496511">Add</button>""")
        assertEquals(600.0, r.priceZar)
        assertEquals(496511L, r.variantId)
    }

    @Test
    fun `no price on the main product stays unpriced`() {
        assertNull(search("""<p class="price"><a href="/my-account/">Log in to view pricing</a></p>""").priceZar)
    }
}
