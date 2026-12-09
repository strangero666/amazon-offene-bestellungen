package com.sellerorders.app.data

import android.content.Context
import com.sellerorders.app.api.SpJson
import com.sellerorders.app.plenty.PlentyOrder
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class CancelRecord(
    val amazonOrderId: String,
    val submittedAtEpochMs: Long,
    val plentyOrderId: Int? = null,
    val plentyStatusSet: Boolean = false,
    val plentyError: String? = null,
    val amazonFeedId: String? = null,
    val amazonFeedStatus: String? = null,
    val amazonError: String? = null,
)

@Serializable
data class AddressFixRecord(
    val amazonOrderId: String,
    val plentyOrderId: Int,
    val acceptedAtEpochMs: Long,
    val attempt: Int = 1,
)

@Serializable
data class SplitRecord(
    val amazonOrderId: String,
    val plentyOrderId: Int,
    val doneAtEpochMs: Long,
    val deliveryOrderIds: List<Int?> = emptyList(),
    val plannedPackages: Int = 0,
    val error: String? = null,
)

@Serializable
data class PlentyState(
    val fetchedAtEpochMs: Long = 0,
    /** Plenty-Aufträge nach Amazon-Bestellnummer. */
    val orders: Map<String, PlentyOrder> = emptyMap(),
    /** Amazon-Bestellnummern, deren Plenty-Auftrag beim letzten Abruf im Prüfstatus (2) war. */
    val inCheckStatus: Set<String> = emptySet(),
    val addressFixes: Map<String, AddressFixRecord> = emptyMap(),
    val cancellations: Map<String, CancelRecord> = emptyMap(),
    val splits: Map<String, SplitRecord> = emptyMap(),
    val error: String? = null,
)

class PlentyStateStore(context: Context) {
    private val file = File(context.filesDir, "plenty_state.json")

    fun read(): PlentyState = runCatching {
        if (!file.exists()) PlentyState() else SpJson.decodeFromString(PlentyState.serializer(), file.readText())
    }.getOrDefault(PlentyState())

    fun write(state: PlentyState) {
        file.writeText(SpJson.encodeToString(PlentyState.serializer(), state))
    }
}
