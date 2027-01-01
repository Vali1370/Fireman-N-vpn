package com.zaneschepke.wireguardautotunnel.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TrafficRateCalculatorTest {
    @Test
    fun firstSampleOnlyEstablishesBaseline() {
        val calculator = TrafficRateCalculator()
        assertNull(calculator.update(TrafficCounterSample(100, 50, 1_000_000_000)))
    }

    @Test
    fun calculatesRxAndTxBytesPerSecondFromMonotonicSamples() {
        val calculator = TrafficRateCalculator()
        calculator.update(TrafficCounterSample(1_000, 500, 2_000_000_000))

        val rate = calculator.update(TrafficCounterSample(3_000, 1_000, 4_000_000_000))

        assertEquals(1_000L, rate?.rxBytesPerSecond)
        assertEquals(250L, rate?.txBytesPerSecond)
    }

    @Test
    fun counterResetDoesNotProduceNegativeRate() {
        val calculator = TrafficRateCalculator()
        calculator.update(TrafficCounterSample(10_000, 8_000, 1_000_000_000))

        val rate = calculator.update(TrafficCounterSample(100, 200, 2_000_000_000))

        assertEquals(0L, rate?.rxBytesPerSecond)
        assertEquals(0L, rate?.txBytesPerSecond)
    }

    @Test
    fun outOfOrderSampleIsIgnoredWithoutMovingBaseline() {
        val calculator = TrafficRateCalculator()
        calculator.update(TrafficCounterSample(1_000, 1_000, 2_000_000_000))

        assertNull(calculator.update(TrafficCounterSample(9_000, 9_000, 1_000_000_000)))
        val rate = calculator.update(TrafficCounterSample(3_000, 2_000, 4_000_000_000))

        assertEquals(1_000L, rate?.rxBytesPerSecond)
        assertEquals(500L, rate?.txBytesPerSecond)
    }

    @Test
    fun rejectsNegativeCounters() {
        assertThrows(IllegalArgumentException::class.java) {
            TrafficRateCalculator().update(TrafficCounterSample(-1, 0, 1))
        }
    }

    @Test
    fun resetClearsTheBaseline() {
        val calculator = TrafficRateCalculator()
        calculator.update(TrafficCounterSample(1_000, 1_000, 1_000_000_000))
        calculator.reset()

        assertNull(calculator.update(TrafficCounterSample(5_000, 5_000, 2_000_000_000)))
    }
}
