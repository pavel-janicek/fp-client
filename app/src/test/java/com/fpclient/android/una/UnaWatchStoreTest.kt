package com.fpclient.android.una

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only workouts recorded since the watch was linked are imported (maintainer, 2026-12-07). */
class UnaWatchStoreTest {

    /** A plain in-memory SharedPreferences, enough for [UnaWatchStore]. */
    private class MemoryPrefs : SharedPreferences {
        val map = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String, defValue: String?) = map[key] as String? ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = (map[key] as Set<String>?)?.toMutableSet() ?: defValues
        override fun getInt(key: String, defValue: Int) = map[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long) = map[key] as Long? ?: defValue
        override fun getFloat(key: String, defValue: Float) = map[key] as Float? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = map[key] as Boolean? ?: defValue
        override fun contains(key: String) = key in map
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val changes = mutableMapOf<String, Any?>()
            var clear = false
            override fun putString(key: String, value: String?) = apply { changes[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { changes[key] = values?.toSet() }
            override fun putInt(key: String, value: Int) = apply { changes[key] = value }
            override fun putLong(key: String, value: Long) = apply { changes[key] = value }
            override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
            override fun remove(key: String) = apply { changes[key] = null }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clear) map.clear()
                changes.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }
            }
        }
    }

    private val watch = UnaWatchDevice("AA:BB", "UNA Watch")

    @Test
    fun `choosing a watch starts the link now, choosing it again keeps it`() {
        val prefs = MemoryPrefs()
        val store = UnaWatchStore(prefs)
        store.choose(watch, nowMs = 1_000)
        assertEquals(1_000L, store.device.value!!.linkedAtEpochMs)
        store.markImported("a|1")
        store.choose(watch.copy(name = "Renamed"), nowMs = 9_000)
        assertEquals(1_000L, store.device.value!!.linkedAtEpochMs)
        assertTrue(store.isImported("a|1"))
        // The link time survives a restart.
        assertEquals(1_000L, UnaWatchStore(prefs).device.value!!.linkedAtEpochMs)
    }

    @Test
    fun `another watch starts over`() {
        val store = UnaWatchStore(MemoryPrefs())
        store.choose(watch, nowMs = 1_000)
        store.markImported("a|1")
        store.choose(UnaWatchDevice("CC:DD", "Other"), nowMs = 5_000)
        assertEquals(5_000L, store.device.value!!.linkedAtEpochMs)
        assertFalse(store.isImported("a|1"))
    }

    @Test
    fun `removing and adding the watch again links it anew`() {
        val store = UnaWatchStore(MemoryPrefs())
        store.choose(watch, nowMs = 1_000)
        store.forget()
        store.choose(watch, nowMs = 7_000)
        assertEquals(7_000L, store.device.value!!.linkedAtEpochMs)
    }

    @Test
    fun `only files saved since the link are read`() {
        assertFalse(UnaWatchFile("/a.fit", 1, modifiedEpochMs = 999).savedSince(1_000))
        assertTrue(UnaWatchFile("/a.fit", 1, modifiedEpochMs = 1_000).savedSince(1_000))
        // Undated: read, and the FIT start decides.
        assertTrue(UnaWatchFile("/a.fit", 1, modifiedEpochMs = 0).savedSince(1_000))
    }
}
