package com.example.eplmatchcenter.data.repository

/**
 * Result of a refresh attempt for one endpoint.
 */
data class EndpointStatus(
    val endpoint: String,
    val ok: Boolean,
    val httpCode: Int? = null,
    val message: String? = null,
)

/**
 * Aggregated result of a full data refresh. [anyDataAvailable] is true when
 * at least one endpoint succeeded, in which case caches were updated and the
 * widget must be re-rendered even if other endpoints failed (partial data
 * beats no data, and failures are surfaced on the connection status screen).
 *
 * [apiKeyMissing] is a v1 (API-Ninjas) relic kept for DataStore/back-compat;
 * the proxy migration needs no keys, so it is always false.
 */
data class RefreshOutcome(
    val success: Boolean,
    val anyDataAvailable: Boolean,
    val apiKeyMissing: Boolean,
    val fetchedAtMillis: Long,
    val endpoints: List<EndpointStatus>,
)

object RefreshMessages {
    const val PROXY_UNREACHABLE = "Data proxy unreachable. Showing the last cached data."
    const val NETWORK = "Network unreachable. Showing the last cached data."
    const val EMPTY = "The proxy returned no data for this request."
    fun serverError(code: Int) = "Proxy error (HTTP $code)."
}
