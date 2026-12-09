package com.sellerorders.web

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Verschlüsselt alles, was die Website speichert (Zugangsdaten, Bestellungen mit Adressen, Benutzer),
 * mit AES-256-GCM. Der Hauptschlüssel kommt aus der Umgebungsvariable APP_SECRET_KEY oder wird beim
 * ersten Start in data/secret.key erzeugt.
 */
class Crypto(private val key: ByteArray) {
    init {
        require(key.size == 32) { "Der Schlüssel muss 32 Byte lang sein." }
    }

    private val random = SecureRandom()

    fun encrypt(plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return MAGIC + iv + cipher.doFinal(plain)
    }

    fun decrypt(data: ByteArray): ByteArray {
        require(data.size > MAGIC.size + 12 && data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            "Unbekanntes Dateiformat"
        }
        val iv = data.copyOfRange(MAGIC.size, MAGIC.size + 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(data, MAGIC.size + 12, data.size - MAGIC.size - 12)
    }

    /** Leitet einen Unterschlüssel für einen Zweck ab (z. B. Sitzungs-Cookies). */
    fun derive(purpose: String, length: Int = 32): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(purpose.toByteArray()).copyOf(length)
    }

    companion object {
        private val MAGIC = "OB1".toByteArray()

        fun load(dataDir: File, env: String? = System.getenv("APP_SECRET_KEY")): Crypto {
            if (!env.isNullOrBlank()) {
                val bytes = runCatching { Base64.getDecoder().decode(env.trim()) }.getOrNull()
                require(bytes != null && bytes.size == 32) {
                    "APP_SECRET_KEY muss 32 Byte Base64 sein (erzeugen z. B. mit: openssl rand -base64 32)."
                }
                return Crypto(bytes)
            }
            val file = File(dataDir, "secret.key")
            if (!file.exists()) {
                val bytes = ByteArray(32).also(SecureRandom()::nextBytes)
                file.writeText(Base64.getEncoder().encodeToString(bytes))
                file.setReadable(false, false)
                file.setReadable(true, true)
                file.setWritable(false, false)
                file.setWritable(true, true)
            }
            return Crypto(Base64.getDecoder().decode(file.readText().trim()))
        }
    }
}
