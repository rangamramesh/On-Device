package com.ramesh.ondeviceai

import com.ramesh.gemmarouter.router.RoutingPolicy
import com.ramesh.ondeviceai.data.RoutingPolicyStore
import com.ramesh.ondeviceai.ui.UiState
import com.ramesh.ondeviceai.ui.screens.policyLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingPolicyStoreTest {
    @Test
    fun `saved names round-trip and bad values use the default`() {
        RoutingPolicy.entries.forEach { assertEquals(it, RoutingPolicyStore.parse(it.name)) }
        assertEquals(RoutingPolicy.PREFER_ON_DEVICE, RoutingPolicyStore.parse(null))
        assertEquals(RoutingPolicy.PREFER_ON_DEVICE, RoutingPolicyStore.parse("OLD_NAME"))
    }

    @Test
    fun `phone only turns the cloud off in the UI`() {
        assertTrue(UiState(cloudAvailable = true).cloudUsable)
        assertFalse(UiState(cloudAvailable = true, routingPolicy = RoutingPolicy.ON_DEVICE_ONLY).cloudUsable)
        assertFalse(UiState(cloudAvailable = false, routingPolicy = RoutingPolicy.PREFER_CLOUD).cloudUsable)
    }

    @Test
    fun `each policy has a short label`() {
        assertEquals(listOf("Phone first", "Phone only", "Cloud first"), RoutingPolicy.entries.map(::policyLabel))
    }
}
