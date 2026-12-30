package com.fpclient.android.suunto

import com.fpclient.android.garmin.GarminConnectSync.Outcome
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuuntoWorkerTest {
    @Test
    fun `an empty periodic check without instant delivery is repeated once`() {
        assertTrue(SuuntoWorker.needsFollowUp(Outcome.EMPTY, oneTime = false, instantDelivery = false))
    }

    @Test
    fun `one-time runs, instant delivery and other outcomes are not repeated`() {
        assertFalse(SuuntoWorker.needsFollowUp(Outcome.EMPTY, oneTime = true, instantDelivery = false))
        assertFalse(SuuntoWorker.needsFollowUp(Outcome.EMPTY, oneTime = false, instantDelivery = true))
        assertFalse(SuuntoWorker.needsFollowUp(Outcome.DONE, oneTime = false, instantDelivery = false))
        assertFalse(SuuntoWorker.needsFollowUp(Outcome.RETRY, oneTime = false, instantDelivery = false))
    }
}
