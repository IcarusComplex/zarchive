package ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveShoppingCart
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Token
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import data.NOTE_NOT_STOCKED
import data.SearchResult
import data.preferExactMatches
import ui.theme.ErrorColor
import ui.theme.HeaderBg
import ui.theme.Mono
import ui.theme.OnSecondaryContainer
import ui.theme.OnSurface
import ui.theme.OnSurfaceVariant
import ui.theme.OutlineVariant
import ui.theme.Primary
import ui.theme.SurfaceContainer
import ui.theme.SurfaceContainerHighest
import ui.theme.SurfaceContainerLow
import ui.theme.SurfaceContainerLowest
import ui.theme.Tertiary

// Ported from ui/App.kt's SearchResultsTab -> CardSection -> ListingTable/ListingRow chain
// (desktop). Desktop's wide 7-column table (thumb/name/store/status/price/pin/link, sized for a
// ~1100dp window) doesn't fit a phone -- ListingCard below stacks the same information into two
// rows instead of columns. Tap-to-toggle card art replaces the hover popup throughout.

// Not private -- also reused by MonitorAlertsModal.kt.
fun List<SearchResult>.sortedByPriceAsc(): List<SearchResult> =
    sortedWith(compareBy({ it.priceZar == null }, { it.priceZar ?: Double.MAX_VALUE }))

private fun formatZar(v: Double): String {
    val totalCents = Math.round(v * 100)
    val whole = totalCents / 100
    val cents = (totalCents % 100).toString().padStart(2, '0')
    val grouped = whole.toString().reversed().chunked(3).joinToString(" ").reversed()
    return "R$grouped,$cents"
}

@Composable
fun LuckshackLinks(cards: List<String>, onOpenUrl: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = SurfaceContainerLow,
        border = BorderStroke(1.dp, OutlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.OpenInNew, null, tint = OnSecondaryContainer, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(8.dp))
                Text("Luckshack (not searched — open directly):", fontSize = 11.sp, color = OnSurfaceVariant, maxLines = 1)
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                cards.forEach { card ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(SurfaceContainerHighest)
                            .border(1.dp, OutlineVariant.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                            .clickable { onOpenUrl(data.luckshackSearchUrl(card)) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Text(card, fontSize = 11.sp, color = OnSecondaryContainer, softWrap = false)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.OpenInNew, "Open $card on Luckshack", tint = OnSurfaceVariant, modifier = Modifier.size(11.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun FilterField(value: String, placeholder: String = "Filter results…", onChange: (String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(38.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(SurfaceContainerLow)
            .border(1.dp, OutlineVariant, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp),
    ) {
        Icon(Icons.Default.FilterList, null, tint = OnSurfaceVariant, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, color = OnSurfaceVariant.copy(alpha = 0.5f), fontFamily = Mono, fontSize = 13.sp)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = OnSurface, fontFamily = Mono, fontSize = 13.sp),
                cursorBrush = SolidColor(Primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.Close, "Clear filter", tint = OnSurfaceVariant,
                modifier = Modifier.size(16.dp).clip(RoundedCornerShape(2.dp)).clickable { onChange("") })
        }
    }
}

@Composable
fun CountBadge(text: String, muted: Boolean = false) {
    Text(
        text,
        fontSize = 12.sp,
        color = if (muted) OnSurfaceVariant.copy(alpha = 0.6f) else OnSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .border(1.dp, OutlineVariant, RoundedCornerShape(4.dp))
            .background(SurfaceContainerHighest)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun ListingCard(
    result: SearchResult,
    imagePath: String?,
    dimmed: Boolean,
    isPinned: Boolean,
    pinBlocked: Boolean,
    onTogglePin: (() -> Unit)?,
    isExcluded: Boolean,
    onToggleExclude: (() -> Unit)?,
    onOpenUrl: (String) -> Unit,
    onCardTap: (SearchResult) -> Unit,
) {
    // In-stock/out-of-stock is already conveyed by which ListingGroup ("In Stock" vs "Out of
    // Stock" header) a row sits in, so no per-row status chip is repeated here. The footer is
    // split into two full-half tap targets (mobile: bigger targets beat small icons) rather than
    // the whole row opening the listing and a pair of small trailing icons.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isPinned && !dimmed) Primary.copy(alpha = 0.07f) else androidx.compose.ui.graphics.Color.Transparent),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onCardTap(result) }.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CardThumbnail(imagePath, dimmed)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    result.title ?: "", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    color = if (dimmed) OnSurfaceVariant else OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val subtitle = result.note.takeIf { it.isNotBlank() && it !in setOf("In stock", "Out of stock", "not stocked") }
                if (subtitle != null) {
                    Text(subtitle, fontSize = 11.sp, color = OnSurfaceVariant.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        result.store, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        color = if (dimmed) OnSurfaceVariant else OnSecondaryContainer,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // The store's own count of copies on hand, when it reports one. There's no
                    // per-row status chip here (the group header carries in/out of stock), so this
                    // sits beside the store name rather than under a chip like desktop's does.
                    val stock = result.stockQty?.takeIf { result.available != false }
                    if (stock != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            data.stockCountLabel(stock), fontSize = 11.sp, fontFamily = Mono,
                            color = if (dimmed) OnSurfaceVariant.copy(alpha = 0.7f) else Tertiary,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = result.priceZar?.let { formatZar(it) } ?: "N/A",
                fontFamily = Mono,
                fontSize = if (result.priceZar != null) 15.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                color = when {
                    result.priceZar == null -> OnSurfaceVariant.copy(alpha = 0.6f)
                    dimmed -> OnSurfaceVariant
                    else -> Primary
                },
            )
        }
        HorizontalDivider(color = OutlineVariant.copy(alpha = 0.3f))
        Row(Modifier.fillMaxWidth().height(48.dp)) {
            if (onTogglePin != null) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        // Inert at the cap rather than hidden: the greyed label is the explanation,
                        // and a tap target that disappears reads as a bug.
                        .clickable(enabled = !pinBlocked) { onTogglePin() }
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (isPinned) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                        null,
                        tint = when {
                            isPinned -> Primary
                            pinBlocked -> OnSurfaceVariant.copy(alpha = 0.25f)
                            else -> OnSurfaceVariant.copy(alpha = 0.7f)
                        },
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Use this version",
                        fontSize = 12.sp,
                        fontWeight = if (isPinned) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            isPinned -> Primary
                            pinBlocked -> OnSurfaceVariant.copy(alpha = 0.35f)
                            else -> OnSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                androidx.compose.material3.VerticalDivider(color = OutlineVariant.copy(alpha = 0.3f))
            }
            if (onToggleExclude != null) {
                // Icon-only and narrow, so the two labelled tap targets either side keep their
                // width on a phone -- the same icon-only idiom the per-card exclude already uses.
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .fillMaxHeight()
                        .clickable { onToggleExclude() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Block,
                        if (isExcluded) "Excluded from order lists - tap to allow" else "Never use this version in order lists",
                        tint = if (isExcluded) ErrorColor else OnSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp),
                    )
                }
                androidx.compose.material3.VerticalDivider(color = OutlineVariant.copy(alpha = 0.3f))
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable { onOpenUrl(result.url) }
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.OpenInNew, null, tint = OnSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open in store", fontSize = 12.sp, color = OnSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ListingGroup(
    rows: List<SearchResult>,
    images: Map<String, String>,
    dimmed: Boolean,
    emptyMessage: String?,
    card: String,
    pinnedUrls: Set<String>,
    pinCapReached: Boolean,
    onTogglePin: ((String) -> Unit)?,
    excludedUrls: Set<String>,
    onToggleExclude: ((SearchResult) -> Unit)?,
    onOpenUrl: (String) -> Unit,
    onCardTap: (SearchResult) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (dimmed) SurfaceContainerLowest else SurfaceContainerLow,
        border = BorderStroke(1.dp, if (dimmed) OutlineVariant.copy(alpha = 0.5f) else OutlineVariant),
        modifier = Modifier.fillMaxWidth().then(if (dimmed) Modifier.alpha(0.7f) else Modifier),
    ) {
        Column {
            if (emptyMessage != null) {
                Text(emptyMessage, color = OnSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
            }
            rows.forEachIndexed { idx, r ->
                if (idx > 0) HorizontalDivider(color = OutlineVariant.copy(alpha = 0.3f))
                ListingCard(
                    result = r,
                    imagePath = (r.title?.let { images[it] }) ?: images[card],
                    dimmed = dimmed,
                    isPinned = r.url in pinnedUrls,
                    pinBlocked = pinCapReached && r.url !in pinnedUrls,
                    onTogglePin = onTogglePin?.let { fn -> { fn(r.url) } },
                    isExcluded = r.url in excludedUrls,
                    onToggleExclude = onToggleExclude?.let { fn -> { fn(r) } },
                    onOpenUrl = onOpenUrl,
                    onCardTap = onCardTap,
                )
            }
        }
    }
}

@Composable
fun CardSection(
    card: String,
    results: List<SearchResult>,
    images: Map<String, String>,
    isSearching: Boolean,
    isRefreshing: Boolean,
    pinnedUrls: Set<String>,
    pinCapReached: Boolean,
    onTogglePin: (String) -> Unit,
    excludedUrls: Set<String>,
    onToggleExcludeListing: ((SearchResult) -> Unit)?,
    includePartialMatches: Boolean,
    excludedFromOrder: Boolean,
    onToggleExcludeFromOrder: () -> Unit,
    onRefresh: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCardTap: (SearchResult) -> Unit,
    owned: Boolean = false,
    wantedQty: Int = 1,
) {
    var cardFilter by remember { mutableStateOf("") }
    val cardFilterQ = cardFilter.trim().lowercase()

    val allListings = preferExactMatches(card, results.filter { it.title != null }, exactOnly = !includePartialMatches)
    val listings = if (cardFilterQ.isEmpty()) allListings else allListings.filter { r ->
        r.title!!.lowercase().contains(cardFilterQ) || r.store.lowercase().contains(cardFilterQ)
    }
    val inStock = listings.filter { it.available != false }.sortedByPriceAsc()
    val outOfStock = listings.filter { it.available == false }.sortedByPriceAsc()
    val notStocked = results.filter { it.title == null && it.note == NOTE_NOT_STOCKED }.map { it.store }.sorted()
    val errors = results.filter { it.title == null && it.note != NOTE_NOT_STOCKED }

    var inStockExpanded by remember { mutableStateOf(true) }
    var outStockExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = SurfaceContainerLowest,
        border = BorderStroke(1.dp, OutlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HeaderBg)
                    .clickable { inStockExpanded = !inStockExpanded }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Icon(Icons.Default.Token, null, tint = Primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "\"$card\"",
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = OnSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                // How many copies the list asked for -- the number the per-store counts below have
                // to be read against. Only shown when it's more than the default single copy.
                if (wantedQty > 1) {
                    Spacer(Modifier.width(6.dp))
                    Text("×$wantedQty", fontSize = 13.sp, fontFamily = Mono,
                        fontWeight = FontWeight.Bold, color = Primary)
                }
                if (owned) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.CheckCircle, "In your collection", tint = Tertiary, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(8.dp))
                CountBadge("${allListings.size}")
                // Silent until something is pinned, then it's the running answer to "how many more
                // versions may I choose?" -- what the greyed-out pin rows below otherwise only imply.
                if (pinnedUrls.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Text("${pinnedUrls.size}/$wantedQty pinned", fontSize = 11.sp, fontFamily = Mono, color = Primary)
                }
                if (isSearching || isRefreshing) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(modifier = Modifier.size(12.dp), color = Primary, strokeWidth = 1.5.dp)
                }
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Default.Refresh, "Refresh search",
                    tint = if (isRefreshing) Primary.copy(alpha = 0.4f) else OnSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(16.dp).clickable(enabled = !isRefreshing, onClick = onRefresh),
                )
                Spacer(Modifier.width(10.dp))
                Icon(
                    if (excludedFromOrder) Icons.Default.RemoveShoppingCart else Icons.Default.ShoppingCart,
                    if (excludedFromOrder) "Excluded from order" else "Exclude from order",
                    tint = if (excludedFromOrder) ErrorColor else OnSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(16.dp).clickable(onClick = onToggleExcludeFromOrder),
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (inStockExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    null, tint = OnSurfaceVariant, modifier = Modifier.size(16.dp),
                )
            }
            HorizontalDivider(color = OutlineVariant)

            AnimatedVisibility(
                visible = inStockExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)) {
                    FilterField(cardFilter) { cardFilter = it }
                    Spacer(Modifier.height(8.dp))

                    if (allListings.isEmpty()) {
                        ListingGroup(
                            emptyList(), images, dimmed = false,
                            emptyMessage = if (isSearching) "Searching…" else "No listings found at any store",
                            card = card, pinnedUrls = pinnedUrls, pinCapReached = pinCapReached, onTogglePin = onTogglePin,
                            excludedUrls = excludedUrls, onToggleExclude = onToggleExcludeListing,
                            onOpenUrl = onOpenUrl, onCardTap = onCardTap,
                        )
                    } else if (listings.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text("No listings match \"$cardFilter\"", color = OnSurfaceVariant, fontSize = 13.sp)
                        }
                    } else {
                        if (inStock.isNotEmpty()) {
                            ListingGroup(
                                inStock, images, dimmed = false, emptyMessage = null,
                                card = card, pinnedUrls = pinnedUrls, pinCapReached = pinCapReached, onTogglePin = onTogglePin,
                                excludedUrls = excludedUrls, onToggleExclude = onToggleExcludeListing,
                                onOpenUrl = onOpenUrl, onCardTap = onCardTap,
                            )
                        }
                        if (outOfStock.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(HeaderBg)
                                    .border(1.dp, OutlineVariant, RoundedCornerShape(4.dp))
                                    .clickable { outStockExpanded = !outStockExpanded }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Icon(Icons.Default.VisibilityOff, null, tint = OnSurfaceVariant, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Out of Stock", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = OnSurfaceVariant)
                                Spacer(Modifier.width(8.dp))
                                CountBadge("${outOfStock.size}", muted = true)
                                Spacer(Modifier.weight(1f))
                                Icon(
                                    if (outStockExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    null, tint = OnSurfaceVariant, modifier = Modifier.size(16.dp),
                                )
                            }
                            AnimatedVisibility(
                                visible = outStockExpanded,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut(),
                            ) {
                                ListingGroup(
                                    outOfStock, images, dimmed = true, emptyMessage = null,
                                    card = card, pinnedUrls = pinnedUrls, pinCapReached = pinCapReached, onTogglePin = onTogglePin,
                                    excludedUrls = excludedUrls, onToggleExclude = onToggleExcludeListing,
                                    onOpenUrl = onOpenUrl, onCardTap = onCardTap,
                                )
                            }
                        }
                    }

                    if (errors.isNotEmpty() || notStocked.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        errors.forEach { err ->
                            Text("⚠ ${err.store}: ${err.note}", fontSize = 11.sp, color = ErrorColor, modifier = Modifier.padding(vertical = 1.dp))
                        }
                        if (notStocked.isNotEmpty()) {
                            Text("Not stocked: ${notStocked.joinToString(", ")}", fontSize = 11.sp,
                                color = OnSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
            }
        }
    }
}

// The old ResultsScreen() wrapper (plain Column + verticalScroll) was removed in favor of a
// LazyColumn built directly in AndroidApp.kt -- see RESULTS_CARD_ITEMS_START_INDEX there. A saved
// result with many searched cards was composing/laying out every card's entire results section
// simultaneously with zero recycling, which was extremely laggy. CardSummaryPanel/CardSection
// below are now called directly as LazyColumn items instead.
