package com.kiboch.spades.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkQualityTest {
    @Test
    fun missingValidatedInternetIsOfflineEvenWhenLinkEstimateExists() {
        assertEquals(NetworkQuality.OFFLINE, classifyNetwork(hasValidatedInternet = false, downstreamKbps = 20_000))
    }

    @Test
    fun lowPositiveBandwidthIsSlow() {
        assertEquals(NetworkQuality.SLOW, classifyNetwork(hasValidatedInternet = true, downstreamKbps = 1499))
    }

    @Test
    fun thresholdAndUnknownBandwidthAreStable() {
        assertEquals(NetworkQuality.STABLE, classifyNetwork(hasValidatedInternet = true, downstreamKbps = 1500))
        assertEquals(NetworkQuality.STABLE, classifyNetwork(hasValidatedInternet = true, downstreamKbps = 0))
    }
}
