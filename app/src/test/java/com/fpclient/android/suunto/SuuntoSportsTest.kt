package com.fpclient.android.suunto

import com.fpclient.android.data.dto.ActivityTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SuuntoSportsTest {

    @Test
    fun mapsCommonSports() {
        assertEquals("RUN", SuuntoSports.fitPubActivityType(22)) // trail running
        assertEquals("RIDE", SuuntoSports.fitPubActivityType(99)) // gravel cycling
        assertEquals("WALK", SuuntoSports.fitPubActivityType(24)) // Nordic walking
        assertEquals("HIKE", SuuntoSports.fitPubActivityType(70)) // trekking
        assertEquals("SWIM", SuuntoSports.fitPubActivityType(85)) // open water
        assertEquals("NORDIC_SKI", SuuntoSports.fitPubActivityType(117)) // skate skiing
        assertEquals("BACKCOUNTRY_SKI", SuuntoSports.fitPubActivityType(31)) // ski touring
        assertEquals("CANOEING", SuuntoSports.fitPubActivityType(14)) // paddling
        assertEquals("WORKOUT", SuuntoSports.fitPubActivityType(23)) // gym
    }

    @Test
    fun leavesUnknownToFitPub() {
        assertNull(SuuntoSports.fitPubActivityType(68)) // multisport
        assertNull(SuuntoSports.fitPubActivityType(33)) // soccer
        assertNull(SuuntoSports.fitPubActivityType(999))
        assertNull(SuuntoSports.fitPubActivityType(null))
    }

    @Test
    fun onlyKnownFitPubTypes() {
        (0..200).mapNotNull { SuuntoSports.fitPubActivityType(it) }
            .forEach { assertTrue(it, it in ActivityTypes.ALL) }
    }
}
