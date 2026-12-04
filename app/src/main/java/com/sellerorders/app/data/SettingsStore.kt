package com.sellerorders.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.sellerorders.app.api.Region
import com.sellerorders.app.api.SpApiConfig

data class AppSettings(
    val api: SpApiConfig,
    val demoMode: Boolean,
)

/**
 * Speichert die Zugangsdaten verschlüsselt (Android Keystore) nur auf diesem Gerät.
 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences = createPrefs(context.applicationContext)

    fun load(): AppSettings = AppSettings(
        api = SpApiConfig(
            clientId = prefs.getString(KEY_CLIENT_ID, "") ?: "",
            clientSecret = prefs.getString(KEY_CLIENT_SECRET, "") ?: "",
            refreshToken = prefs.getString(KEY_REFRESH_TOKEN, "") ?: "",
            region = runCatching { Region.valueOf(prefs.getString(KEY_REGION, null) ?: "EU") }
                .getOrDefault(Region.EU),
            marketplaceIds = (prefs.getString(KEY_MARKETPLACES, "A1PA6795UKMFR9") ?: "")
                .split(",").map { it.trim() }.filter { it.isNotEmpty() },
            daysBack = prefs.getInt(KEY_DAYS_BACK, 30),
            onlyMerchantFulfilled = prefs.getBoolean(KEY_ONLY_MFN, true),
            includePending = prefs.getBoolean(KEY_INCLUDE_PENDING, true),
            requestPii = prefs.getBoolean(KEY_REQUEST_PII, true),
        ),
        demoMode = prefs.getBoolean(KEY_DEMO, false),
    )

    fun save(settings: AppSettings) {
        val c = settings.api
        prefs.edit()
            .putString(KEY_CLIENT_ID, c.clientId.trim())
            .putString(KEY_CLIENT_SECRET, c.clientSecret.trim())
            .putString(KEY_REFRESH_TOKEN, c.refreshToken.trim())
            .putString(KEY_REGION, c.region.name)
            .putString(KEY_MARKETPLACES, c.marketplaceIds.joinToString(","))
            .putInt(KEY_DAYS_BACK, c.daysBack)
            .putBoolean(KEY_ONLY_MFN, c.onlyMerchantFulfilled)
            .putBoolean(KEY_INCLUDE_PENDING, c.includePending)
            .putBoolean(KEY_REQUEST_PII, c.requestPii)
            .putBoolean(KEY_DEMO, settings.demoMode)
            .apply()
    }

    companion object {
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_CLIENT_SECRET = "client_secret"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_REGION = "region"
        private const val KEY_MARKETPLACES = "marketplaces"
        private const val KEY_DAYS_BACK = "days_back"
        private const val KEY_ONLY_MFN = "only_mfn"
        private const val KEY_INCLUDE_PENDING = "include_pending"
        private const val KEY_REQUEST_PII = "request_pii"
        private const val KEY_DEMO = "demo_mode"

        private fun createPrefs(context: Context): SharedPreferences = try {
            val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                context,
                "secure_settings",
                key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (e: Exception) {
            // Sehr selten (defekter Keystore): Daten neu anlegen statt abzustürzen.
            Log.e("SettingsStore", "Verschlüsselte Einstellungen nicht lesbar, setze zurück", e)
            context.deleteSharedPreferences("secure_settings")
            val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                context,
                "secure_settings",
                key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
    }
}
