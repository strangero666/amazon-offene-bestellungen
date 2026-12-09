package com.sellerorders.web

import com.sellerorders.app.api.Region
import com.sellerorders.app.api.SpApiConfig
import com.sellerorders.app.api.SpJson
import com.sellerorders.app.data.AppSettings
import com.sellerorders.app.data.ArticleData
import com.sellerorders.app.data.ArticleStorage
import com.sellerorders.app.data.CachedMessages
import com.sellerorders.app.data.CachedOrders
import com.sellerorders.app.data.MessageCacheStorage
import com.sellerorders.app.data.OrderCacheStorage
import com.sellerorders.app.data.PlentyState
import com.sellerorders.app.data.PlentyStateStorage
import com.sellerorders.app.data.SettingsStorage
import com.sellerorders.app.mail.MailConfig
import com.sellerorders.app.plenty.PlentyConfig
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private val log = LoggerFactory.getLogger("Stores")

/** Verschlüsselte JSON-Datei im Datenordner, atomar geschrieben. */
class EncryptedJsonFile<T>(
    private val file: File,
    private val crypto: Crypto,
    private val serializer: KSerializer<T>,
) {
    @Synchronized
    fun read(): T? {
        if (!file.exists()) return null
        return try {
            SpJson.decodeFromString(serializer, crypto.decrypt(file.readBytes()).decodeToString())
        } catch (e: Exception) {
            log.error("{} ist nicht lesbar: {}", file.name, e.message)
            null
        }
    }

    @Synchronized
    fun write(value: T) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(crypto.encrypt(SpJson.encodeToString(serializer, value).encodeToByteArray()))
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    @Synchronized
    fun delete() {
        file.delete()
    }
}

/** Speicherform der Einstellungen (AppSettings selbst ist nicht serialisierbar). */
@Serializable
data class StoredSettings(
    val clientId: String = "",
    val clientSecret: String = "",
    val refreshToken: String = "",
    val region: String = "EU",
    val marketplaceIds: List<String> = listOf("A1PA6795UKMFR9"),
    val daysBack: Int = 30,
    val onlyMerchantFulfilled: Boolean = true,
    val includePending: Boolean = true,
    val requestPii: Boolean = true,
    val demoMode: Boolean = false,
    val sellerId: String = "",
    val mailEnabled: Boolean = false,
    val imapHost: String = "",
    val imapPort: Int = 993,
    val smtpHost: String = "",
    val smtpPort: Int = 465,
    val mailUser: String = "",
    val mailPassword: String = "",
    val mailFrom: String = "",
    val mailFolder: String = "INBOX",
    val mailDaysBack: Int = 30,
    val plentyUrl: String = "",
    val plentyUser: String = "",
    val plentyPassword: String = "",
    val plentyCancelStatus: Double = 8.0,
    val plentyCheckStatus: Double = 2.0,
    val plentyReleaseStatus: Double = 5.0,
    val plentyShippedStatus: Double = 7.0,
    val plentyGiftStatus: Double = 4.1,
    /** Automatisch aktualisieren alle … Minuten (0 = aus). */
    val autoRefreshMinutes: Int = 10,
) {
    fun toAppSettings() = AppSettings(
        api = SpApiConfig(
            clientId = clientId, clientSecret = clientSecret, refreshToken = refreshToken,
            region = runCatching { Region.valueOf(region) }.getOrDefault(Region.EU),
            marketplaceIds = marketplaceIds, daysBack = daysBack, onlyMerchantFulfilled = onlyMerchantFulfilled,
            includePending = includePending, requestPii = requestPii,
        ),
        demoMode = demoMode,
        mail = MailConfig(mailEnabled, imapHost, imapPort, smtpHost, smtpPort, mailUser, mailPassword, mailFrom, mailFolder, mailDaysBack),
        plenty = PlentyConfig(plentyUrl, plentyUser, plentyPassword, plentyCancelStatus, plentyCheckStatus,
            plentyReleaseStatus, plentyShippedStatus, plentyGiftStatus),
        sellerId = sellerId,
    )

    companion object {
        fun from(s: AppSettings, autoRefreshMinutes: Int) = StoredSettings(
            clientId = s.api.clientId.trim(), clientSecret = s.api.clientSecret.trim(), refreshToken = s.api.refreshToken.trim(),
            region = s.api.region.name, marketplaceIds = s.api.marketplaceIds, daysBack = s.api.daysBack,
            onlyMerchantFulfilled = s.api.onlyMerchantFulfilled, includePending = s.api.includePending, requestPii = s.api.requestPii,
            demoMode = s.demoMode, sellerId = s.sellerId.trim(),
            mailEnabled = s.mail.enabled, imapHost = s.mail.imapHost.trim(), imapPort = s.mail.imapPort,
            smtpHost = s.mail.smtpHost.trim(), smtpPort = s.mail.smtpPort, mailUser = s.mail.username.trim(),
            mailPassword = s.mail.password, mailFrom = s.mail.fromAddress.trim(), mailFolder = s.mail.folder.trim().ifBlank { "INBOX" },
            mailDaysBack = s.mail.daysBack,
            plentyUrl = s.plenty.baseUrl.trim(), plentyUser = s.plenty.username.trim(), plentyPassword = s.plenty.password,
            plentyCancelStatus = s.plenty.cancelStatus, plentyCheckStatus = s.plenty.addressCheckStatus,
            plentyReleaseStatus = s.plenty.releaseStatus, plentyShippedStatus = s.plenty.shippedStatus,
            plentyGiftStatus = s.plenty.giftCardStatus, autoRefreshMinutes = autoRefreshMinutes,
        )
    }
}

class WebSettingsStore(dir: File, crypto: Crypto) : SettingsStorage {
    private val file = EncryptedJsonFile(File(dir, "settings.bin"), crypto, StoredSettings.serializer())

    fun stored(): StoredSettings = file.read() ?: StoredSettings()
    fun saveStored(s: StoredSettings) = file.write(s)

    override fun load(): AppSettings = stored().toAppSettings()
    override fun save(settings: AppSettings) = file.write(StoredSettings.from(settings, stored().autoRefreshMinutes))
}

class WebOrderCache(dir: File, crypto: Crypto) : OrderCacheStorage {
    private val file = EncryptedJsonFile(File(dir, "orders.bin"), crypto, CachedOrders.serializer())
    override fun read() = file.read()
    override fun write(data: CachedOrders) = file.write(data)
    override fun clear() = file.delete()
}

class WebMessageCache(dir: File, crypto: Crypto) : MessageCacheStorage {
    private val file = EncryptedJsonFile(File(dir, "messages.bin"), crypto, CachedMessages.serializer())
    override fun read() = file.read() ?: CachedMessages()
    override fun write(data: CachedMessages) = file.write(data)
    override fun clear() = file.delete()
}

class WebPlentyStore(dir: File, crypto: Crypto) : PlentyStateStorage {
    private val file = EncryptedJsonFile(File(dir, "plenty.bin"), crypto, PlentyState.serializer())
    override fun read() = file.read() ?: PlentyState()
    override fun write(state: PlentyState) = file.write(state)
}

class WebArticleStore(dir: File, crypto: Crypto) : ArticleStorage {
    private val file = EncryptedJsonFile(File(dir, "articles.bin"), crypto, ArticleData.serializer())
    override fun read() = file.read() ?: ArticleData()
    override fun write(data: ArticleData) = file.write(data)
}
