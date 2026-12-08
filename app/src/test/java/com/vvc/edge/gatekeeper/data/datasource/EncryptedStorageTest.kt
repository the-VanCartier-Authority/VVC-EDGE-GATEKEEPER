package com.vvc.edge.gatekeeper.data.datasource

import android.content.Context
import android.content.SharedPreferences
import com.vvc.edge.gatekeeper.domain.model.FaceVector
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests unitarios JVM de EncryptedStorage usando una implementación fake de SharedPreferences
 * inyectada como factoría (seam de test). La factoría real (EncryptedSharedPreferences + MasterKey)
 * solo puede validarse en dispositivo/emulador y queda cubierta por la Etapa 07.
 */
class EncryptedStorageTest {

    private val unusedContext: Context = null as Context

    private fun storageWith(fake: SharedPreferences, keystoreFails: Boolean = false): EncryptedStorage =
        EncryptedStorage(context = unusedContext) {
            if (keystoreFails) error("simulated keystore failure")
            fake
        }

    @Test
    fun initializeSucceedsAndStorageIsAvailable() = runTest {
        val storage = storageWith(FakeSharedPreferences())

        assertTrue(storage.initialize())
        assertTrue(storage.isAvailable())
    }

    @Test
    fun saveAndGetRoundTripPreservesVector() = runTest {
        val storage = storageWith(FakeSharedPreferences())
        storage.initialize()

        val vector = FloatArray(FaceVector.DIMENSION) { it * 0.01f }
        storage.saveFaceVector(vector)

        val restored = storage.getFaceVector()
        assertTrue(vector.contentEquals(restored))
    }

    @Test
    fun saveBeforeInitializationIsRejected() = runTest {
        val storage = storageWith(FakeSharedPreferences())

        var thrown: IllegalStateException? = null
        try {
            storage.saveFaceVector(FloatArray(FaceVector.DIMENSION))
        } catch (e: IllegalStateException) {
            thrown = e
        }
        assertTrue(thrown != null && thrown.message!!.contains("not available"))
    }

    @Test
    fun getBeforeInitializationReturnsNull() = runTest {
        val storage = storageWith(FakeSharedPreferences())

        assertNull(storage.getFaceVector())
    }

    @Test
    fun initializationFailureIsLatchedAndFailsClosed() = runTest {
        val storage = storageWith(FakeSharedPreferences(), keystoreFails = true)

        assertFalse(storage.initialize())
        // El fallo queda fijado: no se reintenta y el acceso sigue denegado.
        assertFalse(storage.initialize())
        assertFalse(storage.isAvailable())
        assertNull(storage.getFaceVector())
    }

    @Test
    fun corruptedTokensReturnNull() = runTest {
        val fake = FakeSharedPreferences()
        fake.directPut("pattern_vector", "0.1,not-a-number,0.3")
        val storage = storageWith(fake)
        storage.initialize()

        assertNull(storage.getFaceVector())
    }

    @Test
    fun persistedVectorWithWrongDimensionReturnsNull() = runTest {
        val fake = FakeSharedPreferences()
        fake.directPut("pattern_vector", (0 until FaceVector.DIMENSION - 1).joinToString(",") { "0.5" })
        val storage = storageWith(fake)
        storage.initialize()

        assertNull(storage.getFaceVector())
    }

    @Test
    fun invalidVectorIsRejectedOnSave() = runTest {
        val storage = storageWith(FakeSharedPreferences())
        storage.initialize()

        var thrown: IllegalArgumentException? = null
        try {
            storage.saveFaceVector(FloatArray(FaceVector.DIMENSION - 1))
        } catch (e: IllegalArgumentException) {
            thrown = e
        }
        assertTrue(thrown != null)
        assertNull(storage.getFaceVector())
    }

    @Test
    fun invalidVectorIsRejectedWithoutTouchingStorage() = runTest {
        val fake = FakeSharedPreferences()
        val storage = storageWith(fake)
        storage.initialize()

        val nanVector = FloatArray(FaceVector.DIMENSION).apply { this[5] = Float.NaN }
        try {
            storage.saveFaceVector(nanVector)
        } catch (expected: IllegalArgumentException) {
            // contrato original: rechazo explícito
        }
        assertFalse(fake.containsKey("pattern_vector"))
    }
}

/** SharedPreferences de mentira para tests JVM (mapa en memoria, sin Android). */
private class FakeSharedPreferences : SharedPreferences {

    private val data = mutableMapOf<String, Any?>()

    fun directPut(key: String, value: String) {
        data[key] = value
    }

    fun containsKey(key: String): Boolean = data.containsKey(key)

    override fun getAll(): MutableMap<String, *> = data

    override fun getString(key: String?, defValue: String?): String? =
        data[key] as? String ?: defValue

    override fun getStringSet(key: String?, defValue: Set<String>?): Set<String>? =
        @Suppress("UNCHECKED_CAST")
        (data[key] as? Set<String>) ?: defValue

    override fun getInt(key: String?, defValue: Int): Int =
        (data[key] as? Int) ?: defValue

    override fun getLong(key: String?, defValue: Long): Long =
        (data[key] as? Long) ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float =
        (data[key] as? Float) ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        (data[key] as? Boolean) ?: defValue

    override fun contains(key: String?): Boolean = data.containsKey(key)

    override fun edit(): SharedPreferences.Editor = FakeEditor()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    private inner class FakeEditor : SharedPreferences.Editor {
        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            if (key != null) data[key] = value
            return this
        }

        override fun putStringSet(key: String?, values: Set<String>?): SharedPreferences.Editor {
            if (key != null) data[key] = values
            return this
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
            if (key != null) data[key] = value
            return this
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
            if (key != null) data[key] = value
            return this
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
            if (key != null) data[key] = value
            return this
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
            if (key != null) data[key] = value
            return this
        }

        override fun remove(key: String?): SharedPreferences.Editor {
            if (key != null) data.remove(key)
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            data.clear()
            return this
        }

        override fun commit(): Boolean = true

        override fun apply() = Unit
    }
}
