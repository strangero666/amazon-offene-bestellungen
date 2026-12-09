package com.sellerorders.web

import com.sellerorders.app.api.Order
import com.sellerorders.app.api.SpApiException
import com.sellerorders.app.api.sortedByUrgency
import com.sellerorders.app.data.AppSettings
import com.sellerorders.app.data.ArticleData
import com.sellerorders.app.data.CachedMessages
import com.sellerorders.app.data.OrdersRepository
import com.sellerorders.app.data.PlentyState
import com.sellerorders.app.mail.BuyerMessage
import com.sellerorders.app.plenty.PlentyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

private val log = LoggerFactory.getLogger("AppService")
val ZONE: ZoneId = ZoneId.of(System.getenv("TZ")?.takeIf { it.isNotBlank() } ?: "Europe/Berlin")
private val timeFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.GERMANY)

fun formatTime(epochMs: Long?): String =
    if (epochMs == null || epochMs <= 0) "–" else timeFormat.format(Instant.ofEpochMilli(epochMs).atZone(ZONE))

/** Momentaufnahme aller Daten für eine Seite (entspricht dem UiState der App). */
data class View(
    val settings: AppSettings,
    val orders: List<Order>,
    val fetchedAtEpochMs: Long?,
    val piiIncluded: Boolean,
    val warnings: List<String>,
    val messages: CachedMessages,
    val plenty: PlentyState,
    val articles: ArticleData,
    val refreshing: Boolean,
    val refreshStep: String?,
    val ordersError: String?,
    val plentyError: String?,
    val messagesError: String?,
) {
    val isConfigured get() = settings.demoMode || settings.api.isComplete
    val plentyEnabled get() = settings.demoMode || settings.plenty.isComplete
    val messagesEnabled get() = settings.demoMode || settings.mail.isComplete

    fun plentyFor(id: String): PlentyOrder? = plenty.orders[id]
    fun goodsIssueBooked(id: String) = plentyFor(id)?.hasStatus(settings.plenty.shippedStatus) == true
    fun hasGiftCard(id: String) = plentyFor(id)?.hasExactStatus(settings.plenty.giftCardStatus) == true
    fun needsAddressCheck(id: String) = id in plenty.inCheckStatus
    fun addressFixFailed(id: String) = needsAddressCheck(id) && plenty.addressFixes.containsKey(id)
    fun messagesFor(orderId: String) = messages.messages.filter { it.orderId == orderId }
    fun repliesFor(messageId: String) = messages.replies.filter { it.inReplyTo == messageId }
    fun isAnswered(m: BuyerMessage) = messages.replies.any { it.inReplyTo == m.messageId }
    val unansweredCount get() = messages.messages.count { !isAnswered(it) }
}

/**
 * Hält den gemeinsamen Datenstand für alle Benutzer. Abrufe bei Amazon/Plenty/Mail laufen im Hintergrund,
 * Aktionen (Storno, Adresskorrektur …) werden nacheinander ausgeführt, damit sich nichts überschreibt.
 */
class AppService(dataDir: File, crypto: Crypto) {
    val settingsStore = WebSettingsStore(dataDir, crypto)
    val users = UserStore(dataDir, crypto)
    val audit = AuditLog(dataDir, crypto)
    val repo = OrdersRepository(
        settingsStore, WebOrderCache(dataDir, crypto), WebMessageCache(dataDir, crypto),
        WebPlentyStore(dataDir, crypto), WebArticleStore(dataDir, crypto),
    )

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    private val details = ConcurrentHashMap<String, Order>()

    @Volatile private var step: String? = null
    @Volatile private var ordersError: String? = null
    @Volatile private var plentyError: String? = null
    @Volatile private var messagesError: String? = null
    @Volatile private var lastAutoRefresh = 0L

    fun view(): View {
        val cached = repo.cached()
        return View(
            settings = repo.settings(),
            orders = cached?.orders?.map { details[it.orderId] ?: it }?.sortedByUrgency().orEmpty(),
            fetchedAtEpochMs = cached?.fetchedAtEpochMs,
            piiIncluded = cached?.piiIncluded ?: true,
            warnings = cached?.warnings.orEmpty(),
            messages = repo.cachedMessages(),
            plenty = repo.plentyState(),
            articles = repo.articles(),
            refreshing = running.get(),
            refreshStep = step,
            ordersError = ordersError,
            plentyError = plentyError,
            messagesError = messagesError,
        )
    }

    /** Führt eine Aktion exklusiv aus (wartet, bis ein laufender Abruf fertig ist). */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Startet Abruf von Bestellungen, Plenty-Status und Nachrichten im Hintergrund. */
    fun startRefresh(): Boolean {
        if (!running.compareAndSet(false, true)) return false
        scope.launch {
            try {
                mutex.withLock { refreshAll() }
            } finally {
                step = null
                running.set(false)
            }
        }
        return true
    }

    private suspend fun refreshAll() {
        val v = view()
        if (v.isConfigured) {
            step = "Bestellungen bei Amazon"
            try {
                repo.refresh()
                details.clear()
                ordersError = null
            } catch (e: SpApiException) {
                ordersError = e.message
            } catch (e: Exception) {
                log.warn("Abruf Bestellungen fehlgeschlagen", e)
                ordersError = "Unerwarteter Fehler: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        if (view().plentyEnabled) {
            step = "Status in Plentymarkets"
            plentyError = try {
                repo.refreshPlenty(repo.cached()?.orders.orEmpty().map { it.orderId }).error
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
        }
        if (repo.messagesEnabled()) {
            step = "Käufernachrichten"
            messagesError = try {
                repo.refreshMessages(); null
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
        }
        lastAutoRefresh = System.currentTimeMillis()
    }

    /** Aktualisiert automatisch im eingestellten Abstand. */
    fun startScheduler() {
        scope.launch {
            delay(5_000)
            while (true) {
                val minutes = settingsStore.stored().autoRefreshMinutes
                val v = view()
                if (minutes > 0 && v.isConfigured &&
                    System.currentTimeMillis() - maxOf(lastAutoRefresh, v.fetchedAtEpochMs ?: 0) >= minutes * 60_000L
                ) {
                    startRefresh()
                }
                delay(30_000)
            }
        }
    }

    /** Bestellung inkl. Positionen; lädt sie einzeln nach, wenn die Liste keine Positionen enthält. */
    suspend fun order(orderId: String): Pair<Order?, String?> {
        val listed = view().orders.firstOrNull { it.orderId == orderId }
        if (listed != null && listed.orderItems.isNotEmpty()) return listed to null
        details[orderId]?.let { return it to null }
        return try {
            val full = repo.loadOrderDetails(orderId)
            if (full != null) details[orderId] = full
            (full ?: listed) to null
        } catch (e: Exception) {
            listed to (e.message ?: e.javaClass.simpleName)
        }
    }

    fun clearDetails() = details.clear()
}
