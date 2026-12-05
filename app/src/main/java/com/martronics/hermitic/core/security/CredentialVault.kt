package com.martronics.hermitic.core.security

import com.martronics.hermitic.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

data class ConnectionConfig(
    val baseUrl: String = "",
    val apiServerKey: String = "",
    val cfAccessClientId: String = "",
    val cfAccessClientSecret: String = "",
    val mtlsAlias: String = "",
    val biometricLockEnabled: Boolean = false,
    val flagSecureEnabled: Boolean = !BuildConfig.DEBUG,
    val biometricGraceSeconds: Int = DEFAULT_GRACE_SECONDS,
) {
    val isConfigured: Boolean
        get() = baseUrl.isNotBlank() && apiServerKey.isNotBlank()

    override fun toString(): String = buildString {
        append("ConnectionConfig(")
        append("baseUrl='").append(baseUrl).append(", ")
        append("apiServerKey=").append(if (apiServerKey.isBlank()) "<empty>" else "***").append(", ")
        append("cfAccessClientId=").append(if (cfAccessClientId.isBlank()) "<empty>" else "***").append(", ")
        append("cfAccessClientSecret=").append(if (cfAccessClientSecret.isBlank()) "<empty>" else "***").append(", ")
        append("mtlsAlias='").append(mtlsAlias).append(", ")
        append("biometricLockEnabled=").append(biometricLockEnabled).append(", ")
        append("flagSecureEnabled=").append(flagSecureEnabled).append(", ")
        append("biometricGraceSeconds=").append(biometricGraceSeconds)
        append(")")
    }

    companion object {
        const val DEFAULT_GRACE_SECONDS = 30
    }
}

sealed interface VaultState {
    /** Initial sink: EncryptedSharedPreferences/Keystore creation + read happen off the main thread. */
    data object Loading : VaultState
    data class Ready(val config: ConnectionConfig) : VaultState
}

/** Creates the encrypted prefs store. Construction is lazy; the first access does Keystore I/O. */
fun interface SecretStoreFactory {
    fun create(): SecretStore
}

sealed interface UrlValidationResult {
    data class Valid(val normalizedUrl: String) : UrlValidationResult
    data class Invalid(val reason: String) : UrlValidationResult
}

@Singleton
class CredentialVault @Inject constructor(
    private val secretStoreFactory: SecretStoreFactory,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<VaultState>(VaultState.Loading)
    val state: StateFlow<VaultState> = _state.asStateFlow()

    private val _config = MutableStateFlow(ConnectionConfig())
    val config: StateFlow<ConnectionConfig> = _config.asStateFlow()

    @Volatile
    private var store: SecretStore? = null

    /**
     * Synchronous bootstrap for tests (and one-shot integrations) that hand over an already
     * constructed [SecretStore]. Production callers use the injected [SecretStoreFactory] so the
     * Keystore/prefs creation happens on an IO dispatcher off the main thread.
     */
    constructor(store: SecretStore) : this(SecretStoreFactory { store }) {
        runBlocking { ready() }
    }

    init {
        scope.launch {
            val created = runCatching { secretStoreFactory.create() }.getOrNull()
            if (created == null) {
                // Never wedge the app on a Keystore/prefs failure: boot into onboarding and let
                // saveConnection surface a friendly error instead of spinning forever.
                _config.value = ConnectionConfig()
                _state.value = VaultState.Ready(_config.value)
                return@launch
            }
            store = created
            val loaded = runCatching { readConfig(created) }.getOrDefault(ConnectionConfig())
            _config.value = loaded
            _state.value = VaultState.Ready(loaded)
        }
    }

    /** Suspends until the vault has finished reading the Keystore-backed prefs (tests/boot). */
    suspend fun ready(): VaultState {
        if (_state.value is VaultState.Ready) return _state.value
        return _state.first { it is VaultState.Ready }
    }

    fun currentConfig(): ConnectionConfig = _config.value

    fun saveConnection(
        rawBaseUrl: String,
        apiServerKey: String,
        cfAccessClientId: String = "",
        cfAccessClientSecret: String = "",
        mtlsAlias: String = "",
    ): UrlValidationResult {
        val validation = validateHttpsUrl(rawBaseUrl)
        if (validation is UrlValidationResult.Invalid) {
            return validation
        }
        val normalizedUrl = (validation as UrlValidationResult.Valid).normalizedUrl
        val trimmedKey = apiServerKey.trim()
        require(trimmedKey.isNotEmpty()) { "API Server Key must not be blank" }

        val target = store
            ?: return UrlValidationResult.Invalid("Secure storage is unavailable. Please try again.")
        target.putString(KEY_BASE_URL, normalizedUrl)
        target.putString(KEY_API_SERVER_KEY, trimmedKey)
        target.putString(KEY_CF_CLIENT_ID, cfAccessClientId.trim())
        target.putString(KEY_CF_CLIENT_SECRET, cfAccessClientSecret.trim())
        target.putString(KEY_MTLS_ALIAS, mtlsAlias.trim())

        _config.value = readConfig(target)
        _state.value = VaultState.Ready(_config.value)
        return validation
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        val target = store ?: return
        target.putBoolean(KEY_BIOMETRIC_ENABLED, enabled)
        emitConfig(readConfig(target))
    }

    fun setFlagSecureEnabled(enabled: Boolean) {
        val target = store ?: return
        target.putBoolean(KEY_FLAG_SECURE_ENABLED, enabled)
        emitConfig(readConfig(target))
    }

    fun setBiometricGraceSeconds(seconds: Int) {
        val target = store ?: return
        target.putInt(KEY_BIOMETRIC_GRACE_SECONDS, seconds.coerceAtLeast(0))
        emitConfig(readConfig(target))
    }

    fun clearAll() {
        store?.clear()
        emitConfig(ConnectionConfig())
    }

    /** Keeps the observable [VaultState] in lock-step with [ConnectionConfig] so UI collectors (and
     *  `MainActivity`'s FLAG_SECURE effect) re-evaluate when settings change at runtime. */
    private fun emitConfig(updated: ConnectionConfig) {
        _config.value = updated
        _state.value = VaultState.Ready(updated)
    }

    private fun readConfig(target: SecretStore): ConnectionConfig = ConnectionConfig(
        baseUrl = target.getString(KEY_BASE_URL).orEmpty(),
        apiServerKey = target.getString(KEY_API_SERVER_KEY).orEmpty(),
        cfAccessClientId = target.getString(KEY_CF_CLIENT_ID).orEmpty(),
        cfAccessClientSecret = target.getString(KEY_CF_CLIENT_SECRET).orEmpty(),
        mtlsAlias = target.getString(KEY_MTLS_ALIAS).orEmpty(),
        biometricLockEnabled = target.getBoolean(KEY_BIOMETRIC_ENABLED, false),
        flagSecureEnabled = target.getBoolean(KEY_FLAG_SECURE_ENABLED, !BuildConfig.DEBUG),
        biometricGraceSeconds = target.getInt(
            KEY_BIOMETRIC_GRACE_SECONDS,
            ConnectionConfig.DEFAULT_GRACE_SECONDS,
        ),
    )

    companion object {
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_API_SERVER_KEY = "api_server_key"
        private const val KEY_CF_CLIENT_ID = "cf_access_client_id"
        private const val KEY_CF_CLIENT_SECRET = "cf_access_client_secret"
        private const val KEY_MTLS_ALIAS = "mtls_alias"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_lock_enabled"
        private const val KEY_FLAG_SECURE_ENABLED = "flag_secure_enabled"
        private const val KEY_BIOMETRIC_GRACE_SECONDS = "biometric_grace_seconds"

        /**
         * Validates the endpoint URL.
         *
         * Cleartext `http://` is rejected everywhere except loopback aliases
         * (127.0.0.1 / localhost / 10.0.2.2) and only when [allowLoopbackCleartext] is true.
         * The default follows `BuildConfig.DEBUG` so debug emulator `adb reverse` testing works
         * while release builds stay strictly HTTPS-only.
         */
        fun validateHttpsUrl(
            rawUrl: String,
            allowLoopbackCleartext: Boolean = BuildConfig.DEBUG,
        ): UrlValidationResult {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) {
                return UrlValidationResult.Invalid("Endpoint URL is required.")
            }

            val parsed = runCatching { URI(trimmed) }.getOrNull()
                ?: return UrlValidationResult.Invalid("Endpoint URL is not a valid URI.")

            val scheme = parsed.scheme?.lowercase()
            if (scheme != "https" && scheme != "http") {
                return UrlValidationResult.Invalid("Endpoint URL must use https:// (or loopback http:// in debug).")
            }
            if (scheme == "http" && (!allowLoopbackCleartext || !isLoopbackHost(parsed.host))) {
                return UrlValidationResult.Invalid(
                    "Only https:// endpoints are allowed (cleartext HTTP is disabled).",
                )
            }

            val host = parsed.host
            if (host.isNullOrBlank()) {
                return UrlValidationResult.Invalid("Endpoint URL must include a valid hostname.")
            }

            if (!parsed.userInfo.isNullOrBlank()) {
                return UrlValidationResult.Invalid("Embedded credentials in the URL are not allowed.")
            }

            val portPart = if (parsed.port != -1) ":${parsed.port}" else ""
            val cleanPath = (parsed.rawPath ?: "").trimEnd('/')
            val normalized = "$scheme://$host$portPart$cleanPath"
            return UrlValidationResult.Valid(normalized)
        }

        private fun isLoopbackHost(host: String?): Boolean {
            val normalized = host?.lowercase()?.trim().orEmpty()
            return normalized == "127.0.0.1" || normalized == "localhost" || normalized == "10.0.2.2"
        }
    }
}