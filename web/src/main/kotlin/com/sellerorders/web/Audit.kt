package com.sellerorders.web

import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class AuditEntry(val atEpochMs: Long, val user: String, val action: String, val detail: String = "")

/** Protokoll: wer hat wann was ausgelöst (Storno, Adresskorrektur, Benutzer angelegt …). */
class AuditLog(dir: File, crypto: Crypto) {
    private val file = EncryptedJsonFile(File(dir, "audit.bin"), crypto, kotlinx.serialization.builtins.ListSerializer(AuditEntry.serializer()))

    @Synchronized
    fun log(user: String, action: String, detail: String = "") {
        val list = file.read().orEmpty()
        file.write((list + AuditEntry(System.currentTimeMillis(), user, action, detail.take(1000))).takeLast(5000))
    }

    fun recent(limit: Int = 300): List<AuditEntry> = file.read().orEmpty().takeLast(limit).reversed()
}
