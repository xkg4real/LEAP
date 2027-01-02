package io.github.xkg4real.leap.ownkey

import org.junit.Assert.*
import org.junit.Test

class TaskSpendTest {
    @Test fun usageMissingIsNotFreeAndUnbilledErrorsAreFree() {
        val amount = TaskSpend().record(0.000012).record(null).record(0.0).record(Double.NaN).record(-0.5)
        assertEquals(5, amount.calls)
        assertEquals(3, amount.unknown)
        assertEquals(0.000012, amount.usd, 1e-10)
    }
}
