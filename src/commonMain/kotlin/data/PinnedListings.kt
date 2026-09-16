package data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.jsonObject

/** Pinned listings for one saved snapshot: card name → the listing URLs locked in for that card. */
typealias PinnedListings = Map<String, List<String>>

/**
 * Reads and writes [PinnedListings] JSON, accepting **both** shapes it has ever had.
 *
 * Pins used to be one URL per card (`{"Bolt": "https://…"}`); a card you want four copies of can now
 * lock in up to four versions (`{"Bolt": ["https://…", "https://…"]}`). Every saved snapshot already
 * on disk, in a Drive sync blob, or in an exported file carries the old shape, and an older build
 * may still be writing it from another device — so a bare string is read as a one-element list
 * rather than blowing up the whole snapshot. Writes always use the new shape.
 *
 * Old clients reading *new* data degrade gracefully in the other direction too: kotlinx's decoder
 * fails that one field, and every call site defaults it to no pins rather than losing the snapshot.
 */
object PinnedListingsSerializer : JsonTransformingSerializer<PinnedListings>(
    MapSerializer(String.serializer(), ListSerializer(String.serializer()))
) {
    override fun transformDeserialize(element: JsonElement): JsonElement =
        JsonObject(element.jsonObject.mapValues { (_, v) -> if (v is JsonArray) v else JsonArray(listOf(v)) })
}

/** Decodes a stored `pinned_listings_json` column, tolerating null, blank and the old string shape. */
fun Json.decodePinnedListings(raw: String?): PinnedListings =
    if (raw.isNullOrBlank()) emptyMap()
    else runCatching { decodeFromString(PinnedListingsSerializer as KSerializer<PinnedListings>, raw) }.getOrDefault(emptyMap())

/** Encodes pins for storage, always in the current list-per-card shape. */
fun Json.encodePinnedListings(pins: PinnedListings): String =
    encodeToString(PinnedListingsSerializer as KSerializer<PinnedListings>, pins)
