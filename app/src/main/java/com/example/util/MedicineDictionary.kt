package com.example.util

import android.content.Context
import com.example.domain.models.Batch
import com.example.domain.models.Product
import org.json.JSONArray
import java.util.Locale
import kotlin.math.min

data class DictionaryMedicine(
    val brandName: String,
    val genericSalt: String,
    val category: String,
    val manufacturer: String,
    val packUnit: String,
    val hsnCode: String,
    val gstRate: Double,
    val indicativeMrp: Double
) {
    val brandLower: String = brandName.lowercase(Locale.ROOT)
    val saltLower: String = genericSalt.lowercase(Locale.ROOT)
    val categoryLower: String = category.lowercase(Locale.ROOT)
    val manufacturerLower: String = manufacturer.lowercase(Locale.ROOT)
    val brandNormalized: String = MedicineDictionary.normalizeCompact(brandName)
    val brandTokens: List<String> = MedicineDictionary.tokenize(brandLower)
    val saltTokens: List<String> = MedicineDictionary.tokenize(saltLower)
    val brandPhonetic: String = MedicineDictionary.phoneticNormalize(brandLower)
    val saltPhonetic: String = MedicineDictionary.phoneticNormalize(saltLower)
}

sealed class MedicineSearchHit {
    abstract val score: Int
    abstract val displayName: String
    abstract val matchHint: String

    data class StoreMatch(
        val product: Product,
        override val score: Int,
        override val matchHint: String
    ) : MedicineSearchHit() {
        override val displayName: String get() = product.name
    }

    data class DictionaryMatch(
        val entry: DictionaryMedicine,
        override val score: Int,
        override val matchHint: String,
        val existingStoreProduct: Product? = null
    ) : MedicineSearchHit() {
        override val displayName: String get() = entry.brandName
    }
}

object MedicineDictionary {
    private const val ASSET_FILE = "indian_medicines_dictionary.json"

    @Volatile
    private var cachedEntries: List<DictionaryMedicine>? = null

    fun ensureLoaded(context: Context): List<DictionaryMedicine> {
        cachedEntries?.let { return it }
        synchronized(this) {
            cachedEntries?.let { return it }
            val loaded = runCatching {
                context.assets.open(ASSET_FILE).bufferedReader().use { parseJsonCatalog(it.readText()) }
            }.getOrElse { emptyList() }
            cachedEntries = loaded
            return loaded
        }
    }

    fun parseJsonCatalog(rawJson: String): List<DictionaryMedicine> {
        if (rawJson.isBlank()) return emptyList()
        val array = JSONArray(rawJson)
        val result = ArrayList<DictionaryMedicine>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val brand = obj.optString("n").trim()
            if (brand.isBlank()) continue
            result.add(
                DictionaryMedicine(
                    brandName = brand,
                    genericSalt = obj.optString("g").trim(),
                    category = obj.optString("c", "Tablets").trim().ifBlank { "Tablets" },
                    manufacturer = obj.optString("m").trim(),
                    packUnit = obj.optString("u", "Strip of 10").trim().ifBlank { "Strip of 10" },
                    hsnCode = obj.optString("h", "3004").trim().ifBlank { "3004" },
                    gstRate = obj.optDouble("t", 12.0),
                    indicativeMrp = obj.optDouble("p", 0.0)
                )
            )
        }
        return result.sortedBy { it.brandLower }
    }

    internal fun setEntriesForTesting(entries: List<DictionaryMedicine>) {
        cachedEntries = entries.sortedBy { it.brandLower }
    }

    /**
     * Unified counter lookup (Billing & Purchases):
     * Store medicines come first ranked like a dictionary (exact/prefix -> word -> salt -> fuzzy),
     * followed immediately by offline dictionary matches not yet stocked in the store.
     */
    fun searchForCounter(
        entries: List<DictionaryMedicine>,
        storeProducts: List<Product>,
        batches: List<Batch>,
        query: String,
        maxResults: Int = 12
    ): List<MedicineSearchHit> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val qLower = trimmed.lowercase(Locale.ROOT)
        val qCompact = normalizeCompact(qLower)
        val qPhonetic = phoneticNormalize(qLower)
        val qTokens = tokenize(qLower)

        val batchesByProduct = batches.groupBy { it.productId }
        val storeByNormalizedName = HashMap<String, Product>(storeProducts.size)
        for (p in storeProducts) {
            storeByNormalizedName[normalizeCompact(p.name)] = p
        }

        val hits = ArrayList<MedicineSearchHit>(maxResults + 8)

        for (product in storeProducts) {
            val productBatches = batchesByProduct[product.id].orEmpty()
            val scored = scoreStoreProduct(product, productBatches, qLower, qCompact, qPhonetic, qTokens)
            if (scored != null) {
                val stockBias = if (product.totalStock > 0) 0 else 40
                hits.add(
                    MedicineSearchHit.StoreMatch(
                        product = product,
                        score = scored.first + stockBias,
                        matchHint = scored.second
                    )
                )
            }
        }

        for (entry in entries) {
            // Skip dictionary duplicate if store already stocks this exact medicine name
            if (storeByNormalizedName.containsKey(entry.brandNormalized)) continue
            val scored = scoreDictionaryEntry(entry, qLower, qCompact, qPhonetic, qTokens)
            if (scored != null) {
                // Place dictionary-only items cleanly right after exact/prefix store hits,
                // or ahead of weak fuzzy store hits when dictionary has an exact prefix match.
                hits.add(
                    MedicineSearchHit.DictionaryMatch(
                        entry = entry,
                        score = 180 + scored.first,
                        matchHint = scored.second,
                        existingStoreProduct = null
                    )
                )
            }
        }

        return hits
            .sortedWith(compareBy<MedicineSearchHit> { it.score }.thenBy { it.displayName.lowercase(Locale.ROOT) })
            .take(maxResults)
    }

    /**
     * Catalog lookup for Add Medicine & Inventory Dictionary Quick-Add:
     * Searches the built-in Indian medicine dictionary in dictionary order,
     * tagging items that already exist in store stock.
     */
    fun searchCatalogForForm(
        entries: List<DictionaryMedicine>,
        storeProducts: List<Product>,
        query: String,
        excludeAlreadyStocked: Boolean = false,
        maxResults: Int = 10
    ): List<MedicineSearchHit.DictionaryMatch> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val qLower = trimmed.lowercase(Locale.ROOT)
        val qCompact = normalizeCompact(qLower)
        val qPhonetic = phoneticNormalize(qLower)
        val qTokens = tokenize(qLower)

        val storeByNormalizedName = HashMap<String, Product>(storeProducts.size)
        for (p in storeProducts) {
            storeByNormalizedName[normalizeCompact(p.name)] = p
        }

        val matches = ArrayList<MedicineSearchHit.DictionaryMatch>(maxResults + 6)
        for (entry in entries) {
            val existing = storeByNormalizedName[entry.brandNormalized]
            if (excludeAlreadyStocked && existing != null) continue
            val scored = scoreDictionaryEntry(entry, qLower, qCompact, qPhonetic, qTokens)
            if (scored != null) {
                matches.add(
                    MedicineSearchHit.DictionaryMatch(
                        entry = entry,
                        score = scored.first,
                        matchHint = scored.second,
                        existingStoreProduct = existing
                    )
                )
            }
        }

        return matches
            .sortedWith(compareBy<MedicineSearchHit.DictionaryMatch> { it.score }.thenBy { it.entry.brandLower })
            .take(maxResults)
    }

    /**
     * Dictionary-style ranking for existing store inventory filtering.
     */
    fun filterAndRankStoreProducts(
        products: List<Product>,
        batches: List<Batch>,
        query: String
    ): List<Product> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return products

        val qLower = trimmed.lowercase(Locale.ROOT)
        val qCompact = normalizeCompact(qLower)
        val qPhonetic = phoneticNormalize(qLower)
        val qTokens = tokenize(qLower)
        val batchesByProduct = batches.groupBy { it.productId }

        return products.mapNotNull { product ->
            val productBatches = batchesByProduct[product.id].orEmpty()
            val scored = scoreStoreProduct(product, productBatches, qLower, qCompact, qPhonetic, qTokens)
            if (scored != null) product to scored.first else null
        }.sortedWith(compareBy<Pair<Product, Int>> { it.second }.thenBy { it.first.name.lowercase(Locale.ROOT) })
            .map { it.first }
    }

    private fun scoreDictionaryEntry(
        entry: DictionaryMedicine,
        qLower: String,
        qCompact: String,
        qPhonetic: String,
        qTokens: List<String>
    ): Pair<Int, String>? {
        val brand = entry.brandLower
        val salt = entry.saltLower

        if (brand == qLower || entry.brandNormalized == qCompact) {
            return 0 to "Exact Match"
        }
        if (brand.startsWith(qLower) || (qCompact.length >= 2 && entry.brandNormalized.startsWith(qCompact))) {
            return 10 to "Brand"
        }
        if (entry.brandTokens.any { it.startsWith(qLower) }) {
            return 25 to "Brand"
        }
        if (salt.startsWith(qLower) || entry.saltTokens.any { it.startsWith(qLower) }) {
            return 45 to "Salt Match"
        }
        if (brand.contains(qLower)) {
            return 65 to "Brand"
        }
        if (salt.contains(qLower)) {
            return 85 to "Salt Match"
        }
        if (qTokens.size > 1 && qTokens.all { tok -> brand.contains(tok) || salt.contains(tok) }) {
            return 95 to "Salt Match"
        }
        if (entry.manufacturerLower.startsWith(qLower)) {
            return 115 to entry.manufacturer
        }

        if (qPhonetic.length >= 3) {
            if (entry.brandPhonetic.startsWith(qPhonetic) || entry.brandPhonetic.contains(qPhonetic)) {
                return 130 to "Close Match"
            }
            if (entry.saltPhonetic.startsWith(qPhonetic) || entry.saltPhonetic.contains(qPhonetic)) {
                return 145 to "Salt Close Match"
            }
        }

        if (qLower.length >= 4) {
            val minBrandDist = entry.brandTokens
                .filter { it.length >= 3 }
                .minOfOrNull { token ->
                    val prefix = token.take(min(token.length, qLower.length + 1))
                    min(levenshtein(qLower, token), levenshtein(qLower, prefix))
                } ?: Int.MAX_VALUE
            val maxAllowed = if (qLower.length >= 6) 2 else 1
            if (minBrandDist <= maxAllowed) {
                return (155 + minBrandDist) to "Did you mean?"
            }

            val minSaltDist = entry.saltTokens
                .filter { it.length >= 4 }
                .minOfOrNull { token ->
                    val prefix = token.take(min(token.length, qLower.length + 1))
                    min(levenshtein(qLower, token), levenshtein(qLower, prefix))
                } ?: Int.MAX_VALUE
            if (minSaltDist <= maxAllowed) {
                return (165 + minSaltDist) to "Salt Match"
            }
        }

        return null
    }

    private fun scoreStoreProduct(
        product: Product,
        productBatches: List<Batch>,
        qLower: String,
        qCompact: String,
        qPhonetic: String,
        qTokens: List<String>
    ): Pair<Int, String>? {
        val brand = product.name.lowercase(Locale.ROOT)
        val brandNorm = normalizeCompact(brand)
        val salt = product.genericName.lowercase(Locale.ROOT)
        val brandTokens = tokenize(brand)
        val saltTokens = tokenize(salt)

        if (brand == qLower || brandNorm == qCompact) {
            return 0 to "In Store"
        }
        if (brand.startsWith(qLower) || (qCompact.length >= 2 && brandNorm.startsWith(qCompact))) {
            return 10 to "In Store"
        }
        if (brandTokens.any { it.startsWith(qLower) }) {
            return 25 to "In Store"
        }
        if (salt.startsWith(qLower) || saltTokens.any { it.startsWith(qLower) }) {
            return 45 to "Salt in Store"
        }
        if (brand.contains(qLower)) {
            return 65 to "In Store"
        }
        if (salt.contains(qLower)) {
            return 80 to "Salt in Store"
        }
        if (qTokens.size > 1 && qTokens.all { tok -> brand.contains(tok) || salt.contains(tok) }) {
            return 90 to "Salt in Store"
        }
        if (product.code.lowercase(Locale.ROOT).contains(qLower) ||
            product.hsnCode.lowercase(Locale.ROOT).startsWith(qLower)
        ) {
            return 100 to "Code / HSN"
        }
        if (productBatches.any { it.batchNumber.lowercase(Locale.ROOT).contains(qLower) }) {
            return 105 to "Batch Match"
        }
        if (product.manufacturer.lowercase(Locale.ROOT).contains(qLower) ||
            product.category.lowercase(Locale.ROOT).contains(qLower)
        ) {
            return 115 to "Category / Mfg"
        }

        if (qPhonetic.length >= 3) {
            val brandPhonetic = phoneticNormalize(brand)
            val saltPhonetic = phoneticNormalize(salt)
            if (brandPhonetic.contains(qPhonetic) || saltPhonetic.contains(qPhonetic)) {
                return 135 to "Close Match"
            }
        }

        if (qLower.length >= 4) {
            val maxAllowed = if (qLower.length >= 6) 2 else 1
            val minDist = (brandTokens + saltTokens)
                .filter { it.length >= 4 }
                .minOfOrNull { token ->
                    val prefix = token.take(min(token.length, qLower.length + 1))
                    min(levenshtein(qLower, token), levenshtein(qLower, prefix))
                } ?: Int.MAX_VALUE
            if (minDist <= maxAllowed) {
                return (160 + minDist) to "Close Match"
            }
        }

        return null
    }

    internal fun normalizeCompact(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input.lowercase(Locale.ROOT)) {
            if (ch.isLetterOrDigit()) sb.append(ch)
        }
        return sb.toString()
    }

    internal fun tokenize(input: String): List<String> =
        input.split(' ', '-', '+', '/', '(', ')', '.', ',').filter { it.isNotBlank() }

    internal fun phoneticNormalize(input: String): String {
        val s = normalizeCompact(input)
            .replace("ph", "f")
            .replace("ce", "se")
            .replace("ci", "si")
            .replace("y", "i")
            .replace("z", "s")
            .replace("q", "k")
        if (s.isEmpty()) return ""
        val out = StringBuilder(s.length)
        var prev = '\u0000'
        for (ch in s) {
            if (ch != prev) {
                out.append(ch)
                prev = ch
            }
        }
        return out.toString()
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            System.arraycopy(curr, 0, prev, 0, prev.size)
        }
        return prev[b.length]
    }
}
