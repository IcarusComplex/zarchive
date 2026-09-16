package data

import kotlin.test.*

/**
 * Several versions of one card can be pinned at once — up to the number of copies wanted — so a
 * playset can be assembled from specific printings rather than whichever four the optimizer liked.
 *
 * The rule under test: **every pinned version gets at least one copy** before any of them supplies a
 * second, then any quantity still outstanding is filled from the pinned listings cheapest-first.
 * The single-pin cases are here too, because the generalisation must not have changed any of them.
 */
class MultiPinTest {

    private fun result(
        card: String,
        store: String,
        price: Double?,
        title: String = card,
        available: Boolean? = true,
        stockQty: Int? = null,
        url: String = "https://example.com/$store/$card",
    ) = SearchResult(
        store = store, card = card, title = title, priceZar = price,
        available = available, url = url, note = "", stockQty = stockQty,
    )

    // ── one copy from each pinned version ────────────────────────────────────

    @Test fun `four pins for four copies buy one of each, whatever the prices`() {
        val versions = listOf(60.0, 10.0, 90.0, 30.0).mapIndexed { i, price ->
            result("Bolt", "Store$i", price, url = "https://example.com/v$i", stockQty = 4)
        }
        val plan = cheapestPlan(
            listOf("Bolt"), versions,
            pinnedListings = mapOf("Bolt" to versions.map { it.url }),
            quantities = mapOf("Bolt" to 4),
        )
        val lines = plan.storeOrders.flatMap { it.lines }
        assertEquals(4, lines.size, "one line per pinned version")
        assertTrue(lines.all { it.qty == 1 })
        assertEquals(versions.map { it.url }.toSet(), lines.map { it.listing.url }.toSet())
        // Not 4 x 10.0: the cheapest pinned version does NOT get to cover the whole playset.
        assertEquals(190.0, plan.grandTotal, 0.001)
        assertTrue(plan.uncoveredCards.isEmpty())
    }

    @Test fun `all three strategies deal one copy per pinned version`() {
        val versions = listOf(60.0, 10.0, 30.0).mapIndexed { i, price ->
            result("Bolt", "Store$i", price, url = "https://example.com/v$i", stockQty = 3)
        }
        val pins = mapOf("Bolt" to versions.map { it.url })
        val qty = mapOf("Bolt" to 3)
        for (plan in listOf(
            cheapestPlan(listOf("Bolt"), versions, pinnedListings = pins, quantities = qty),
            fewestStoresPlan(listOf("Bolt"), versions, pinnedListings = pins, quantities = qty),
            balancedPlan(listOf("Bolt"), versions, pinnedListings = pins, quantities = qty),
        )) {
            assertEquals(3, plan.itemCount)
            assertEquals(3, plan.storeCount, "each pinned version's store is forced open")
            assertEquals(100.0, plan.grandTotal, 0.001)
        }
    }

    @Test fun `spare quantity beyond the pins goes to the cheapest pinned version`() {
        val dear = result("Bolt", "StoreA", 90.0, url = "https://example.com/dear", stockQty = 4)
        val cheap = result("Bolt", "StoreB", 10.0, url = "https://example.com/cheap", stockQty = 4)
        val plan = cheapestPlan(
            listOf("Bolt"), listOf(dear, cheap),
            pinnedListings = mapOf("Bolt" to listOf(dear.url, cheap.url)),
            quantities = mapOf("Bolt" to 4),
        )
        val byUrl = plan.storeOrders.flatMap { it.lines }.associateBy { it.listing.url }
        assertEquals(1, byUrl.getValue(dear.url).qty, "the version you pinned still appears")
        assertEquals(3, byUrl.getValue(cheap.url).qty, "the remainder goes to the cheaper pin")
        assertEquals(120.0, plan.grandTotal, 0.001)
    }

    @Test fun `a pin is never taken from beyond its own stock`() {
        val a = result("Bolt", "StoreA", 10.0, url = "https://example.com/a", stockQty = 1)
        val b = result("Bolt", "StoreB", 20.0, url = "https://example.com/b", stockQty = 1)
        val plan = cheapestPlan(
            listOf("Bolt"), listOf(a, b),
            pinnedListings = mapOf("Bolt" to listOf(a.url, b.url)),
            quantities = mapOf("Bolt" to 4),
        )
        assertEquals(2, plan.itemCount)
        val shortfall = plan.uncoveredCards.single()
        assertEquals(ShortfallReason.PARTIAL, shortfall.reason)
        assertEquals(2, shortfall.found)
        assertEquals(4, shortfall.needed)
    }

    // ── the single-pin behaviour this generalises must be unchanged ──────────

    @Test fun `one pin on a four-in-stock listing still covers all four`() {
        val only = result("Bolt", "StoreA", 10.0, url = "https://example.com/only", stockQty = 4)
        val plan = cheapestPlan(
            listOf("Bolt"), listOf(only, result("Bolt", "StoreB", 5.0, stockQty = 4)),
            pinnedListings = mapOf("Bolt" to listOf(only.url)),
            quantities = mapOf("Bolt" to 4),
        )
        assertEquals(4, plan.storeOrders.single().lines.single().qty)
        assertEquals(40.0, plan.grandTotal, 0.001)
        assertTrue(plan.uncoveredCards.isEmpty())
    }

    @Test fun `losing every pin is PINNED_UNAVAILABLE, losing some is PARTIAL`() {
        val gone = result("Bolt", "StoreA", 10.0, url = "https://example.com/gone", available = false)
        val here = result("Bolt", "StoreB", 20.0, url = "https://example.com/here", stockQty = 1)
        val results = listOf(gone, here, result("Bolt", "StoreC", 1.0, stockQty = 9))

        val someLeft = cheapestPlan(
            listOf("Bolt"), results,
            pinnedListings = mapOf("Bolt" to listOf(gone.url, here.url)),
            quantities = mapOf("Bolt" to 2),
        )
        assertEquals(ShortfallReason.PARTIAL, someLeft.uncoveredCards.single().reason)

        val noneLeft = cheapestPlan(
            listOf("Bolt"), results,
            pinnedListings = mapOf("Bolt" to listOf(gone.url)),
            quantities = mapOf("Bolt" to 2),
        )
        assertTrue(noneLeft.storeOrders.isEmpty())
        assertEquals(ShortfallReason.PINNED_UNAVAILABLE, noneLeft.uncoveredCards.single().reason)
    }

    @Test fun `top-up fills what the pinned versions could not, and only then`() {
        val a = result("Bolt", "StoreA", 90.0, url = "https://example.com/a", stockQty = 1)
        val b = result("Bolt", "StoreB", 80.0, url = "https://example.com/b", stockQty = 1)
        val elsewhere = result("Bolt", "StoreC", 5.0, url = "https://example.com/c", stockQty = 9)
        val pins = mapOf("Bolt" to listOf(a.url, b.url))

        val off = cheapestPlan(listOf("Bolt"), listOf(a, b, elsewhere), pinnedListings = pins, quantities = mapOf("Bolt" to 4))
        assertEquals(2, off.itemCount, "a pin means source here only")

        val on = cheapestPlan(
            listOf("Bolt"), listOf(a, b, elsewhere),
            pinnedListings = pins, quantities = mapOf("Bolt" to 4), topUpPinnedShortfalls = true,
        )
        assertEquals(4, on.itemCount)
        val byUrl = on.storeOrders.flatMap { it.lines }.associateBy { it.listing.url }
        assertEquals(1, byUrl.getValue(a.url).qty)
        assertEquals(1, byUrl.getValue(b.url).qty)
        assertEquals(2, byUrl.getValue(elsewhere.url).qty)
    }

    // ── the stored shape ─────────────────────────────────────────────────────

    @Test fun `old one-pin-per-card JSON still reads, and writes back as a list`() {
        val json = kotlinx.serialization.json.Json
        // Every snapshot saved before multi-pin, plus anything an older build is still writing.
        assertEquals(
            mapOf("Bolt" to listOf("https://store/a")),
            json.decodePinnedListings("""{"Bolt":"https://store/a"}"""),
        )
        assertEquals(
            mapOf("Bolt" to listOf("https://store/a", "https://store/b")),
            json.decodePinnedListings("""{"Bolt":["https://store/a","https://store/b"]}"""),
        )
        // Null, blank and malformed lose the pins, never the whole snapshot.
        assertEquals(emptyMap(), json.decodePinnedListings(null))
        assertEquals(emptyMap(), json.decodePinnedListings(""))
        assertEquals(emptyMap(), json.decodePinnedListings("not json"))

        val pins = mapOf("Bolt" to listOf("https://store/a", "https://store/b"))
        assertEquals(pins, json.decodePinnedListings(json.encodePinnedListings(pins)))
    }
}
