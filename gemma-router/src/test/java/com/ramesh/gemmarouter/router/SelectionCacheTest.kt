package com.ramesh.gemmarouter.router

import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.models.KeyValueStore
import com.ramesh.gemmarouter.models.ModelCatalog
import com.ramesh.gemmarouter.models.ModelSpec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionCacheTest {

    private class MemoryStore : KeyValueStore {
        val map = mutableMapOf<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    }

    private val spec = ModelSpec(
        id = "gemma3-1b", displayName = "G", huggingFaceRepo = "o/r", revision = "42d538a9".padEnd(40, '0'),
        fileName = "g.litertlm", sizeBytes = 584_417_280, sha256 = null, minRamGb = 6, supportsImages = false,
        license = "L", licenseUrl = "https://x", requiresLicenseAcceptance = true,
    )
    private val catalog = ModelCatalog(listOf(spec))
    private val key = SelectionKey("google/caiman:15/AP4A/1", "1.0(1)", listOf(SelectionKey.modelTag(spec)), SelectionLimits())
    private val chosen = Selection(Candidate(spec, ComputeBackend.GPU), ProbeResult(14.5, 640.0), listOf("chose"))

    @Test
    fun `second call uses the cache and does not probe`() = runTest {
        val cache = SelectionCache(MemoryStore(), nowMs = { 99L })
        var selects = 0
        val first = cache.getOrSelect(key, catalog) { selects++; chosen }
        val second = cache.getOrSelect(key, catalog) { selects++; chosen }

        assertFalse(first.second)
        assertTrue(second.second)
        assertEquals(1, selects)
        assertEquals("gemma3-1b/GPU", second.first.choice.toString())
        assertEquals(14.5, second.first.probe!!.decodeTokensPerSecond, 0.0)
        assertEquals(99L, cache.read(key)!!.savedAtMs)
    }

    @Test
    fun `an OS update, app update, model change or new limits re-selects`() = runTest {
        val cache = SelectionCache(MemoryStore())
        cache.getOrSelect(key, catalog) { chosen }
        listOf(
            key.copy(osBuild = "google/caiman:16/BP1A/2"),
            key.copy(appVersion = "1.1(2)"),
            key.copy(downloadedModels = emptyList()),
            key.copy(limits = SelectionLimits(minDecodeTokensPerSecond = 12.0)),
        ).forEach { changed -> assertNull("$changed", cache.read(changed)) }
    }

    @Test
    fun `use-the-cloud results are not cached`() = runTest {
        val cache = SelectionCache(MemoryStore())
        cache.getOrSelect(key, catalog) { chosen }
        cache.getOrSelect(key.copy(appVersion = "2"), catalog) { Selection(null, null, listOf("cloud")) }
        assertNull(cache.read(key.copy(appVersion = "2")))
        assertNull(cache.read(key)) // cleared
    }

    @Test
    fun `a cached model missing from the catalog is selected again`() = runTest {
        val cache = SelectionCache(MemoryStore())
        cache.getOrSelect(key, catalog) { chosen }
        var selected = false
        cache.getOrSelect(key, ModelCatalog(listOf(spec.copy(id = "other")))) { selected = true; chosen }
        assertTrue(selected)
    }

    @Test
    fun `corrupt cache entries are ignored`() {
        val store = MemoryStore()
        store.put("selection_key", key.asString())
        store.put("selection_choice", "garbage")
        assertNull(SelectionCache(store).read(key))
    }

    @Test
    fun `key text is stable regardless of model order`() {
        val a = key.copy(downloadedModels = listOf("b", "a"))
        val b = key.copy(downloadedModels = listOf("a", "b"))
        assertEquals(a.asString(), b.asString())
        assertEquals("gemma3-1b@42d538a9:584417280", SelectionKey.modelTag(spec))
    }
}
