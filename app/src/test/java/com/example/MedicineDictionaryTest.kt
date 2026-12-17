package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.domain.models.Product
import com.example.util.MedicineDictionary
import com.example.util.MedicineSearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicineDictionaryTest {

    @Test
    fun `loads bundled Indian medicine dictionary from assets cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entries = MedicineDictionary.ensureLoaded(context)
        assertTrue("Expected at least 150 bundled medicines, got ${entries.size}", entries.size >= 150)
        assertTrue(entries.any { it.brandName == "Dolo 650" && it.genericSalt.contains("Paracetamol") })
        assertTrue(entries.any { it.brandName == "Augmentin 625 Duo" })
    }

    @Test
    fun `dictionary ranks prefix matches before mid-word and salt matches`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entries = MedicineDictionary.ensureLoaded(context)

        val hits = MedicineDictionary.searchCatalogForForm(
            entries = entries,
            storeProducts = emptyList(),
            query = "Dolo",
            maxResults = 10
        )

        assertTrue(hits.isNotEmpty())
        assertTrue(hits.first().entry.brandName.startsWith("Dolo", ignoreCase = true))
    }

    @Test
    fun `generic salt query finds matching brand formulations immediately`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entries = MedicineDictionary.ensureLoaded(context)

        val hits = MedicineDictionary.searchCatalogForForm(
            entries = entries,
            storeProducts = emptyList(),
            query = "Pantoprazole",
            maxResults = 10
        )

        assertTrue(hits.isNotEmpty())
        assertTrue(hits.any { it.entry.brandName == "Pan-D" || it.entry.brandName == "Pantocid 40" })
    }

    @Test
    fun `phonetic and spelling tolerance finds medicine even with typos`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entries = MedicineDictionary.ensureLoaded(context)

        val hits = MedicineDictionary.searchCatalogForForm(
            entries = entries,
            storeProducts = emptyList(),
            query = "azitromicin",
            maxResults = 10
        )

        assertTrue("Expected typo query 'azitromicin' to match Azithromycin brands", hits.isNotEmpty())
        assertTrue(hits.any { it.entry.genericSalt.contains("Azithromycin", ignoreCase = true) })
    }

    @Test
    fun `counter search puts store stock first and avoids duplicating same brand from catalog`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entries = MedicineDictionary.ensureLoaded(context)

        val storeProducts = listOf(
            Product(
                id = "p_dolo",
                name = "Dolo 650",
                genericName = "Paracetamol 650mg",
                totalStock = 40,
                sellingPrice = 33.75
            )
        )

        val hits = MedicineDictionary.searchForCounter(
            entries = entries,
            storeProducts = storeProducts,
            batches = emptyList(),
            query = "Dolo",
            maxResults = 10
        )

        assertTrue(hits.isNotEmpty())
        assertTrue(hits.first() is MedicineSearchHit.StoreMatch)
        assertEquals("Dolo 650", hits.first().displayName)

        // Dolo 650 should not appear a second time as a non-stocked DictionaryMatch
        val duplicateDictHit = hits.filterIsInstance<MedicineSearchHit.DictionaryMatch>()
            .any { it.entry.brandName == "Dolo 650" }
        assertFalse(duplicateDictHit)

        // Other dictionary Dolo items (e.g. Dolo 500) still appear instantly
        assertTrue(
            hits.filterIsInstance<MedicineSearchHit.DictionaryMatch>()
                .any { it.entry.brandName == "Dolo 500" }
        )
    }
}
