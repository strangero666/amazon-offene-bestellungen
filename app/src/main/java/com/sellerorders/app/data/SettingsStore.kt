package com.sellerorders.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.sellerorders.app.api.Region
import com.sellerorders.app.api.SpApiConfig
import com.sellerorders.app.mail.MailConfig
import com.sellerorders.app.plenty.PlentyConfig

data class AppSettings(
    val api: SpApiConfig,
    val demoMode: Boolean,
    val mail: MailConfig = MailConfig(),
    val plenty: PlentyConfig = PlentyConfig(),
    /** Amazon Händler-ID (Merchant Token), nötig für Storno-Feeds. */
    val sellerId: String = "",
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
        mail = MailConfig(
            enabled = prefs.getBoolean(KEY_MAIL_ENABLED, false),
            imapHost = prefs.getString(KEY_IMAP_HOST, "") ?: "",
            imapPort = prefs.getInt(KEY_IMAP_PORT, 993),
            smtpHost = prefs.getString(KEY_SMTP_HOST, "") ?: "",
            smtpPort = prefs.getInt(KEY_SMTP_PORT, 465),
            username = prefs.getString(KEY_MAIL_USER, "") ?: "",
            password = prefs.getString(KEY_MAIL_PASSWORD, "") ?: "",
            fromAddress = prefs.getString(KEY_MAIL_FROM, "") ?: "",
            folder = prefs.getString(KEY_MAIL_FOLDER, "INBOX") ?: "INBOX",
            daysBack = prefs.getInt(KEY_MAIL_DAYS, 30),
        ),
        plenty = PlentyConfig(
            baseUrl = prefs.getString(KEY_PLENTY_URL, "") ?: "",
            username = prefs.getString(KEY_PLENTY_USER, "") ?: "",
            password = prefs.getString(KEY_PLENTY_PASSWORD, "") ?: "",
            cancelStatus = prefs.getFloat(KEY_PLENTY_CANCEL, 8f).toDouble().roundStatus(),
            addressCheckStatus = prefs.getFloat(KEY_PLENTY_CHECK, 2f).toDouble().roundStatus(),
            releaseStatus = prefs.getFloat(KEY_PLENTY_RELEASE, 5f).toDouble().roundStatus(),
            shippedStatus = prefs.getFloat(KEY_PLENTY_SHIPPED, 7f).toDouble().roundStatus(),
            giftCardStatus = prefs.getFloat(KEY_PLENTY_GIFT, 4.1f).toDouble().roundStatus(),
        ),
        sellerId = prefs.getString(KEY_SELLER_ID, "") ?: "",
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
            .putBoolean(KEY_MAIL_ENABLED, settings.mail.enabled)
            .putString(KEY_IMAP_HOST, settings.mail.imapHost.trim())
            .putInt(KEY_IMAP_PORT, settings.mail.imapPort)
            .putString(KEY_SMTP_HOST, settings.mail.smtpHost.trim())
            .putInt(KEY_SMTP_PORT, settings.mail.smtpPort)
            .putString(KEY_MAIL_USER, settings.mail.username.trim())
            .putString(KEY_MAIL_PASSWORD, settings.mail.password)
            .putString(KEY_MAIL_FROM, settings.mail.fromAddress.trim())
            .putString(KEY_MAIL_FOLDER, settings.mail.folder.trim().ifBlank { "INBOX" })
            .putInt(KEY_MAIL_DAYS, settings.mail.daysBack)
            .putString(KEY_PLENTY_URL, settings.plenty.baseUrl.trim())
            .putString(KEY_PLENTY_USER, settings.plenty.username.trim())
            .putString(KEY_PLENTY_PASSWORD, settings.plenty.password)
            .putFloat(KEY_PLENTY_CANCEL, settings.plenty.cancelStatus.toFloat())
            .putFloat(KEY_PLENTY_CHECK, settings.plenty.addressCheckStatus.toFloat())
            .putFloat(KEY_PLENTY_RELEASE, settings.plenty.releaseStatus.toFloat())
            .putFloat(KEY_PLENTY_SHIPPED, settings.plenty.shippedStatus.toFloat())
            .putFloat(KEY_PLENTY_GIFT, settings.plenty.giftCardStatus.toFloat())
            .putString(KEY_SELLER_ID, settings.sellerId.trim())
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
        private const val KEY_MAIL_ENABLED = "mail_enabled"
        private const val KEY_IMAP_HOST = "imap_host"
        private const val KEY_IMAP_PORT = "imap_port"
        private const val KEY_SMTP_HOST = "smtp_host"
        private const val KEY_SMTP_PORT = "smtp_port"
        private const val KEY_MAIL_USER = "mail_user"
        private const val KEY_MAIL_PASSWORD = "mail_password"
        private const val KEY_MAIL_FROM = "mail_from"
        private const val KEY_MAIL_FOLDER = "mail_folder"
        private const val KEY_MAIL_DAYS = "mail_days"
        private const val KEY_PLENTY_URL = "plenty_url"
        private const val KEY_PLENTY_USER = "plenty_user"
        private const val KEY_PLENTY_PASSWORD = "plenty_password"
        private const val KEY_PLENTY_CANCEL = "plenty_cancel_status"
        private const val KEY_PLENTY_CHECK = "plenty_check_status"
        private const val KEY_PLENTY_RELEASE = "plenty_release_status"
        private const val KEY_SELLER_ID = "seller_id"
        private const val KEY_PLENTY_SHIPPED = "plenty_shipped_status"
        private const val KEY_PLENTY_GIFT = "plenty_gift_status"

        /** Float-Rundungsfehler vermeiden (8.1f -> 8.1). */
        private fun Double.roundStatus(): Double = Math.round(this * 100) / 100.0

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
