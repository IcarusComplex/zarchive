package network

import data.Platform
import data.PlatformPaths
import data.SearchResult
import data.isRelevant
import data.parsePrice
import data.preferExactMatches
import engine.CART_MUTATION_ATTR
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.*
import org.jsoup.Jsoup
import java.net.URI
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val IS_DEBUG = System.getProperty("mtg.debug") == "true"
private val DEBUG_DIR by lazy { PlatformPaths.debugDumpDir }

// Matches WooCommerce's core low-stock-threshold wording, e.g. "Only 2 left in stock".
private val WOOCOMMERCE_STOCK_QTY_RE = Regex("""(?i)only\s+(\d+)\s+left""")

// [url] is the specific request that got the 429 (e.g. "https://store.co.za/search/suggest.json"
// or ".../cart/add.js") and [detail] is its full response (status/headers/body, truncated) --
// surfaced through withRetry's onCfBlocked so the persisted error-log entry (Diagnostics dialog)
// carries real evidence (cf-ray, retry-after, the actual challenge/error body), not just a generic
// "Cloudflare challenge" message and which store.
class CloudflareBlockedException(val url: String? = null, val detail: String? = null) :
    Exception("Cloudflare challenge — store skipped")

// Generic non-2xx, non-429 HTTP failure, carrying the same response detail as
// CloudflareBlockedException so the persisted error log has real evidence for these too.
class HttpStatusException(val status: Int, val url: String, val detail: String) : Exception("HTTP $status")

private suspend fun checkStatus(response: HttpResponse) {
    when (response.status.value) {
        429 -> {
            if (IS_DEBUG) dumpResponse("429", response)
            val detail = captureResponseDetail(response)
            traceLog("checkStatus", "429 from ${response.call.request.url}\n$detail")
            throw CloudflareBlockedException(response.call.request.url.toString(), detail)
        }
        !in 200..299 -> {
            val url = response.call.request.url.toString()
            val detail = captureResponseDetail(response)
            traceLog("checkStatus", "HTTP ${response.status.value} from $url\n$detail")
            throw HttpStatusException(response.status.value, url, detail)
        }
    }
}

// Status line + headers + body (truncated to [maxBodyChars]) -- the single source of response
// detail used both for debug-only file dumps (dumpResponse, untruncated) and for the detail text
// persisted into the production error log (truncated, so a large Cloudflare challenge page doesn't
// bloat the DB row).
private suspend fun captureResponseDetail(response: HttpResponse, maxBodyChars: Int = 4000): String {
    val body = runCatching { response.bodyAsText() }.getOrDefault("[body unreadable]")
    val shownBody = if (body.length > maxBodyChars)
        body.take(maxBodyChars) + "\n... [truncated, ${body.length} chars total]"
    else body
    return buildString {
        appendLine("HTTP ${response.status.value} ${response.status.description}")
        response.headers.forEach { key, values -> values.forEach { v -> appendLine("$key: ${redactCookie(key, v)}") } }
        appendLine()
        appendLine("--- Body ---")
        appendLine(shownBody)
    }
}

// These details end up in debug dumps and in the Diagnostics log users paste into GitHub issues, so
// a session cookie (see DracotiSession) must never appear in them.
private fun redactCookie(header: String, value: String): String =
    if (header.equals(HttpHeaders.Cookie, ignoreCase = true) || header.equals(HttpHeaders.SetCookie, ignoreCase = true))
        "[redacted]" else value

private suspend fun dumpResponse(label: String, response: HttpResponse) {
    runCatching {
        val req = response.call.request
        val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss_SSS"))
        val host = req.url.host.replace(Regex("[^a-zA-Z0-9]"), "_")

        val text = buildString {
            appendLine("=== REQUEST ===")
            appendLine("${req.method.value} ${req.url}")
            appendLine()
            req.headers.forEach { key, values -> values.forEach { v -> appendLine("$key: ${redactCookie(key, v)}") } }
            appendLine()
            appendLine("=== RESPONSE ===")
            append(captureResponseDetail(response, maxBodyChars = Int.MAX_VALUE))
        }

        val file = DEBUG_DIR.resolve("${label}_${host}_$ts.txt")
        file.writeText(text)
        println("[DEBUG] $label dump → ${file.absolutePath}")
    }.onFailure { e -> println("[DEBUG] Failed to write $label dump: ${e.message}") }
}

private fun resolveUrl(base: String, path: String): String {
    if (path.startsWith("http")) return path
    val baseUri = URI(base)
    return baseUri.resolve(path).toString()
}

suspend fun detectPlatform(client: HttpClient, base: String): Platform {
    return try {
        val r = client.get("$base/products.json?limit=1")
        if (r.status == HttpStatusCode.OK && "products" in r.bodyAsText().take(200)) {
            return Platform.SHOPIFY
        }
        detectFromHomepage(client, base)
    } catch (_: Exception) {
        detectFromHomepage(client, base)
    }
}

private suspend fun detectFromHomepage(client: HttpClient, base: String): Platform {
    return try {
        val body = client.get(base).bodyAsText().lowercase()
        when {
            "woocommerce" in body || "wp-content" in body -> Platform.WOOCOMMERCE
            "route=product" in body || "opencart" in body -> Platform.OPENCART
            "cdn.shopify" in body || "myshopify" in body  -> Platform.SHOPIFY
            else                                           -> Platform.UNKNOWN
        }
    } catch (_: Exception) {
        Platform.UNREACHABLE
    }
}

suspend fun searchShopify(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> = coroutineScope {
    traceLog("shopify", "$base: search start card=\"$card\" qty=$qty")
    val url = "$base/search/suggest.json"
    val response = client.get(url) {
        parameter("q", card)
        parameter("resources[type]", "product")
        parameter("resources[limit]", "10")
    }
    checkStatus(response)
    traceLog("shopify", "$base: suggest.json ${response.status.value} for \"$card\"")
    val body = response.bodyAsText()

    val products = try {
        Json.parseToJsonElement(body)
            .jsonObject["resources"]
            ?.jsonObject?.get("results")
            ?.jsonObject?.get("products")
            ?.jsonArray ?: return@coroutineScope emptyList()
    } catch (_: Exception) {
        return@coroutineScope emptyList()
    }

    // Pre-filter by relevance before making extra requests
    data class Candidate(val title: String, val relUrl: String, val suggestPrice: Double?, val suggestAvailable: Boolean?, val setHint: String?)
    val candidates = products.mapNotNull { p ->
        val obj = p.jsonObject
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
        if (!isRelevant(card, title)) return@mapNotNull null
        // The suggest API returns a "body" field with the product's HTML description.
        // Stores with structured TCG singles data include a "Set:" label — parse two known formats:
        //   D20 Battleground: <table><tr><td>Set:</td><td>SET NAME</td></tr></table>
        //   Wzrd TCG:         <b>Set:</b> Set Name (CODE)<br>
        val bodyHtml = obj["body"]?.jsonPrimitive?.contentOrNull
        val bodyHint = bodyHtml?.let { html ->
            val soup = Jsoup.parse(html)
            soup.select("tr")
                .firstOrNull { tr -> tr.select("td").firstOrNull()?.text()?.trim() == "Set:" }
                ?.select("td")?.getOrNull(1)?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
            ?: soup.select("b").firstOrNull { it.text().trim() == "Set:" }
                ?.nextSibling()?.toString()?.trim()
                ?.takeIf { it.isNotBlank() }
        }
        // Untapped Potential TCG (and possibly other Shopify TCG themes) tags each product with
        // a "Set:<value>" entry — either a bare set name ("Set:Lorwyn Eclipsed") or a
        // "CODE-collectorNumber" SKU ("Set:TDM-358"). Either form is handled downstream by
        // CardImageService (findCode() for names, PAREN_SET_CODE_RE for CODE-number SKUs).
        val tagsHint = obj["tags"]?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?.firstOrNull { it.startsWith("Set:", ignoreCase = true) }
            ?.substringAfter(":")?.trim()
            ?.takeIf { it.isNotBlank() }
        val setHint = bodyHint ?: tagsHint
        Candidate(
            title = title,
            relUrl = obj["url"]?.jsonPrimitive?.contentOrNull ?: "",
            suggestPrice = obj["price"]?.jsonPrimitive?.doubleOrNull,
            suggestAvailable = obj["available"]?.jsonPrimitive?.booleanOrNull,
            setHint = setHint,
        )
    }

    // Shopify suggest API only returns the minimum variant price. Fetch /products/{handle}.js
    // for each result to get the default (first) variant price and the first available variant's
    // cart ID. Availability for the result row comes from the suggest API (product-level).
    // .js endpoint is used (not .json) because .json omits per-variant available fields.
    //
    // Cart-mutation stock probes are capped to the SHOPIFY_PROBE_CANDIDATE_LIMIT cheapest
    // candidates (by suggest-API price) -- a generic/reprint-heavy name like a token ("Rabbit
    // Token", printed across many sets) can return up to 10 relevant candidates from one store,
    // and probing every one means 10 sequential cart-mutation requests to the same host just for
    // one card, which is enough sustained volume to trip a request-count-based rate limit even
    // with polite per-request pacing (confirmed live, Aug 2026 -- "30x Rabbit Token" got
    // rate-limited on Android/wifi). cheapestPlan() consumes cheapest-first anyway, so the
    // un-probed pricier candidates falling back to stockQty=null ("unknown/unlimited") only
    // matters if the cheap ones run short -- the same safe fallback every other unprobed listing
    // already uses.
    val probeCandidates = candidates.sortedBy { it.suggestPrice ?: Double.MAX_VALUE }
        .take(SHOPIFY_PROBE_CANDIDATE_LIMIT).toSet()
    traceLog(
        "shopify",
        "$base: \"$card\" -> ${candidates.size} relevant candidate(s), " +
            "${probeCandidates.size} probe-eligible: ${probeCandidates.joinToString { it.title }}",
    )
    // 1 (was 3) -- see SearchEngine.kt's checkStore doc comment: the per-host throttle is
    // unconditionally maxConcurrent=1 now, so candidate concurrency here never added real
    // throughput, just multiple lanes racing for the same single-slot queue.
    val sem = Semaphore(1)
    candidates.map { c ->
        async(Dispatchers.IO) {
            sem.withPermit {
                val handle = c.relUrl.removePrefix("/products/").substringBefore("?").trim('/')
                val willProbe = qty > 1 && c in probeCandidates
                val startedAt = System.currentTimeMillis()
                traceLog("shopify", "$base: \"${c.title}\" candidate start (willProbe=$willProbe)")
                val variant = if (handle.isNotBlank())
                    shopifyFirstVariant(client, base, handle, probeStock = willProbe)
                else null
                traceLog(
                    "shopify",
                    "$base: \"${c.title}\" candidate done in ${System.currentTimeMillis() - startedAt}ms -- " +
                        "price=${variant?.price} stockQty=${variant?.stockQty}",
                )

                val price = variant?.price ?: c.suggestPrice
                val available = c.suggestAvailable  // suggest API availability is authoritative
                SearchResult(
                    store = "",
                    card = card,
                    title = c.title,
                    priceZar = price,
                    available = available,
                    url = resolveUrl(base, c.relUrl),
                    note = availabilityNote(available),
                    variantId = variant?.id,
                    setHint = variant?.setHint ?: c.setHint,
                    stockQty = variant?.stockQty,
                )
            }
        }
    }.awaitAll()
}

private data class ShopifyVariant(val price: Double, val id: Long?, val setHint: String? = null, val stockQty: Int? = null)

/**
 * Fetches /products/{handle}.js and returns the display price, the best cart variant ID,
 * and an optional set name when the store exposes a "Set" variant option (e.g. Wzrd TCG).
 *
 * Price: variants[0] — what Shopify defaults to on the product page (typically NM non-foil).
 * Cart ID: first variant where available==true, so the cart permalink doesn't bounce as
 * out-of-stock. Falls back to variants[0].id when no variant has available info.
 * Availability is NOT returned here — the suggest API value is used by the caller.
 *
 * .js endpoint (not .json) is used because it includes per-variant "available" fields;
 * the public .json endpoint omits them entirely.
 */
private suspend fun shopifyFirstVariant(
    client: HttpClient,
    base: String,
    handle: String,
    // Only probe real stock when the caller actually needs more than 1 -- any available listing
    // already covers a qty-1 need regardless of its exact count, so probing then is pure wasted
    // request volume against the cart endpoint's own (much stricter) throttle.
    probeStock: Boolean,
): ShopifyVariant? {
    return try {
        traceLog("shopify.variant", "$base/products/$handle.js: GET start")
        val resp = client.get("$base/products/$handle.js")
        checkStatus(resp)
        traceLog("shopify.variant", "$base/products/$handle.js: ${resp.status.value}")
        val body = resp.bodyAsText()
        val productObj = Json.parseToJsonElement(body).jsonObject
        val variantObjs = productObj["variants"]?.jsonArray
            ?.mapNotNull { it.jsonObject } ?: return null
        val first = variantObjs.firstOrNull() ?: return null
        // Use first available variant for price — matches what Shopify shows on the product page.
        // variants[0] may be an out-of-stock condition (e.g. MP) cheaper than the available NM copy.
        val firstAvailable = variantObjs.firstOrNull { it["available"]?.jsonPrimitive?.booleanOrNull == true }
        val display = firstAvailable ?: first
        // .js prices are in minor currency units (cents): 8500 = R85.00
        val price = (display["price"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return null) / 100.0
        val cartId = firstAvailable?.get("id")?.jsonPrimitive?.longOrNull
            ?: first["id"]?.jsonPrimitive?.longOrNull
        // Some stores (e.g. Wzrd TCG) expose a "Set" option whose value is the full set name.
        val setPosition = productObj["options"]?.jsonArray
            ?.mapNotNull { it.jsonObject }
            ?.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull.equals("Set", ignoreCase = true) }
            ?.get("position")?.jsonPrimitive?.intOrNull
        val setHint = setPosition?.let { pos ->
            display["option$pos"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        }
        val stockQty = if (probeStock) cartId?.let { probeShopifyStock(client, base, it) } else null
        ShopifyVariant(price, cartId, setHint, stockQty)
    } catch (e: CloudflareBlockedException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

// Shopify's public .js/.json product endpoints never expose real inventory counts (deliberate
// anti-scraping policy) -- but the storefront's own /cart/add.js endpoint reveals it indirectly:
// requesting more than what's in stock either succeeds and silently caps the added quantity, or
// (observed live, Aug 2026) rejects with HTTP 422 whose message states the real capped amount,
// e.g. "Only 3 items were added to your cart due to availability." A genuinely sold-out variant
// instead returns "...is already sold out." with no number. This is documented Shopify behavior
// (their own community forums describe it), not an exploit -- it just creates a harmless
// anonymous, abandoned cart per check; this app's Ktor client doesn't persist cookies, so there's
// no cross-request cart-state accumulation to worry about.
private const val SHOPIFY_PROBE_QTY = 20

// Cap on how many candidates (per card, per store) get a cart-mutation stock probe -- see the
// comment at its use site in searchShopify for why this exists.
private const val SHOPIFY_PROBE_CANDIDATE_LIMIT = 3
private val SHOPIFY_CAPPED_QTY_RE = Regex("""(?i)only\s+(\d+)\s+items?\s+(?:was|were)\s+added""")
private val SHOPIFY_SOLD_OUT_RE = Regex("""(?i)sold out""")

// A silent "null" here means "unknown -- assume unlimited," which the order optimizer will then
// happily allocate an entire multi-copy need against. That's the correct, deliberate reading for
// a listing that was never probed at all (qty=1 skip). It's actively wrong for a probe that WAS
// attempted but failed transiently (timeout, connection reset) -- confirmed live, Aug 2026: a
// listing with real stock of 3 got the app's full 30-card request assigned to it after a heavy,
// already-rate-limited session, even though live-testing the exact same probe request against the
// same listing afterwards returned a correctly-parseable "Only 3 items were added" 422. One retry
// on a genuine network exception closes most of that window without masking a real circuit-breaker
// 429 (which still propagates immediately, on either attempt, to trip the store-wide backoff).
private suspend fun probeShopifyStock(client: HttpClient, base: String, variantId: Long): Int? {
    suspend fun attempt(): Int? {
        traceLog("shopify.probe", "$base/cart/add.js: POST start variantId=$variantId qty=$SHOPIFY_PROBE_QTY")
        val resp = client.post("$base/cart/add.js") {
            attributes.put(CART_MUTATION_ATTR, true)
            contentType(ContentType.Application.Json)
            setBody("""{"items":[{"id":$variantId,"quantity":$SHOPIFY_PROBE_QTY}]}""")
        }
        traceLog("shopify.probe", "$base/cart/add.js: ${resp.status.value} for variantId=$variantId")
        // A rate-limited cart endpoint must be treated exactly like a rate-limited search
        // endpoint -- same CloudflareBlockedException, same store-wide circuit breaker via
        // withRetry/cfBlockedStores in SearchEngine.kt. Without this, a 429 here (cart mutation
        // endpoints are often throttled more strictly than read-only ones) was silently absorbed
        // as "unknown stock" and the search just kept hammering the same store on every
        // subsequent candidate/card instead of backing off, unlike every other request type.
        if (resp.status.value == 429) {
            if (IS_DEBUG) dumpResponse("429", resp)
            val detail = captureResponseDetail(resp)
            traceLog("shopify.probe", "$base/cart/add.js: 429 for variantId=$variantId\n$detail")
            throw CloudflareBlockedException("$base/cart/add.js", detail)
        }
        val body = resp.bodyAsText()
        return when (resp.status.value) {
            200 -> {
                val qty = Json.parseToJsonElement(body).jsonObject["items"]?.jsonArray
                    ?.firstOrNull()?.jsonObject?.get("quantity")?.jsonPrimitive?.intOrNull
                // Hitting our own probe ceiling exactly means we can't tell real stock from a
                // backorder-allowed variant -- treat as unknown/unlimited, not a false "20".
                val result = qty?.takeIf { it < SHOPIFY_PROBE_QTY }
                traceLog("shopify.probe", "$base/cart/add.js: variantId=$variantId parsed qty=$qty -> stockQty=$result")
                result
            }
            422 -> {
                // A 422 here unambiguously means "requested quantity exceeds real stock" -- even
                // if the message doesn't match the known wording (a different store/theme/locale),
                // falling back to null (unlimited) would be actively backwards, not just uncertain.
                // Dump it in debug builds so an unrecognised format is diagnosable, and don't fall
                // through to null.
                val result = SHOPIFY_CAPPED_QTY_RE.find(body)?.groupValues?.get(1)?.toIntOrNull()
                    ?: if (SHOPIFY_SOLD_OUT_RE.containsMatchIn(body)) 0 else run {
                        if (IS_DEBUG) dumpResponse("422_unparsed", resp)
                        null
                    }
                traceLog("shopify.probe", "$base/cart/add.js: variantId=$variantId 422 -> stockQty=$result")
                result
            }
            else -> {
                traceLog("shopify.probe", "$base/cart/add.js: variantId=$variantId unhandled status ${resp.status.value} -> stockQty=null")
                null
            }
        }
    }
    return try {
        attempt()
    } catch (e: CloudflareBlockedException) {
        throw e
    } catch (e: Exception) {
        traceLog("shopify.probe", "$base/cart/add.js: variantId=$variantId attempt 1 failed (${e::class.simpleName}: ${e.message}), retrying in 800ms")
        try {
            delay(800L)
            attempt()
        } catch (e: CloudflareBlockedException) {
            throw e
        } catch (e: Exception) {
            traceLog("shopify.probe", "$base/cart/add.js: variantId=$variantId attempt 2 also failed (${e::class.simpleName}: ${e.message}) -> stockQty=null")
            null
        }
    }
}

// WooCommerce's own add-to-cart AJAX endpoint (/?wc-ajax=add_to_cart, form-encoded product_id +
// quantity) silently rejects a request once the quantity exceeds real stock -- but unlike
// Shopify's /cart/add.js, the failure response is a bare {"error":true,...} with no number telling
// us what the real cap is (confirmed live, Aug 2026: qty=3 succeeded, qty=4 failed, for a listing
// whose real stock was exactly 3 -- the exact bug this fixes, where an unknown-stock listing was
// treated as able to supply an entire 28-card request). A success response is a "fragments" JSON
// object (mini-cart HTML), so `"error":true` absent is the success signal.
//
// Since failure carries no number, pinning down the exact cap needs a small binary search rather
// than Shopify's one-shot read. To keep the common case (plentiful/untracked stock) cheap, a
// single probe at WC_PROBE_CEILING is tried first -- only a listing that actually fails that
// probe (i.e. is meaningfully limited) pays for the ~5 extra requests to locate the exact boundary.
private const val WC_PROBE_CEILING = 20

// Caps the binary search to a fixed worst-case number of requests instead of always converging on
// the exact boundary -- confirmed live, Aug 2026: with a host serialized to one in-flight request
// at a time (see PerHostRateLimiter's combined budget), a single product's full binary search alone
// took 6+ sequential round trips (30+ seconds) to pin down exactly. A search that stops early
// returns a *lower bound* on real stock (see probeWooCommerceStock), which is the safe direction of
// error -- the order optimizer already treats unconfirmed/approximate stock conservatively.
private const val WC_PROBE_MAX_ATTEMPTS = 4

// Cap on how many candidates (per card, per store) get a cart-mutation stock probe -- mirrors
// Shopify's SHOPIFY_PROBE_CANDIDATE_LIMIT and exists for the same reason: an uncapped probe loop
// against a generic/reprint-heavy card name can mean many sequential cart-mutation requests to the
// same host just for one card.
private const val WC_PROBE_CANDIDATE_LIMIT = 3

private suspend fun wcAddToCartSucceeds(client: HttpClient, base: String, productId: Long, qty: Int): Boolean {
    return try {
        traceLog("wc.probe", "$base/?wc-ajax=add_to_cart: POST start productId=$productId qty=$qty")
        val resp = client.post("$base/?wc-ajax=add_to_cart") {
            attributes.put(CART_MUTATION_ATTR, true)
            contentType(ContentType.Application.FormUrlEncoded)
            setBody("product_id=$productId&quantity=$qty")
        }
        traceLog("wc.probe", "$base/?wc-ajax=add_to_cart: ${resp.status.value} for productId=$productId qty=$qty")
        // Same reasoning as Shopify's cart probe: a 429 here must trip the same circuit breaker
        // as any other request to this store, not be silently read as "this quantity failed."
        // A binary search that treats 429 as "false" would keep hammering the host with more
        // probes while it's already rate-limiting us, instead of backing off store-wide.
        if (resp.status.value == 429) {
            if (IS_DEBUG) dumpResponse("429", resp)
            val detail = captureResponseDetail(resp)
            traceLog("wc.probe", "$base/?wc-ajax=add_to_cart: 429 for productId=$productId qty=$qty\n$detail")
            throw CloudflareBlockedException("$base/?wc-ajax=add_to_cart", detail)
        }
        val succeeded = resp.status.value == 200 && "\"error\":true" !in resp.bodyAsText()
        traceLog("wc.probe", "$base/?wc-ajax=add_to_cart: productId=$productId qty=$qty succeeded=$succeeded")
        succeeded
    } catch (e: CloudflareBlockedException) {
        throw e
    } catch (_: Exception) {
        false
    }
}

private suspend fun probeWooCommerceStock(client: HttpClient, base: String, productId: Long): Int? {
    // Plentiful/untracked stock -- treat as unknown/unlimited, same convention as everywhere else.
    if (wcAddToCartSucceeds(client, base, productId, WC_PROBE_CEILING)) return null
    var lowSucceeds = 0
    var highFails = WC_PROBE_CEILING
    var attempts = 1  // the ceiling probe above already counts as attempt 1
    while (highFails - lowSucceeds > 1 && attempts < WC_PROBE_MAX_ATTEMPTS) {
        val mid = (lowSucceeds + highFails) / 2
        if (wcAddToCartSucceeds(client, base, productId, mid)) lowSucceeds = mid else highFails = mid
        attempts++
    }
    return lowSucceeds.takeIf { it > 0 }
}

/**
 * Signed-out visitors to Dracoti get `<span class="price"><a href=".../my-account/">Log in to view
 * pricing</a></span>` in place of every price. On search tiles that sits inside the tile's own link, and
 * since links can't nest, the parser moves it out of `.price` -- so look anywhere in the tile.
 */
internal fun isDracotiPriceGated(page: org.jsoup.nodes.Document): Boolean =
    page.selectFirst(".price a[href*=/my-account], li.product a[href*=/my-account]") != null

suspend fun searchWooCommerce(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> = coroutineScope {
    val encoded = java.net.URLEncoder.encode(card, "UTF-8")
    val url = "$base/?s=$encoded&post_type=product"
    val resp = client.get(url)
    checkStatus(resp)
    val body = resp.bodyAsText()

    val soup = Jsoup.parse(body)

    val isDracoti = base == DracotiSession.BASE_URL
    if (isDracoti && isDracotiPriceGated(soup)) {
        resp.call.request.headers[HttpHeaders.Cookie]?.let { DracotiSession.onRejected(it) }
    }
    // Never probe Dracoti's stock through its cart: signed in, that is the user's real account cart
    // and the probe would fill it; signed out, nothing there can be added to a cart anyway.
    val canProbeStock = qty > 1 && !isDracoti

    // WooCommerce redirects directly to the product page when there is exactly one result.
    // Detect via the canonical URL tag — WooCommerce always sets it to the actual page URL,
    // so /product/ in canonical means we landed on a product detail page, not a results list.
    // (Can't use li.product count: product detail pages also include a related-products list.)
    val canonicalUrl = soup.selectFirst("link[rel=canonical]")?.attr("href") ?: ""
    if ("/product/" in canonicalUrl) {
        val title = soup.selectFirst("h1.product_title")?.text()?.trim() ?: return@coroutineScope emptyList()
        if (!isRelevant(card, title)) return@coroutineScope emptyList()
        // Read everything from the main product only. Related products lower on the page have their
        // own .price, .stock and data-product_id: a related card on sale once gave a R680 card a
        // price of R8.50, and the cart button that other card's ID.
        soup.select(".related, .up-sells, .upsells, .cross-sells").remove()
        val summaryEl = soup.selectFirst("div.summary, .entry-summary") ?: soup
        val priceEl = summaryEl.selectFirst(".price ins") ?: summaryEl.selectFirst(".price")
        val stockEl = summaryEl.selectFirst(".stock")
        val outOfStock = stockEl?.hasClass("out-of-stock") == true
        val available = !outOfStock
        val productId = summaryEl.selectFirst("[name=add-to-cart]")?.attr("value")?.toLongOrNull()
            ?: soup.selectFirst("div.product[id^=product-]")?.id()?.removePrefix("product-")?.toLongOrNull()
            ?: summaryEl.selectFirst("[data-product_id]")?.attr("data-product_id")?.toLongOrNull()
        // WooCommerce's core low-stock-threshold message renders as e.g. "Only 2 left in stock" in
        // this same element -- free when present, but only shows up near the threshold. Otherwise
        // (or if that text isn't there), fall back to the wc-ajax probe for a real number.
        // The probe (a cart-mutation request, throttled via SizeScaledThrottle same as any other
        // request to this host) only runs when it can actually change the plan: a qty-1
        // need is satisfied by any available listing regardless of its exact stock count.
        val stockQty = WOOCOMMERCE_STOCK_QTY_RE.find(stockEl?.text() ?: "")?.groupValues?.get(1)?.toIntOrNull()
            ?: if (available && productId != null && canProbeStock) probeWooCommerceStock(client, base, productId) else null
        val productUrl = soup.selectFirst("link[rel=canonical]")?.attr("href") ?: url
        // Some TCG-singles WC themes put "Rarity | #Number | Set Name" in the short description.
        val shortDesc = summaryEl.selectFirst(".woocommerce-product-details__short-description")?.text()?.trim()
        val setHint = if (shortDesc != null && shortDesc.count { it == '|' } >= 2)
            shortDesc.substringAfterLast("|").trim().takeIf { it.length >= 4 }
        else null
        return@coroutineScope listOf(SearchResult(
            store = "",
            card = card,
            title = title,
            priceZar = parsePrice(priceEl?.text() ?: ""),
            available = available,
            url = productUrl,
            note = availabilityNote(available),
            variantId = productId,
            setHint = setHint,
            stockQty = stockQty,
        ))
    }

    data class Candidate(
        val title: String, val price: Double?, val available: Boolean,
        val url: String, val productId: Long?, val setHint: String?,
    )
    val candidates = soup.select("li.product").mapNotNull { li ->
        val a = li.selectFirst("a.woocommerce-LoopProduct-link, a")
        val titleEl = li.selectFirst(".woocommerce-loop-product__title, h2, h3")
        // Prefer the sale price (ins) over the full .price text which includes strikethrough original
        val priceEl = li.selectFirst(".price ins") ?: li.selectFirst(".price")
        val title = titleEl?.text()?.trim() ?: return@mapNotNull null
        if (!isRelevant(card, title)) return@mapNotNull null
        val outOfStock = li.selectFirst(".out-of-stock, .outofstock") != null ||
            li.classNames().any { it.contains("outofstock") }
        val available = !outOfStock
        // Try the add-to-cart button attribute first; fall back to the post-{ID} class
        // that WooCommerce always adds to every li.product (works even when the theme
        // omits the button from search result listings).
        val productId = li.selectFirst("[data-product_id]")
            ?.attr("data-product_id")?.toLongOrNull()
            ?: li.classNames().firstOrNull { it.matches(Regex("post-\\d+")) }
                ?.removePrefix("post-")?.toLongOrNull()
        // Some TCG-singles WC themes include a short description in listing tiles.
        val shortDesc = li.selectFirst(".woocommerce-product-details__short-description, .short-description")?.text()?.trim()
        val setHint = if (shortDesc != null && shortDesc.count { it == '|' } >= 2)
            shortDesc.substringAfterLast("|").trim().takeIf { it.length >= 4 }
        else null
        Candidate(title, parsePrice(priceEl?.text() ?: ""), available, a?.attr("href")?.takeIf { it.isNotEmpty() } ?: url, productId, setHint)
    }

    // The results-grid tiles have no stock element at all (confirmed live) -- the wc-ajax probe
    // is the only source of a real number here, not just a low-stock-threshold bonus. Capped to the
    // WC_PROBE_CANDIDATE_LIMIT cheapest available candidates -- see its doc comment; cheapestPlan()
    // consumes cheapest-first anyway, so pricier un-probed candidates falling back to
    // stockQty=null ("unknown") only matters if the cheap ones run short.
    val probeCandidates = candidates.filter { it.available && it.productId != null }
        .sortedBy { it.price ?: Double.MAX_VALUE }
        .take(WC_PROBE_CANDIDATE_LIMIT).toSet()
    // 1 (was 3) -- see SearchEngine.kt's checkStore doc comment.
    val sem = Semaphore(1)
    candidates.map { c ->
        async(Dispatchers.IO) {
            sem.withPermit {
                val stockQty = if (canProbeStock && c in probeCandidates) probeWooCommerceStock(client, base, c.productId!!) else null
                SearchResult(
                    store = "",
                    card = card,
                    title = c.title,
                    priceZar = c.price,
                    available = c.available,
                    url = c.url,
                    note = availabilityNote(c.available),
                    variantId = c.productId,
                    setHint = c.setHint,
                    stockQty = stockQty,
                )
            }
        }
    }.awaitAll()
}

// WooCommerce Blocks Store API — works on WC stores that have Gutenberg blocks enabled.
// Returns JSON with prices in minor currency units (divide by 10^currency_minor_unit).
// For variable products we fetch each product page to extract the first in-stock variation ID
// from the form's data-product_variations attribute — the parent product ID alone won't add
// the correct variant to the cart.
suspend fun searchWcStoreApi(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> = coroutineScope {
    val encoded = java.net.URLEncoder.encode(card, "UTF-8")
    val url = "$base/wp-json/wc/store/v1/products?search=$encoded&per_page=10"
    val resp = client.get(url) {
        header(HttpHeaders.Accept, "application/json")
    }
    checkStatus(resp)
    val body = resp.bodyAsText()

    val products = try {
        Json.parseToJsonElement(body).jsonArray
    } catch (_: Exception) {
        return@coroutineScope emptyList()
    }

    data class Candidate(val title: String, val permalink: String, val price: Double?, val productId: Long?, val setHint: String?)
    val candidates = products.mapNotNull { p ->
        val obj = p.jsonObject
        val title = obj["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
        if (!isRelevant(card, title)) return@mapNotNull null
        val prices = obj["prices"]?.jsonObject
        val minorUnit = prices?.get("currency_minor_unit")?.jsonPrimitive?.intOrNull ?: 2
        val rawPrice = prices?.get("price")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        val price = rawPrice?.let { it.toDouble() / Math.pow(10.0, minorUnit.toDouble()) }
        val permalink = obj["permalink"]?.jsonPrimitive?.contentOrNull ?: "$base/"
        val productId = obj["id"]?.jsonPrimitive?.longOrNull
        // short_description often contains "Rarity | #Number | Set Name" — take the last segment
        // when ≥ 2 pipes are present. Short plain text (≤ 60 chars) is used as-is. Long flavor/
        // mechanic text (no pipes, > 60 chars) is ignored — the SKU fallback covers it.
        val shortDescHtml = obj["short_description"]?.jsonPrimitive?.contentOrNull
        val descSetHint = shortDescHtml?.let { html ->
            val text = Jsoup.parse(html).text().trim()
            when {
                text.count { it == '|' } >= 2 -> text.substringAfterLast("|").trim().takeIf { it.length >= 4 }
                text.length in 4..60 -> text
                else -> null
            }
        }
        // SKU is often "CODE-NUMBER" (e.g. "RVR-347") — CardImageService resolves it to a set
        // code via PAREN_SET_CODE_RE + isKnownCode when descSetHint is unavailable.
        val sku = obj["sku"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        Candidate(title, permalink, price, productId, descSetHint ?: sku)
    }

    // 1 (was 3) -- see SearchEngine.kt's checkStore doc comment.
    val sem = Semaphore(1)
    candidates.map { c ->
        async(Dispatchers.IO) {
            sem.withPermit {
                // Fetch the product page: get the variation ID and, as a fallback, the set hint
                // from the page HTML (covers stores where the set isn't in short_description).
                val (variantId, pageSetHint) = resolveWcProductPage(client, c.permalink)
                SearchResult(
                    store = "",
                    card = card,
                    title = c.title,
                    priceZar = c.price,
                    available = true,
                    url = c.permalink,
                    note = availabilityNote(true),
                    variantId = variantId ?: c.productId,
                    setHint = c.setHint ?: pageSetHint,
                )
            }
        }
    }.awaitAll()
}

/**
 * Fetches a WooCommerce product page and returns:
 *  - The first in-stock variation ID (null for simple/non-variable products).
 *  - A set hint extracted from the short-description area or product-attributes table.
 *
 * The set hint extraction covers two common TCG-singles patterns:
 *   - "Rarity | #N | Set Name" short description → last | segment (requires ≥ 2 pipes).
 *   - A short plain-text short description like "Magic 2013" (≤ 60 chars, no pipes).
 *   - A product-attributes table row whose label contains "set" or "edition".
 */
private suspend fun resolveWcProductPage(client: HttpClient, productUrl: String): Pair<Long?, String?> {
    return try {
        val body = client.get(productUrl).bodyAsText()
        val soup = Jsoup.parse(body)

        // Variation ID
        val variationsJson = soup.selectFirst("form.variations_form[data-product_variations]")
            ?.attr("data-product_variations")
        val variationId = variationsJson?.let {
            val variations = runCatching { Json.parseToJsonElement(it).jsonArray }.getOrNull()
                ?: return@let null
            val picked = variations.firstOrNull { v ->
                v.jsonObject["is_in_stock"]?.jsonPrimitive?.booleanOrNull == true
            } ?: variations.firstOrNull()
            picked?.jsonObject?.get("variation_id")?.jsonPrimitive?.longOrNull
        }

        // Set hint — try short-description area first, then product-attributes table
        val shortDesc = soup
            .selectFirst(".woocommerce-product-details__short-description, .short-description")
            ?.text()?.trim()
        val setHint = when {
            shortDesc == null -> null
            shortDesc.count { it == '|' } >= 2 ->
                shortDesc.substringAfterLast("|").trim().takeIf { it.length >= 4 }
            shortDesc.length in 4..60 -> shortDesc   // "Magic 2013", "The Lost Caverns of Ixalan", etc.
            else -> null
        } ?: soup.select("table.woocommerce-product-attributes tr").firstNotNullOfOrNull { row ->
            val label = row.selectFirst("th")?.text()?.trim() ?: return@firstNotNullOfOrNull null
            if (label.contains("set", ignoreCase = true) || label.contains("edition", ignoreCase = true))
                row.selectFirst("td")?.text()?.trim()?.takeIf { it.length >= 4 }
            else null
        }

        variationId to setHint
    } catch (_: Exception) {
        null to null
    }
}

suspend fun searchOpenCart(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> {
    val encoded = java.net.URLEncoder.encode(card, "UTF-8")
    // Try asearch first (used by stores like Luckshack), then standard search
    for (route in listOf("product/asearch", "product/search")) {
        val url = "$base/index.php?route=$route&search=$encoded"
        val results = try {
            val resp = client.get(url)
            checkStatus(resp)
            val body = resp.bodyAsText()
            val soup = Jsoup.parse(body)
            soup.select(".product-thumb, .product-layout").mapNotNull { div ->
                val a = div.selectFirst("h4 a, .caption a") ?: return@mapNotNull null
                val title = a.text().trim()
                if (!isRelevant(card, title)) return@mapNotNull null
                val priceEl = div.selectFirst(".price, .price-new")
                SearchResult(
                    store = "",
                    card = card,
                    title = title,
                    priceZar = parsePrice(priceEl?.text() ?: ""),
                    available = null,
                    url = a.attr("href").takeIf { it.isNotEmpty() } ?: url,
                    note = availabilityNote(null),
                )
            }
        } catch (e: CloudflareBlockedException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (results.isNotEmpty()) return results
    }
    return emptyList()
}

suspend fun searchBigCommerce(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> = coroutineScope {
    // Quoting the query forces BigCommerce to match the exact phrase rather than individual
    // keywords — without quotes "Dark Ritual" returns 500+ unrelated results (cards from
    // "The Dark" set, cards with "Ritual" in the name, etc.) with the actual card buried.
    val encoded = java.net.URLEncoder.encode("\"$card\"", "UTF-8")
    val url = "$base/search.php?search_query=$encoded"
    val resp = client.get(url)
    checkStatus(resp)
    val body = resp.bodyAsText()
    val soup = Jsoup.parse(body)
    // BigCommerce Stencil structure: ul.productGrid > li.product > article.card
    // Selecting both "li.product, article.card" would match each product twice since article
    // is nested inside li. Use li.product as the single outer container.
    data class Candidate(val title: String, val price: Double?, val available: Boolean, val productUrl: String, val productId: Long?)
    val candidates = soup.select("li.product").mapNotNull { el ->
        val a = el.selectFirst(".card-title a, h4 a, h3 a") ?: return@mapNotNull null
        val title = a.text().trim()
        if (!isRelevant(card, title)) return@mapNotNull null
        // Use data attributes to target the actual price, not hidden RRP/non-sale spans
        val priceEl = el.selectFirst("[data-product-price-with-tax], [data-product-price-without-tax]")
            ?: el.selectFirst(".price--withTax, .price--withoutTax")
        val outOfStock = el.selectFirst(".button--outofstock, [data-button-type='out-of-stock']") != null
        val available = !outOfStock
        // Extract product ID from the add-to-cart link href or the quick-view data attribute
        val cartHref = el.selectFirst("a[href*='action=add'][href*='product_id=']")?.attr("href") ?: ""
        val productId = Regex("product_id=(\\d+)").find(cartHref)?.groupValues?.get(1)?.toLongOrNull()
            ?: el.selectFirst("[data-product-id]")?.attr("data-product-id")?.toLongOrNull()
        val productUrl = a.attr("href").let { if (it.startsWith("http")) it else "$base$it" }
        Candidate(title, parsePrice(priceEl?.text() ?: ""), available, productUrl, productId)
    }.distinctBy { it.productUrl }

    // The search grid has no stock count — fetch each in-stock candidate's product page for it.
    // 1 (was 3) -- see SearchEngine.kt's checkStore doc comment.
    val sem = Semaphore(1)
    candidates.map { c ->
        async(Dispatchers.IO) {
            sem.withPermit {
                // Not a cart-mutation endpoint (just the product page), so it's paced the same as
                // any other request to this host (see PerHostRateLimiter) -- still skipped for
                // qty=1 anyway, since a
                // qty-1 need is satisfied by any available listing regardless of its exact count.
                val stockQty = if (c.available && qty > 1) resolveBigCommerceStock(client, c.productUrl) else null
                SearchResult(
                    store = "",
                    card = card,
                    title = c.title,
                    priceZar = c.price,
                    available = c.available,
                    url = c.productUrl,
                    note = availabilityNote(c.available),
                    variantId = c.productId,
                    stockQty = stockQty,
                )
            }
        }
    }.awaitAll()
}

// Matches the "available_to_sell" field in the product page's embedded BCData JS blob (the
// count actually purchasable now — distinct from raw on-hand stock, which could include
// held/reserved units). Falls back to the rendered "Current Stock:" HTML span if that JS blob
// isn't present for some reason.
private val BC_AVAILABLE_TO_SELL_RE = Regex(""""available_to_sell"\s*:\s*(\d+)""")
private val BC_DATA_PRODUCT_STOCK_RE = Regex("""data-product-stock[^>]*>\s*(\d+)\s*<""")

private suspend fun resolveBigCommerceStock(client: HttpClient, productUrl: String): Int? {
    return try {
        val resp = client.get(productUrl)
        checkStatus(resp)
        val body = resp.bodyAsText()
        BC_AVAILABLE_TO_SELL_RE.find(body)?.groupValues?.get(1)?.toIntOrNull()
            ?: BC_DATA_PRODUCT_STOCK_RE.find(body)?.groupValues?.get(1)?.toIntOrNull()
    } catch (e: CloudflareBlockedException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

// PrestaShop has two types of products on AI Fest:
// - Regular products: listing HTML has input.product_page_product_id with the cart ID
// - Marketplace products: listing HTML only has data-id-product (catalog ID); the real
//   cartable product ID is in a separate input.product_page_product_id on the product page
// We prefer the listing form ID, fall back to a product-page fetch, then to data-id-product.
suspend fun searchPrestaShop(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> = coroutineScope {
    val encoded = java.net.URLEncoder.encode(card, "UTF-8")
    val url = "$base/search?controller=search&search_query=$encoded"
    // POSTed, not GET (Dec 2026): AI Fest put a Cloudflare managed challenge on GET /search
    // (403 + `cf-mitigated: challenge` for every query) while the rest of the site, product pages
    // included, stays open. The same controller answers a form POST with the identical results
    // page, so the parsing below is unchanged. [url] stays the GET form -- it's only the fallback
    // listing link, opened in the user's real browser, which can pass the challenge itself.
    val resp = client.post("$base/search") {
        contentType(ContentType.Application.FormUrlEncoded)
        setBody(listOf("controller" to "search", "search_query" to card).formUrlEncode())
        headers[HttpHeaders.Referrer] = "$base/"
    }
    checkStatus(resp)
    val body = resp.bodyAsText()
    val soup = Jsoup.parse(body)
    // PrestaShop embeds a site-wide static token in every page as a JS variable.
    // It's an MD5 of server-side constants — same for all users and sessions.
    val staticToken = Regex("""var static_token\s*=\s*"([a-f0-9]{32})"""")
        .find(body)?.groupValues?.get(1)

    data class Candidate(
        val title: String, val productUrl: String, val price: Double?,
        val available: Boolean, val listingId: Long?, val stockQty: Int?,
    )
    val candidates = soup.select("article.product-miniature, .js-product-miniature").mapNotNull { el ->
        val a = el.selectFirst(".product-title a, h3 a, h2 a") ?: return@mapNotNull null
        val title = a.text().trim()
        if (!isRelevant(card, title)) return@mapNotNull null

        val price: Double? = run {
            val marketEl = el.selectFirst(".market-rands")
            if (marketEl != null) marketEl.text().trim().replace(",", "").toDoubleOrNull()
            else parsePrice(el.selectFirst(".price, .product-price")?.text() ?: "")
        }

        val inStockDiv = el.selectFirst(".product-in-stock")
        val qtyEl = el.selectFirst(".product-qty b, .product-qty strong")
        val qty = qtyEl?.text()?.trim()?.toIntOrNull()
        val explicitOutOfStock = el.selectFirst(".product-unavailable, .out-of-stock") != null
        val available: Boolean = when {
            inStockDiv != null -> true
            qty?.let { it > 0 } == true -> true
            explicitOutOfStock -> false
            else -> true
        }

        // Prefer the form's product_page_product_id (correct for both regular and marketplace).
        // data-id-product is the catalog ID and may differ from the cartable product ID.
        val listingId = el.selectFirst("input.product_page_product_id")?.attr("value")?.toLongOrNull()
            ?: el.attr("data-id-product").toLongOrNull()
            ?: el.selectFirst("[data-id-product]")?.attr("data-id-product")?.toLongOrNull()
        Candidate(title, a.attr("href").takeIf { it.isNotEmpty() } ?: url, price, available, listingId, qty?.takeIf { it > 0 })
    }

    // 1 (was 3) -- see SearchEngine.kt's checkStore doc comment.
    val sem = Semaphore(1)
    candidates.map { c ->
        async(Dispatchers.IO) {
            sem.withPermit {
                // Fetch the product page to get the definitive cart product ID.
                // Marketplace items don't expose product_page_product_id in search listings,
                // so the product page is the only reliable source.
                val cartId = resolvePrestaShopCartId(client, c.productUrl) ?: c.listingId
                SearchResult(
                    store = "",
                    card = card,
                    title = c.title,
                    priceZar = c.price,
                    available = c.available,
                    url = c.productUrl,
                    note = availabilityNote(c.available),
                    variantId = cartId,
                    cartToken = staticToken,
                    stockQty = c.stockQty,
                )
            }
        }
    }.awaitAll()
}

private suspend fun resolvePrestaShopCartId(client: HttpClient, productUrl: String): Long? {
    return try {
        val body = client.get(productUrl).bodyAsText()
        Jsoup.parse(body).selectFirst("input.product_page_product_id")
            ?.attr("value")?.toLongOrNull()
    } catch (_: Exception) {
        null
    }
}

// This API endpoint requires an auth token that The Warren does not expose publicly.
// Calls always return 401. The Warren is therefore searched via BrowserSearcher (Playwright headless),
// which handles the JS token exchange. Do not attempt to fall back to this function.
suspend fun searchWarrenApi(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> {
    val encoded = java.net.URLEncoder.encode(card, "UTF-8")
    val url = "$base/openapi/1.0.0fe/client/product/search?" +
        "limit=20&offset=0&search_term=$encoded&in_stock=0" +
        "&on_special=0&preorder=0&cmc_filter=e" +
        "&white=0&blue=0&black=0&red=0&green=0&multicoloured=0&colourless=0" +
        "&is_foil=0&is_token=0&is_art=0" +
        "&swu_cost_filter=e&swu_power_filter=e&swu_hp_filter=e&swu_is_foil=0"
    val body = client.get(url) {
        header("Referer", "$base/search?f=1&q=${encoded}&is=1&o=0")
    }.bodyAsText()

    val data = try {
        Json.parseToJsonElement(body).jsonObject["data"]?.jsonArray ?: return emptyList()
    } catch (_: Exception) {
        return emptyList()
    }

    return data.mapNotNull { p ->
        val obj = p.jsonObject
        val title = obj["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
        if (!isRelevant(card, title)) return@mapNotNull null
        val priceStr = obj["price"]?.jsonPrimitive?.contentOrNull ?: ""
        val price = parsePrice(priceStr) ?: obj["actual_price"]?.jsonPrimitive?.doubleOrNull
        val qty = obj["stock_available"]?.jsonPrimitive?.intOrNull ?: 0
        val available = qty > 0
        val slug = obj["url"]?.jsonPrimitive?.contentOrNull
            ?: obj["slug"]?.jsonPrimitive?.contentOrNull ?: ""
        val productUrl = if (slug.startsWith("http")) slug else "$base$slug"
        SearchResult(
            store = "",
            card = card,
            title = title,
            priceZar = price,
            available = available,
            url = productUrl,
            note = availabilityNote(available),
        )
    }
}

// Untapped Potential TCG migrated off Shopify to a custom storefront (Aug 2026) backed by a
// Supabase RPC endpoint. The apikey below is Supabase's "publishable" key — it's embedded in the
// storefront's own client-side JS bundle (visible to any site visitor via devtools) and is
// deliberately public, not a privileged/secret token.
const val UNTAPPED_SUPABASE_HOST = "lflljzsbxgcemvrlaavo.supabase.co"
private const val UNTAPPED_SUPABASE_URL =
    "https://$UNTAPPED_SUPABASE_HOST/rest/v1/rpc/storefront_products_page_v1"
private const val UNTAPPED_API_KEY = "sb_publishable_x_to7XANoonahQHDQmcw6w_PlLa3aNr"

// The search RPC does fuzzy/trigram matching rather than a strict substring search, so it can
// return a lot of loosely-related noise (isRelevant filters it back down) but total_count reflects
// genuine matches, not a hard cap. p_sort only accepts "newest" — other values (e.g. "relevance")
// return a Postgres error ("Sort is invalid").
private val UNTAPPED_SET_CODE_RE = Regex(""" - ([A-Za-z0-9]{2,6}) #\d+$""")

suspend fun searchUntappedPotential(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> {
    val payload = buildJsonObject {
        put("p_category", "mtg")
        put("p_filters", buildJsonObject {
            put("price_min_cents", JsonNull)
            put("price_max_cents", JsonNull)
            put("wishlist_only", false)
        })
        put("p_page", 1)
        put("p_page_size", 30)
        put("p_search", card)
        put("p_sort", "newest")
        put("p_type", "singles")
        put("p_type_exclude", false)
        put("p_wishlist_product_ids", buildJsonArray {})
    }
    val resp = client.post(UNTAPPED_SUPABASE_URL) {
        header("apikey", UNTAPPED_API_KEY)
        header(HttpHeaders.Authorization, "Bearer $UNTAPPED_API_KEY")
        header("content-profile", "public")
        contentType(ContentType.Application.Json)
        setBody(payload.toString())
    }
    checkStatus(resp)
    val body = resp.bodyAsText()

    val items = try {
        Json.parseToJsonElement(body).jsonObject["items"]?.jsonArray ?: return emptyList()
    } catch (_: Exception) {
        return emptyList()
    }

    return items.mapNotNull { p ->
        val obj = p.jsonObject
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
        if (!isRelevant(card, title)) return@mapNotNull null
        val slug = obj["slug"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null

        // Each product is already a single specific condition/finish combo (unlike Shopify's
        // multi-variant products), but pick the default variant defensively.
        val variants = obj["variants"]?.jsonArray?.map { it.jsonObject } ?: emptyList()
        val variant = variants.firstOrNull { it["is_default"]?.jsonPrimitive?.booleanOrNull == true }
            ?: variants.firstOrNull()
        val stock = variant?.get("stock")?.jsonPrimitive?.intOrNull ?: 0
        val available = stock > 0

        // effective_price_cents is the discounted price actually charged (site-wide 5% off at
        // time of writing); price_cents/original_price_cents is the pre-discount price.
        val priceCents = obj["effective_price_cents"]?.jsonPrimitive?.longOrNull
            ?: variant?.get("effective_price_cents")?.jsonPrimitive?.longOrNull
        val price = priceCents?.let { it / 100.0 }

        // Titles are consistently "Card Name - CODE #123" — a much more reliable set code than
        // the payload's own "set_code" field, which is sometimes a real code and sometimes the
        // full set name (and occasionally neither, for non-Scryfall custom/proxy listings).
        val setHint = UNTAPPED_SET_CODE_RE.find(title)?.groupValues?.get(1)
            ?: obj["set_code"]?.jsonPrimitive?.contentOrNull

        SearchResult(
            store = "",
            card = card,
            title = title,
            priceZar = price,
            available = available,
            url = "$base/product/$slug",
            note = availabilityNote(available),
            setHint = setHint,
            stockQty = stock.takeIf { it > 0 },
        )
    }
}

// ── Aethervault commerce API (GreedyGold, relaunched Dec 2026) ──────────────────────────────────
//
// greedygold.com is a static storefront whose catalogue script calls a cross-origin JSON API
// (`MANAVAULT_CATALOGUE_RUNTIME_CONFIG` in /assets/manavault-catalogue-config.*.js). Each item is
// one specific inventory line (printing + condition + finish + language), already carrying an
// authoritative Scryfall set code and a live sellable quantity, so no per-product fetch is needed.
// The search is a loose substring match ("sol ring" also returns "Desolate Lighthouse") --
// isRelevant filters it back down. Only in-stock lines are returned; there's no sold-out listing.
const val AETHERVAULT_API_HOST = "api.aethervault.co.za"
private const val AETHERVAULT_PRODUCTS_URL = "https://$AETHERVAULT_API_HOST/api/commerce/persistent/products"
private const val AETHERVAULT_PAGE_SIZE = 100   // the API honours up to at least 100
private const val AETHERVAULT_MAX_PAGES = 4

/** "(Foil, Japanese, LP)"-style qualifier list, or "" when there's nothing to say. */
private fun listingQualifiers(vararg parts: String?): String {
    val kept = parts.filterNotNull().filter { it.isNotBlank() }
    return if (kept.isEmpty()) "" else " (${kept.joinToString(", ")})"
}

suspend fun searchAethervault(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> {
    val out = mutableListOf<SearchResult>()
    var cursor: String? = null
    var page = 0
    do {
        val resp = client.get(AETHERVAULT_PRODUCTS_URL) {
            parameter("search", card)
            parameter("sort", "price_asc")
            parameter("limit", AETHERVAULT_PAGE_SIZE)
            cursor?.let { parameter("cursor", it) }
            // The API is CORS-scoped to the storefront's own origin.
            headers[HttpHeaders.Accept] = "application/json"
            headers[HttpHeaders.Origin] = base
            headers[HttpHeaders.Referrer] = "$base/"
            headers["sec-fetch-dest"] = "empty"
            headers["sec-fetch-mode"] = "cors"
            headers["sec-fetch-site"] = "cross-site"
        }
        checkStatus(resp)
        val data = try {
            Json.parseToJsonElement(resp.bodyAsText()).jsonObject["data"]?.jsonObject
        } catch (_: Exception) { null } ?: break
        val items = data["items"]?.jsonArray ?: break

        for (el in items) {
            val obj = el.jsonObject
            val name = (obj["baseTitle"] ?: obj["title"])?.jsonPrimitive?.contentOrNull?.trim() ?: continue
            if (!isRelevant(card, name)) continue
            val productId = obj["productId"]?.jsonPrimitive?.contentOrNull ?: continue
            val setCode = obj["setCode"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val finish = when (obj["finish"]?.jsonPrimitive?.contentOrNull?.uppercase()) {
                "FOIL" -> "Foil"
                "ETCHED" -> "Etched Foil"
                else -> null
            }
            val language = obj["languageName"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { obj["language"]?.jsonPrimitive?.contentOrNull != "en" }
            val condition = obj["condition"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it != "near_mint" && it != "mint" }
                ?.split('_')?.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            // "Name (Foil, Japanese) [CODE]": the bracketed upper-case code is what
            // CardImageService's SET_CODE_RE reads, and it keeps titles (the UI's image key)
            // distinct per printing. normalizeCardName strips both groups for matching.
            val title = name + listingQualifiers(finish, language, condition) +
                (setCode?.let { " [${it.uppercase()}]" } ?: "")

            val sellable = (obj["sellableQuantity"] ?: obj["availableQuantity"])?.jsonPrimitive?.intOrNull ?: 0
            val purchasable = obj["isPurchasable"]?.jsonPrimitive?.booleanOrNull ?: true
            val available = purchasable && sellable > 0
            val minor = obj["price"]?.jsonObject?.get("amountMinor")?.jsonPrimitive?.contentOrNull?.toLongOrNull()

            out += SearchResult(
                store = "",
                card = card,
                title = title,
                priceZar = minor?.let { it / 100.0 },
                available = available,
                url = "$base/products/${java.net.URLEncoder.encode(productId, "UTF-8")}",
                note = availabilityNote(available),
                setHint = setCode,
                stockQty = sellable.takeIf { it > 0 },
            )
        }
        cursor = data["nextCursor"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        page++
    } while (cursor != null && page < AETHERVAULT_MAX_PAGES)
    return out
}

// ── Mirage Gaming (custom Next.js shop, Dec 2026; Andres Side Hustle before that) ───────────────
//
// /search?q= renders client-side, but its results are embedded in the page as Next.js "flight" data
// (`self.__next_f.push([1,"..."])` strings). robots.txt disallows /api/, so only public pages are
// read. The search is a literal substring match over name, set and description, sorted by name, 20
// per page, and lists in-stock products only. It covers every game and comic the shop sells.
private const val MIRAGE_PAGE_SIZE = 20
private const val MIRAGE_MAX_PAGES = 5
private const val MIRAGE_STOCK_PAGE_LIMIT = 3
private val MIRAGE_FLIGHT_RE = Regex("""self\.__next_f\.push\(\[1,("(?:[^"\\]|\\.)*+")]\)""")
private val MIRAGE_COUNT_RE = Regex(""""children":"(\d[\d\s,.\u00A0]*|No) results? for """)
private val MIRAGE_TILE_RE = Regex(""""href":"/products/([^"]+)"""")
private val MIRAGE_NAME_RE = Regex(""""alt":("(?:[^"\\]|\\.)*+")""")
private val MIRAGE_PRICE_RE = Regex(""""className":"([^"]*)","children":"(R[\s\u00A0]?\d[^"]*)"""")
private val MIRAGE_STOCK_RE = Regex(""""stockQuantity":(\d+)""")
private val MIRAGE_OTHER_GAME_RE = Regex(
    """(?i)yu-?gi-?oh|pokemon|one-piece|digimon|lorcana|flesh-and-blood|\([A-Z0-9]{3,4}-[A-Z]{2,3}\d{2,3}\)"""
)
private val MIRAGE_SET_END_RE = Regex("""-\(|-\d| — | - | \(""")

private fun mirageFlightData(html: String): String =
    MIRAGE_FLIGHT_RE.findAll(html).joinToString("") { Json.parseToJsonElement(it.groupValues[1]).jsonPrimitive.content }

/**
 * Names come as "Card - Set-(146)-Foil", "Card — Set (M10) — Common" or "card-set-390-foil". Returns
 * the title as "Card - rest", which is what normalizeCardName understands, plus the set name.
 */
internal fun mirageTitle(card: String, name: String): Pair<String, String?> {
    val spaced = Regex(" [-–—] ").find(name)
    val afterCard = if (name.startsWith(card, ignoreCase = true)) name.substring(card.length) else ""
    val (head, rest) = when {
        spaced != null -> name.substring(0, spaced.range.first) to name.substring(spaced.range.last + 1)
        // Only trust a bare hyphen right after the searched name; card names contain hyphens too.
        afterCard.trimStart().startsWith("-") -> name.take(card.length) to afterCard.trimStart(' ', '-')
        else -> return name to null
    }
    val setEnd = MIRAGE_SET_END_RE.find(rest)?.range?.first ?: rest.length
    return "${head.trim()} - ${rest.trim()}" to rest.substring(0, setEnd).trim().takeIf { it.length >= 3 && !it.startsWith("(") }
}

suspend fun searchMirageGaming(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> {
    val out = mutableListOf<SearchResult>()
    // A double-faced card is listed under its front face or the full name; the front matches both.
    val query = card.substringBefore(" // ").trim()
    var page = 1
    do {
        val resp = client.get("$base/search") {
            parameter("q", query)
            if (page > 1) parameter("page", page)
        }
        checkStatus(resp)
        val data = mirageFlightData(resp.bodyAsText())
        // Every results page states its count. Without it the layout has changed: report an error
        // rather than letting it pass as "not stocked".
        val count = MIRAGE_COUNT_RE.find(data)?.groupValues?.get(1) ?: error("Mirage Gaming's search page has changed")
        val total = count.filter { it.isDigit() }.toIntOrNull() ?: 0

        val tiles = MIRAGE_TILE_RE.findAll(data).toList()
        tiles.forEachIndexed { i, tile ->
            val slug = tile.groupValues[1]
            val body = data.substring(tile.range.last, tiles.getOrNull(i + 1)?.range?.first ?: data.length)
            val name = MIRAGE_NAME_RE.find(body)?.let { Json.parseToJsonElement(it.groupValues[1]).jsonPrimitive.content } ?: return@forEachIndexed
            if (MIRAGE_OTHER_GAME_RE.containsMatchIn(slug) || MIRAGE_OTHER_GAME_RE.containsMatchIn(name)) return@forEachIndexed
            val (title, setName) = mirageTitle(query, name)
            if (!isRelevant(query, title)) return@forEachIndexed
            val price = MIRAGE_PRICE_RE.findAll(body).firstOrNull { "line-through" !in it.groupValues[1] }?.groupValues?.get(2)
            out += SearchResult(
                store = "",
                card = card,
                title = title,
                priceZar = price?.let { parsePrice(it.replace('\u00A0', ' ')) },
                available = true,
                url = "$base/products/$slug",
                note = availabilityNote(true),
                setHint = setName,
            )
        }
        page++
    } while (tiles.isNotEmpty() && (page - 1) * MIRAGE_PAGE_SIZE < total && page <= MIRAGE_MAX_PAGES)

    val results = out.distinctBy { it.url }
    if (qty <= 1) return results
    // Stock counts are only on the product pages, so look them up only when several copies are wanted.
    val toCheck = preferExactMatches(card, results).sortedBy { it.priceZar ?: Double.MAX_VALUE }
        .take(MIRAGE_STOCK_PAGE_LIMIT).map { it.url }.toSet()
    return results.map { r ->
        if (r.url !in toCheck) return@map r
        val resp = client.get(r.url)
        checkStatus(resp)
        val stock = MIRAGE_STOCK_RE.find(mirageFlightData(resp.bodyAsText()))?.groupValues?.get(1)?.toIntOrNull()
        r.copy(stockQty = stock)
    }
}

// ── Chunky's Vault (static inventory JSON, Dec 2026) ─────────────────────────────────────────────
//
// chunkysvault.co.za has no search endpoint: the page downloads its whole Deckbox-synced
// inventory (`inventory-c.json`, ~330 KB, column-wise) and filters client-side; orders go over
// WhatsApp. We do the same -- one download per session (TTL-cached) serves every card, instead of
// one request per card. Prices in the file are Deckbox **USD cents**; the page turns them into
// Rand with constants defined in its own inline script (multiplier, foreign-language discount,
// minimum price), which we read from the homepage so a repricing there is picked up here, with
// the values seen in Dec 2026 as the fallback. `/api/reserved` lists copies held by other people's
// pending orders; the page subtracts them from stock, so we do too (best-effort).
private object ChunkysVaultInventory {
    class Row(
        val rowId: String, val name: String, val qty: Int, val priceCents: Double?,
        val set: String?, val condition: String?, val language: String?, val foil: Boolean,
    )
    class Pricing(
        val zarMultiplier: Double, val minCardRand: Double,
        val foreignFactor: Double, val foreignExcludedSets: Regex,
    )
    class Snapshot(val rows: List<Row>, val held: Map<String, Int>, val pricing: Pricing, val fetchedAt: Long)

    private const val TTL_MS = 5 * 60 * 1000L
    private val mutex = kotlinx.coroutines.sync.Mutex()
    @Volatile private var cached: Pair<String, Snapshot>? = null

    private val NUM_CONST_RE = { name: String -> Regex("""const\s+$name\s*=\s*([\d.]+)""") }
    private val EXCLUDED_SETS_RE = Regex("""const\s+FOREIGN_DISCOUNT_EXCLUDED_SETS\s*=\s*/(.+?)/([a-z]*)\s*;""")

    suspend fun get(client: HttpClient, base: String): Snapshot {
        cached?.let { (b, s) -> if (b == base && System.currentTimeMillis() - s.fetchedAt < TTL_MS) return s }
        return mutex.withLock {
            cached?.let { (b, s) -> if (b == base && System.currentTimeMillis() - s.fetchedAt < TTL_MS) return@withLock s }
            val fresh = Snapshot(fetchRows(client, base), fetchHeld(client, base), fetchPricing(client, base),
                System.currentTimeMillis())
            cached = base to fresh
            fresh
        }
    }

    private suspend fun fetchRows(client: HttpClient, base: String): List<Row> {
        var resp = client.get("$base/inventory-c.json") { headers[HttpHeaders.Accept] = "application/json" }
        if (resp.status.value == 404) {
            resp = client.get("$base/inventory.json") { headers[HttpHeaders.Accept] = "application/json" }
        }
        checkStatus(resp)
        val root = Json.parseToJsonElement(resp.bodyAsText()).jsonObject
        val cols = root["cols"]?.jsonObject
        return if (cols != null) expandColumns(cols, root["tables"]?.jsonObject) else
            root["cards"]?.jsonArray?.mapNotNull { rowFrom(it.jsonObject) } ?: emptyList()
    }

    // Mirrors the page's expandColumns(): values of a column with a lookup table are indexes into it.
    private fun expandColumns(cols: JsonObject, tables: JsonObject?): List<Row> {
        val n = cols["row_id"]?.jsonArray?.size ?: return emptyList()
        return (0 until n).mapNotNull { i ->
            fun raw(k: String): JsonPrimitive? =
                (cols[k]?.jsonArray?.getOrNull(i) as? JsonPrimitive)?.takeIf { it !is JsonNull }
            fun str(k: String): String? {
                val v = raw(k) ?: return null
                val table = tables?.get(k)?.jsonArray
                return if (table != null) v.intOrNull?.let { table.getOrNull(it)?.jsonPrimitive?.contentOrNull }
                       else v.contentOrNull
            }
            val name = str("name") ?: return@mapNotNull null
            Row(
                rowId = str("row_id") ?: return@mapNotNull null,
                name = name,
                qty = raw("qty")?.intOrNull ?: 0,
                priceCents = raw("price_cents")?.doubleOrNull,
                set = str("set"),
                condition = str("condition"),
                language = str("language"),
                foil = raw("foil")?.let { it.intOrNull == 1 || it.booleanOrNull == true } ?: false,
            )
        }
    }

    private fun rowFrom(o: JsonObject): Row? {
        fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
        return Row(
            rowId = s("row_id") ?: return null, name = s("name") ?: return null,
            qty = (o["qty"] as? JsonPrimitive)?.intOrNull ?: 0,
            priceCents = (o["price_cents"] as? JsonPrimitive)?.doubleOrNull,
            set = s("set"), condition = s("condition"), language = s("language"),
            foil = (o["foil"] as? JsonPrimitive)?.booleanOrNull ?: false,
        )
    }

    private suspend fun fetchHeld(client: HttpClient, base: String): Map<String, Int> = try {
        val resp = client.get("$base/api/reserved") { headers[HttpHeaders.Accept] = "application/json" }
        if (resp.status.value !in 200..299) emptyMap() else
            Json.parseToJsonElement(resp.bodyAsText()).jsonObject["held"]?.jsonObject
                ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.intOrNull?.let { k to it } }?.toMap()
                ?: emptyMap()
    } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() }

    private suspend fun fetchPricing(client: HttpClient, base: String): Pricing {
        val html = try { client.get("$base/").bodyAsText() }
                   catch (e: CancellationException) { throw e } catch (_: Exception) { "" }
        fun num(name: String, default: Double) =
            NUM_CONST_RE(name).find(html)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: default
        val excluded = EXCLUDED_SETS_RE.find(html)?.let { m ->
            runCatching { Regex(m.groupValues[1], if ('i' in m.groupValues[2]) setOf(RegexOption.IGNORE_CASE) else emptySet()) }.getOrNull()
        } ?: Regex("mystical archive", RegexOption.IGNORE_CASE)
        return Pricing(
            zarMultiplier = num("ZAR_MULTIPLIER", 16.5),
            minCardRand = num("MIN_CARD_RAND", 10.0),
            foreignFactor = num("FOREIGN_PRICE_FACTOR", 0.75),
            foreignExcludedSets = excluded,
        )
    }

    /** The Rand price the site shows for [row] -- same steps, same order, as its normalizeCards(). */
    fun priceZar(row: Row, p: Pricing): Double? {
        var cents = row.priceCents ?: return null
        if (row.language != null && row.language != "English" && !p.foreignExcludedSets.containsMatchIn(row.set ?: "")) {
            cents = Math.round(cents * p.foreignFactor).toDouble()
        }
        val minCents = p.minCardRand * 100 / p.zarMultiplier
        if (cents < minCents) cents = minCents
        return Math.round(cents * p.zarMultiplier) / 100.0
    }
}

private val CONDITION_PAREN_RE = Regex("""\(([^)]*)\)""")

suspend fun searchChunkysVault(client: HttpClient, base: String, card: String, qty: Int = 1): List<SearchResult> {
    val snap = ChunkysVaultInventory.get(client, base)
    return snap.rows.filter { isRelevant(card, it.name) }.map { row ->
        val left = (row.qty - (snap.held[row.rowId] ?: 0)).coerceAtLeast(0)
        val available = left > 0
        // "Good (Lightly Played)" -> "Lightly Played": no nested parens inside the qualifier group.
        val condition = row.condition
            ?.let { c -> CONDITION_PAREN_RE.find(c)?.groupValues?.get(1) ?: c }
            ?.takeIf { it != "Near Mint" && it != "Mint" }
        val title = row.name +
            listingQualifiers(if (row.foil) "Foil" else null, row.language?.takeIf { it != "English" }, condition) +
            (row.set?.let { " [$it]" } ?: "")
        // The page reads ?q= and ?set= on load (applyURLParams), so this lands on the filtered grid.
        val url = buildString {
            append("$base/?q=").append(java.net.URLEncoder.encode(row.name, "UTF-8"))
            row.set?.let { append("&set=").append(java.net.URLEncoder.encode(it, "UTF-8")) }
        }
        SearchResult(
            store = "",
            card = card,
            title = title,
            priceZar = ChunkysVaultInventory.priceZar(row, snap.pricing),
            available = available,
            url = url,
            note = availabilityNote(available),
            setHint = row.set,
            stockQty = left.takeIf { it > 0 },
        )
    }
}

private fun availabilityNote(available: Boolean?) = when (available) {
    true  -> "In stock"
    false -> "Out of stock"
    null  -> "Stock unknown"
}
