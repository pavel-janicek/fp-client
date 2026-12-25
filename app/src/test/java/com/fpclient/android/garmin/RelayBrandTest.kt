package com.fpclient.android.garmin

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayBrandTest {

    @Test
    fun suuntoAttribution_namesBrandAndModelOnly() {
        assertEquals("Suunto Vertical", RelayBrand.SUUNTO.attribution("Suunto Vertical"))
        assertEquals("Suunto Race S", RelayBrand.SUUNTO.attribution("Race S"))
        assertEquals("Suunto", RelayBrand.SUUNTO.attribution(null))
        assertEquals("Suunto", RelayBrand.SUUNTO.attribution(" "))
    }

    @Test
    fun garminAttribution_unchanged() {
        assertEquals("Garmin Forerunner 55", RelayBrand.GARMIN.attribution("Forerunner 55"))
        assertEquals(GarminConnectSync.attribution("Fenix 8"), RelayBrand.GARMIN.attribution("Fenix 8"))
    }

    @Test
    fun wakeTags_matchTheRelay() {
        assertEquals("fitpub-garmin", RelayBrand.GARMIN.wakeTag)
        assertEquals("fitpub-suunto", RelayBrand.SUUNTO.wakeTag)
        assertEquals(GarminConnectSync.WAKE_TAG, RelayBrand.GARMIN.wakeTag)
    }

    @Test
    fun suuntoMeta_decodes() {
        val meta = Json { ignoreUnknownKeys = true }.decodeFromString<GarminFileMeta>(
            """{"summaryId":"6b1aac5a56165a1f2ffa001e","fileType":"FIT","deviceName":"Suunto Vertical",""" +
                """"startTimeInSeconds":1796910127,"source":"suunto","suuntoActivityId":3}""",
        )
        assertEquals("suunto", meta.source)
        assertEquals(3, meta.suuntoActivityId)
        assertNull(meta.activityType)
    }
}
