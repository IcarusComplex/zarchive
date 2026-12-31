package data

/**
 * "What's new" popup content, keyed by version, shown once on the first launch after updating to
 * that version (see [pendingWhatsNew] and `SearchViewModel.checkWhatsNew`). Baked into the binary
 * at build time -- not fetched over the network, so every entry must ship in the same release it
 * describes.
 *
 * Add an entry here as part of preparing each release: always generate the text yourself (from
 * `git log`/`git diff` since the last tag, written up as a short human-readable bullet list) --
 * never prompt the user to write it or ask for confirmation first. Versions with no entry here
 * are silently skipped -- the popup only ever shows for versions that actually have something
 * written.
 */
val CHANGELOG: Map<String, List<String>> = mapOf(
    "1.1.14" to listOf(
        "Fixed a bug where large searches with quantities (e.g. \"4x Card Name\") could get rate-limited and stall on several stores.",
        "Added this What's New popup, shown once after each update.",
    ),
    "1.1.15" to listOf(
        "Further fixed rate-limiting on several stores when searching with larger quantities (e.g. \"30x Card Name\") -- stock checks for those stores are now paced much more conservatively.",
        "Sped up regular searches by skipping unnecessary stock checks for single-copy requests.",
        "Fixed the What's New popup not showing up for existing installs updating into this feature for the first time.",
    ),
    "1.1.16" to listOf(
        "Stock-count checks for stores that have previously rate-limited a search now automatically slow down further on later searches, instead of every store sharing the same fixed pace.",
    ),
    "1.1.17" to listOf(
        "Fixed a bug where saved-result quantities (e.g. \"4x Card Name\") could get silently reset to 1 shortly after saving, if Google Drive sync was connected.",
        "Added a \"Clear all\" button next to the search box to quickly reset the current search and results.",
    ),
    "1.1.18" to listOf(
        "Reduced rate-limiting on searches for cards with many similarly-named listings (e.g. tokens reprinted across several sets) by limiting how many of them get a detailed stock check.",
        "Added an icon to the \"Clear all\" button.",
    ),
    "1.1.19" to listOf(
        "Fixed a bug where a store's stock check could silently fail and cause the order planner to assume unlimited stock, recommending far more copies from a listing than were actually available.",
    ),
    "1.1.20" to listOf(
        "Fixed a bug where an unconfirmed stock count was still treated as unlimited when planning orders, letting a single listing get assigned far more copies than the store actually had.",
        "Fixed card art for double-sided tokens (e.g. Bloomburrow's two-sided tokens) not loading -- the two names are now recognised correctly and the first face's art is shown.",
        "Added a Diagnostics screen (Settings menu) that logs API errors and Cloudflare rate-limit backoffs, with buttons to copy the log or report it on GitHub.",
    ),
    "1.1.21" to listOf(
        "Fixed the Diagnostics screen rendering as a tiny, unreadable strip on Android instead of a proper full-screen dialog.",
        "Diagnostics entries now include the full response detail (headers and body) for API errors and Cloudflare backoffs, not just a generic message.",
        "Reduced rate-limiting on large multi-quantity searches on Shopify/WooCommerce stores by combining a store's regular browsing traffic and its stock-count checks into one shared, paced queue instead of two independent ones that could add up to more requests than the store allows.",
    ),
    "1.1.22" to listOf(
        "Redesigned how searches are paced to avoid getting rate-limited by stores. Pacing is now based on a search's size (and whether it includes quantities, e.g. \"20x Card Name\") from the very first request, instead of only slowing down after a store had already blocked you.",
        "Added an explainer before a larger search starts, letting you know it'll take longer and why -- plus what to do if you hit a rate limit (wait about 10 minutes, or a few hours if it persists).",
    ),
    "1.1.23" to listOf(
        "New \"Balanced\" order strategy, alongside Cheapest total and Fewest packages: it counts about R110 delivery per store on top of card prices and finds the cheapest all-in combination, so a cheaper card only wins if it beats the extra parcel it would add. The totals row shows the delivery estimate and the all-in figure.",
        "The \"Not fully available\" list now says why each card is missing -- out of stock, a store that didn't answer, or a pinned listing that isn't in stock -- instead of just listing names. A card that's only missing because a store timed out or was rate-limited is now obvious, and re-running the search usually fixes it.",
        "Fixed pinned listings and excluded cards leaking between searches: a version pinned for a card in one list no longer silently applies to a completely different search, where it could make a card look unavailable even though several stores had it in stock.",
        "Fixed listings from stores that report zero copies on hand showing as \"In Stock\" while being quietly skipped by the order lists -- they're now correctly marked out of stock.",
        "Search results and order lists now show the number of copies a card's group asked for (e.g. x4) and each listing's stock count where the store reports one, so it's clear why a card was split across shops.",
    ),
    "1.1.24" to listOf(
        "Jumping around a long list of results is now instant. Tapping a card in the summary list, or the scroll-to-top button, snaps straight to that position instead of fast-scrolling to it, which took several seconds on big searches.",
    ),
    "1.1.25" to listOf(
        "Large searches are much lighter on the card summary panel. It was re-deriving every listing's card name several times over on every single result that streamed in, which made big searches sluggish and was the likely trigger for a crash some users hit partway through one.",
    ),
    "1.1.26" to listOf(
        "Cheapest total and Fewest packages now show the delivery estimate and the all-in figure too, the same way Balanced always has. Only Balanced picks stores to minimise that number, but seeing it on all three lets you compare them properly -- Cheapest total often wins on card prices and loses on all-in by splitting the order across more shops.",
    ),
    "1.1.27" to listOf(
        "You can now pick more than one version of a card. If you asked for 4 copies, tick up to 4 different printings with \"Use this version\" and the order lists buy one of each.",
        "New: ban a single version from your orders with the crossed-out circle next to \"Use this version\". The order lists just move on to the next-best listing -- handy when one printing has the wrong art or condition but everything else is fine.",
        "New: exclude a whole store from your orders with the icon in its header on the Order Lists tab. Its cards are re-sourced from other shops and its delivery estimate drops off the total. The store is still searched and its listings still show in Search Results.",
        "Banned versions and excluded stores are remembered across restarts and new searches, and are listed in a new \"Not in orders\" tray at the top of the Order Lists tab -- tap any of them to undo it, or Clear all.",
        "A card that's only missing from your orders because of your own exclusions now says \"excluded from orders\" instead of looking like no store has it.",
    ),
    "1.1.28" to listOf(
        "New store: Chunky's Vault. Its cards show up in your searches and order lists. It takes orders over WhatsApp, so there's no cart button -- open the listing to order.",
        "GreedyGold works again after moving to its new site (greedygold.com). It's search-only for now: the new site's cart can't be filled from outside, so add the cards yourself from each listing.",
        "The Hidden Realm is paused while its site is in maintenance mode, and will come back once it's reopened.",
    ),
    "1.1.29" to listOf(
        "A.I. Fest searches work again -- they had been failing for every card since the store added extra bot protection to its search page. Its cart button still works as before.",
    ),
    "1.1.30" to listOf(
        "Dracoti now only shows prices to signed-in customers, so you can sign in to Dracoti from ZArchive. You log in on Dracoti's own page, and the app never sees your password.",
        "Searching with Dracoti active while signed out now asks whether to sign in, skip it for now, or remove Dracoti from your stores. You can also sign in or out from the Settings menu.",
        "Listings without a price are no longer used in order lists, and a note at the top tells you when Dracoti is left out because you're not signed in.",
        "Dracoti listings now count as one copy each in order lists, because checking its stock would add cards to your real cart.",
    ),
    "1.1.32" to listOf(
        "Connections to stores are now always encrypted, and ZArchive checks that each store's security certificate is valid.",
    ),
    "1.1.33" to listOf(
        "Android: Search Monitors carry on checking by themselves after you restart your phone.",
    ),
    "1.1.34" to listOf(
        "Fixed: a card could show the price of a different card when a store had only one match for it, for example R8,50 instead of R680 at Dracoti. The cart button could also add that other card, so check your cart if you used it recently.",
        "Andres Side Hustle is now Mirage Gaming, with a new website. ZArchive can search it again, after showing its cards as not stocked since the move. It's search-only for now: add the cards yourself from each listing.",
    ),
)

/**
 * Changelog entries strictly newer than [lastSeenVersion] and no newer than [currentVersion],
 * oldest first -- so a user who skipped several releases (e.g. the in-app updater always jumps
 * straight to the latest) sees everything they missed, not just the newest entry.
 *
 * [lastSeenVersion] blank is ambiguous by construction: it means either a genuinely fresh install
 * *or* an existing install updating for the first time since this feature shipped (every install
 * that predates `whatsNew.lastSeenVersion` existing at all looks identical to a fresh install --
 * there is no way to tell them apart from this setting alone). Silently returning nothing here
 * would permanently skip the popup for every already-existing user on the very release that
 * introduces it (confirmed live: an Android update from 1.1.13 to the 1.1.14 release that added
 * this feature showed nothing). So blank shows just the single most recent entry instead of the
 * full history -- a reasonable, low-noise default either way: a real first-time user gets a brief
 * "here's what's new," and an existing user updating into this feature for the first time gets
 * told about the release they just installed, instead of nothing.
 */
fun pendingWhatsNew(
    lastSeenVersion: String,
    currentVersion: String,
    changelog: Map<String, List<String>> = CHANGELOG,
): List<Pair<String, List<String>>> {
    val newest = changelog.entries
        .filter { (v, _) -> !isNewerVersion(v, currentVersion) }
        .maxWithOrNull(compareBy(versionComparator) { it.key })
    if (lastSeenVersion.isBlank()) return newest?.let { listOf(it.key to it.value) } ?: emptyList()
    return changelog.entries
        .filter { (v, _) -> isNewerVersion(v, lastSeenVersion) && !isNewerVersion(v, currentVersion) }
        .sortedWith(compareBy(versionComparator) { it.key })
        .map { it.key to it.value }
}

private val versionComparator = Comparator<String> { a, b ->
    fun parts(v: String) = v.split(".").mapNotNull { it.toIntOrNull() }
    val pa = parts(a)
    val pb = parts(b)
    var result = 0
    for (i in 0 until maxOf(pa.size, pb.size)) {
        val diff = pa.getOrElse(i) { 0 } - pb.getOrElse(i) { 0 }
        if (diff != 0) { result = diff; break }
    }
    result
}
