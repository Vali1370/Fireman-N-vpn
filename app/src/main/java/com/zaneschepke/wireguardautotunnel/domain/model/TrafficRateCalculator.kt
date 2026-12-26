package com.zaneschepke.wireguardautotunnel.domain.model

/**
 * Calculates transfer rates from successive cumulative byte-counter samples.
 *
 * [sampledAtNanos] must come from a monotonic clock (for example,
 * SystemClock.elapsedRealtimeNanos()), never wall-clock time.
 */
data class TrafficCounterSample(
    val rxBytes: Long,
    val txBytes: Long,
    val sampledAtNanos: Long,
)

data class TrafficRate(
    val rxBytesPerSecond: Long,
    val txBytesPerSecond: Long,
)

/**
 * Stateful, engine-independent rate calculator. The first sample establishes a baseline;
 * callers should publish no rate until a second valid sample has arrived.
 */
class TrafficRateCalculator {
    private var previous: TrafficCounterSample? = null

    fun update(current: TrafficCounterSample): TrafficRate? {
        require(current.rxBytes >= 0L) { "RX counter cannot be negative" }
        require(current.txBytes >= 0L) { "TX counter cannot be negative" }
        require(current.sampledAtNanos >= 0L) { "Sample timestamp cannot be negative" }

        val baseline = previous
        if (baseline == null) {
            previous = current
            return null
        }

        val elapsedNanos = current.sampledAtNanos - baseline.sampledAtNanos
        // Ignore stale/out-of-order samples without moving the baseline backwards.
        if (elapsedNanos <= 0L) return null

        // A lower cumulative counter means the engine restarted or its counters were reset.
        val rxDelta = (current.rxBytes - baseline.rxBytes).coerceAtLeast(0L)
        val txDelta = (current.txBytes - baseline.txBytes).coerceAtLeast(0L)
        previous = current

        return TrafficRate(
            rxBytesPerSecond = bytesPerSecond(rxDelta, elapsedNanos),
            txBytesPerSecond = bytesPerSecond(txDelta, elapsedNanos),
        )
    }

    fun reset() {
        previous = null
    }

    private fun bytesPerSecond(bytes: Long, elapsedNanos: Long): Long =
        (bytes.toDouble() * NANOS_PER_SECOND / elapsedNanos.toDouble())
            .coerceAtMost(Long.MAX_VALUE.toDouble())
            .toLong()

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000.0
    }
}
