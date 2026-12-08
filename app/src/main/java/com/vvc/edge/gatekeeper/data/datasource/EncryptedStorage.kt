package com.vvc.edge.gatekeeper.data.datasource

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.vvc.edge.gatekeeper.domain.model.FaceVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Almacenamiento cifrado local del vector patrón biométrico.
 *
 * La inicialización de [EncryptedSharedPreferences] no se realiza en el constructor: se ejecuta
 * de forma explícita mediante [initialize] en [Dispatchers.IO], de modo que ninguna operación de
 * creación de claves ni de descifrado bloquee el hilo principal (regla del README §3.A).
 *
 * Política de fallo (fail-closed, sin destrucción de datos):
 *  - Si la creación de las preferencias cifradas falla (p. ej. Keystore corrupto), la instancia
 *    queda marcada como no disponible y no se reintenta automáticamente: [saveFaceVector]
 *    lanza [IllegalStateException] y [getFaceVector] devuelve null (nunca se otorga acceso).
 *  - No se borra ningún dato persistido salvo orden explícita del propietario.
 *
 * La factoría de preferencias es inyectable (p. ej. en tests); por defecto crea
 * EncryptedSharedPreferences con el Context dado.
 */
class EncryptedStorage(
    private val context: Context? = null,
    private val preferencesFactory: () -> SharedPreferences = {
        createEncryptedPreferences(
            requireNotNull(context) { "EncryptedStorage requires a Context when using the default encrypted preferences factory" }
        )
    }
) {

    @Volatile
    private var preferences: SharedPreferences? = null

    @Volatile
    private var unavailable = false

    /**
     * Crea (una sola vez) las preferencias cifradas fuera del hilo principal.
     *
     * @return true si el almacenamiento quedó disponible; false si la inicialización falló.
     *         El fallo queda fijado: llamadas posteriores devuelven false sin reintentar.
     */
    suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        when {
            preferences != null -> true
            unavailable -> false
            else -> runCatching { preferencesFactory() }
                .onSuccess { preferences = it }
                .onFailure { unavailable = true }
                .isSuccess
        }
    }

    /** Indica si [initialize] se completó con éxito. */
    fun isAvailable(): Boolean = preferences != null

    /**
     * Persiste el vector patrón tras validarlo (128 valores finitos).
     *
     * @throws IllegalArgumentException si el vector no es válido (contrato original conservado).
     * @throws IllegalStateException si el almacenamiento no está disponible.
     */
    fun saveFaceVector(vector: FloatArray) {
        val validatedVector = requireNotNull(FaceVector.from(vector)) {
            "Only finite face vectors with ${FaceVector.DIMENSION} values can be stored"
        }
        val prefs = requireNotNull(preferences) {
            "Encrypted storage is not available; initialize() must succeed before saving"
        }
        val vectorString = validatedVector.data.joinToString(",")
        prefs.edit().putString(PATTERN_VECTOR_KEY, vectorString).apply()
    }

    /**
     * Devuelve el vector patrón persistido, o null si no existe, si el almacenamiento no está
     * disponible o si el registro persistido está corrupto o no es válido.
     */
    fun getFaceVector(): FloatArray? {
        val vectorString = preferences?.getString(PATTERN_VECTOR_KEY, null) ?: return null
        val values = vectorString.split(",").map { token ->
            token.toFloatOrNull() ?: return null
        }.toFloatArray()
        return FaceVector.from(values)?.data
    }

    private companion object {
        const val PATTERN_VECTOR_KEY = "pattern_vector"
        const val PREFS_FILE_NAME = "vvc_gatekeeper_secure_prefs"

        /** Factoría por defecto: EncryptedSharedPreferences con MasterKey AES-256-GCM. */
        fun createEncryptedPreferences(context: Context): SharedPreferences {
            val appContext = context.applicationContext
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                appContext,
                PREFS_FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }
}
