package com.kiboch.spades.data

internal enum class NetworkQuality { OFFLINE, UNKNOWN, SLOW, STABLE }

internal fun classifyNetwork(hasValidatedInternet: Boolean, downstreamKbps: Int): NetworkQuality = when {
    !hasValidatedInternet -> NetworkQuality.OFFLINE
    downstreamKbps in 1 until 1500 -> NetworkQuality.SLOW
    else -> NetworkQuality.STABLE
}
