package com.ramesh.gemmarouter.firebase

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryableTest {
    @Test
    fun `quota and network problems are retryable`() {
        assertTrue(retryableFor("QuotaExceededException", null))
        assertTrue(retryableFor("ServerException", "HTTP 503 Service Unavailable"))
        assertTrue(retryableFor("RequestTimeoutException", "Request timed out"))
        assertTrue(retryableFor("IOException", "network is unreachable"))
    }

    @Test
    fun `setup and content problems are not`() {
        assertFalse(retryableFor("InvalidAPIKeyException", "bad key"))
        assertFalse(retryableFor("PromptBlockedException", "blocked"))
        assertFalse(retryableFor("ServiceDisabledException", "enable the API"))
        assertFalse(retryableFor("SomethingElse", "unknown"))
    }
}
