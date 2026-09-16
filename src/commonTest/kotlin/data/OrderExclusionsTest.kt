package data

import kotlin.test.*

/**
 * The two order-plan opt-outs: excluding a whole store ("don't order from here") and excluding one
 * listing ("not this version"). Both narrow what the plan may buy without touching the results, and
 * both have to leave [OrderShortfall.reason] telling the truth about *why* a card fell out -- the
 * thing that separates "you excluded it" from "nobody stocks it".
 */
class OrderExclusionsTest {

    // Note the explicit per-listing url: the sibling tests' default is per-store, which would make
    // one excluded URL silently cover every card at that store.
    private fun result(
        card: String,
        store: String,
        price: Double?,
        title: String = card,
        available: Boolean? = true,
        stockQty: Int? = null,
        url: String = "https://example.com/$store/$card",
        note: String = "",
    ) = SearchResult(
        store = store,
        card = card,
        title = title,
        priceZar = price,
        available = available,
        url = url,
        note = note,
        stockQty = stockQty,
    )

    // ── excluded stores ──────────────────────────────────────────────────────

    @Test fun `an excluded store is not bought from, and the card re-sources elsewhere`() {
        val results = listOf(
            result("Bolt", "StoreA", 10.0),
            result("Bolt", "StoreB", 12.0),
        )
        val plan = cheapestPlan(listOf("Bolt"), results, excludedStores = setOf("StoreA"))
        assertEquals(listOf("StoreB"), plan.storeOrders.map { it.store })
        assertEquals(12.0, plan.grandTotal, 0.001)
        assertTrue(plan.uncoveredCards.isEmpty())
    }

    @Test fun `all three strategies honour an excluded store`() {
        val results = listOf(
            result("Bolt", "StoreA", 10.0),
            result("Bolt", "StoreB", 12.0),
            result("Path", "StoreA", 20.0),
            result("Path", "StoreB", 25.0),
        )
        val cards = listOf("Bolt", "Path")
        val excluded = setOf("StoreA")
        for (plan in listOf(
            cheapestPlan(cards, results, excludedStores = excluded),
            fewestStoresPlan(cards, results, excludedStores = excluded),
            balancedPlan(cards, results, excludedStores = excluded),
        )) {
            assertEquals(listOf("StoreB"), plan.storeOrders.map { it.store })
            assertEquals(37.0, plan.grandTotal, 0.001)
        }
    }

    @Test fun `excluding a store drops its parcel from the delivery estimate`() {
        val results = listOf(
            result("Bolt", "StoreA", 10.0),
            result("Bolt", "StoreB", 12.0),
            result("Path", "StoreB", 20.0),
        )
        val cards = listOf("Bolt", "Path")
        val before = cheapestPlan(cards, results)
        val after = cheapestPlan(cards, results, excludedStores = setOf("StoreA"))
        assertEquals(2, before.storeCount)
        assertEquals(1, after.storeCount)
        assertEquals(before.deliveryTotal - DEFAULT_DELIVERY_ZAR, after.deliveryTotal, 0.001)
        // Cards cost more, parcels cost less -- the trade-off the user is excluding a store to see.
        assertTrue(after.grandTotal > before.grandTotal)
        assertTrue(after.allInTotal < before.allInTotal)
    }

    @Test fun `a card only sold by an excluded store is reported as EXCLUDED`() {
        val results = listOf(
            result("Bolt", "StoreA", 10.0),
            result("Path", "StoreB", 20.0),
        )
        val plan = cheapestPlan(listOf("Bolt", "Path"), results, excludedStores = setOf("StoreA"))
        val shortfall = plan.uncoveredCards.single()
        assertEquals("Bolt", shortfall.card)
        assertEquals(ShortfallReason.EXCLUDED, shortfall.reason)
        assertEquals("excluded from orders", shortfallReasonLabel(shortfall))
    }

    @Test fun `EXCLUDED wins over INCOMPLETE when an exclusion is what emptied the pool`() {
        // StoreB errored for this card *and* the only in-stock listing was excluded. "Re-run the
        // search" is the wrong advice: the exclusion is the whole explanation and is undoable now.
        val results = listOf(
            result("Bolt", "StoreA", 10.0),
            SearchResult(store = "StoreB", card = "Bolt", title = null, priceZar = null,
                available = null, url = "", note = "timed out", stockQty = null),
        )
        val plan = cheapestPlan(listOf("Bolt"), results, excludedStores = setOf("StoreA"))
        assertEquals(ShortfallReason.EXCLUDED, plan.uncoveredCards.single().reason)
    }

    // ── excluded listings ────────────────────────────────────────────────────

    @Test fun `an excluded listing falls through to the next cheapest version`() {
        val cheap = result("Bolt", "StoreA", 10.0, title = "Bolt (Retro Frame)", url = "https://example.com/StoreA/bolt-retro")
        val results = listOf(cheap, result("Bolt", "StoreA", 14.0), result("Bolt", "StoreB", 12.0))
        val plan = cheapestPlan(listOf("Bolt"), results, excludedListings = setOf(cheap.url))
        val line = plan.storeOrders.single().lines.single()
        assertEquals("StoreB", line.listing.store)
        assertEquals(12.0, plan.grandTotal, 0.001)
    }

    @Test fun `excluding one version leaves the store's other versions usable`() {
        val retro = result("Bolt", "StoreA", 10.0, title = "Bolt (Retro Frame)", url = "https://example.com/StoreA/bolt-retro")
        val plain = result("Bolt", "StoreA", 14.0)
        val plan = cheapestPlan(listOf("Bolt"), listOf(retro, plain), excludedListings = setOf(retro.url))
        assertEquals("StoreA", plan.storeOrders.single().store)
        assertEquals(14.0, plan.grandTotal, 0.001)
    }

    @Test fun `fewestStoresPlan and balancedPlan honour excluded listings too`() {
        val cheap = result("Bolt", "StoreA", 10.0, title = "Bolt (Retro Frame)", url = "https://example.com/StoreA/bolt-retro")
        val results = listOf(cheap, result("Bolt", "StoreB", 12.0), result("Path", "StoreB", 20.0))
        val cards = listOf("Bolt", "Path")
        for (plan in listOf(
            fewestStoresPlan(cards, results, excludedListings = setOf(cheap.url)),
            balancedPlan(cards, results, excludedListings = setOf(cheap.url)),
        )) {
            assertEquals(listOf("StoreB"), plan.storeOrders.map { it.store })
            assertEquals(32.0, plan.grandTotal, 0.001)
        }
    }

    @Test fun `a card whose every version is excluded is reported as EXCLUDED`() {
        val a = result("Bolt", "StoreA", 10.0)
        val b = result("Bolt", "StoreB", 12.0)
        val plan = cheapestPlan(listOf("Bolt"), listOf(a, b), excludedListings = setOf(a.url, b.url))
        assertEquals(ShortfallReason.EXCLUDED, plan.uncoveredCards.single().reason)
    }

    // ── exclusions vs pins ───────────────────────────────────────────────────

    @Test fun `a pin at an excluded store reads as EXCLUDED, not PINNED_UNAVAILABLE`() {
        val pinned = result("Bolt", "StoreA", 10.0)
        val results = listOf(pinned, result("Bolt", "StoreB", 12.0))
        val plan = cheapestPlan(
            listOf("Bolt"), results,
            pinnedListings = mapOf("Bolt" to listOf(pinned.url)),
            excludedStores = setOf("StoreA"),
        )
        assertTrue(plan.storeOrders.isEmpty(), "a pin means source here only -- not silently elsewhere")
        assertEquals(ShortfallReason.EXCLUDED, plan.uncoveredCards.single().reason)
    }

    @Test fun `a pin that is genuinely sold out still reads as PINNED_UNAVAILABLE`() {
        val results = listOf(result("Bolt", "StoreB", 12.0))
        val plan = cheapestPlan(
            listOf("Bolt"), results,
            pinnedListings = mapOf("Bolt" to listOf("https://example.com/StoreA/Bolt")),
            excludedStores = setOf("StoreC"),
        )
        assertEquals(ShortfallReason.PINNED_UNAVAILABLE, plan.uncoveredCards.single().reason)
    }

    @Test fun `topping up a pinned shortfall skips excluded listings`() {
        val pinned = result("Bolt", "StoreA", 10.0, stockQty = 1)
        val excluded = result("Bolt", "StoreB", 12.0, stockQty = 5)
        val allowed = result("Bolt", "StoreC", 30.0, stockQty = 5)
        val plan = cheapestPlan(
            listOf("Bolt"), listOf(pinned, excluded, allowed),
            pinnedListings = mapOf("Bolt" to listOf(pinned.url)),
            quantities = mapOf("Bolt" to 3),
            topUpPinnedShortfalls = true,
            excludedListings = setOf(excluded.url),
        )
        val stores = plan.storeOrders.flatMap { so -> so.lines.map { it.listing.store } }.toSet()
        assertEquals(setOf("StoreA", "StoreC"), stores)
        assertEquals(10.0 + 2 * 30.0, plan.grandTotal, 0.001)
    }

    // ── exclusions must not rewrite the other reasons ────────────────────────

    @Test fun `an unrelated exclusion leaves OUT_OF_STOCK and NOT_STOCKED alone`() {
        val results = listOf(
            result("Bolt", "StoreA", 10.0, available = false),
            result("Path", "StoreB", 20.0),
        )
        val plan = cheapestPlan(listOf("Bolt", "Ghost", "Path"), results, excludedStores = setOf("StoreB"))
        val byCard = plan.uncoveredCards.associateBy { it.card }
        assertEquals(ShortfallReason.OUT_OF_STOCK, byCard.getValue("Bolt").reason)
        assertEquals(ShortfallReason.NOT_STOCKED, byCard.getValue("Ghost").reason)
        assertEquals(ShortfallReason.EXCLUDED, byCard.getValue("Path").reason)
    }

    @Test fun `no exclusions means byte-for-byte the old plan`() {
        val results = listOf(
            result("Bolt", "StoreA", 10.0),
            result("Bolt", "StoreB", 12.0),
            result("Path", "StoreB", 20.0),
        )
        val cards = listOf("Bolt", "Path")
        assertEquals(cheapestPlan(cards, results), cheapestPlan(cards, results, excludedStores = emptySet(), excludedListings = emptySet()))
        assertEquals(fewestStoresPlan(cards, results), fewestStoresPlan(cards, results, excludedStores = emptySet()))
        assertEquals(balancedPlan(cards, results), balancedPlan(cards, results, excludedListings = emptySet()))
    }
}
