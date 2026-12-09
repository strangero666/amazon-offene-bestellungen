package com.sellerorders.web

import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

enum class Role(val label: String) {
    ADMIN("Administrator"),
    STAFF("Mitarbeiter"),
}

@Serializable
data class User(
    val id: String,
    val username: String,
    val displayName: String = "",
    val role: Role = Role.STAFF,
    val passwordHash: String,
    val active: Boolean = true,
    val mustChangePassword: Boolean = false,
    val failedLogins: Int = 0,
    val lockedUntilEpochMs: Long = 0,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val lastLoginEpochMs: Long = 0,
    /** Wird bei Passwortänderung erhöht und meldet damit alle anderen Sitzungen ab. */
    val sessionVersion: Int = 1,
) {
    val name: String get() = displayName.ifBlank { username }
    val isAdmin: Boolean get() = role == Role.ADMIN
}

@Serializable
private data class UserFile(val users: List<User> = emptyList())

/** PBKDF2-SHA256 mit zufälligem Salz. */
object Passwords {
    private const val ITERATIONS = 310_000
    private val random = SecureRandom()

    fun hash(password: String): String {
        val salt = ByteArray(16).also(random::nextBytes)
        return "pbkdf2$" + ITERATIONS + "$" + b64(salt) + "$" + b64(derive(password, salt, ITERATIONS))
    }

    fun verify(password: String, stored: String): Boolean {
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val salt = Base64.getDecoder().decode(parts[2])
        val expected = Base64.getDecoder().decode(parts[3])
        return MessageDigest.isEqual(expected, derive(password, salt, iterations))
    }

    /** Prüft die Mindestanforderungen, liefert eine Fehlermeldung oder null. */
    fun problem(password: String): String? = when {
        password.length < 10 -> "Das Passwort muss mindestens 10 Zeichen lang sein."
        password.isBlank() -> "Das Passwort darf nicht leer sein."
        else -> null
    }

    fun random(length: Int = 16): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
        return (1..length).map { chars[random.nextInt(chars.length)] }.joinToString("")
    }

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)

    /** Zum Vergleichen, wenn der Benutzer nicht existiert (gleiche Rechenzeit). */
    val dummyHash: String by lazy { hash(random()) }
}

class LoginResult private constructor(val user: User?, val error: String?) {
    companion object {
        fun ok(user: User) = LoginResult(user, null)
        fun fail(msg: String) = LoginResult(null, msg)
    }
}

/** Benutzerverwaltung, verschlüsselt im Datenordner gespeichert. */
class UserStore(dir: File, crypto: Crypto, private val now: () -> Long = System::currentTimeMillis) {
    private val file = EncryptedJsonFile(File(dir, "users.bin"), crypto, UserFile.serializer())

    @Synchronized
    fun all(): List<User> = file.read()?.users.orEmpty().sortedBy { it.username.lowercase() }

    fun byId(id: String): User? = all().firstOrNull { it.id == id }

    fun byName(username: String): User? = all().firstOrNull { it.username.equals(username.trim(), ignoreCase = true) }

    @Synchronized
    private fun update(block: (MutableList<User>) -> Unit) {
        val list = file.read()?.users.orEmpty().toMutableList()
        block(list)
        file.write(UserFile(list))
    }

    @Synchronized
    fun replace(user: User) = update { list ->
        val i = list.indexOfFirst { it.id == user.id }
        if (i >= 0) list[i] = user else list += user
    }

    fun create(username: String, displayName: String, role: Role, password: String, mustChange: Boolean): User {
        val name = username.trim()
        require(name.matches(Regex("""[A-Za-z0-9._@-]{2,50}"""))) {
            "Benutzername: 2–50 Zeichen, nur Buchstaben, Ziffern und . _ @ -"
        }
        require(byName(name) == null) { "Den Benutzernamen „$name“ gibt es schon." }
        Passwords.problem(password)?.let { throw IllegalArgumentException(it) }
        val user = User(
            id = Passwords.random(20), username = name, displayName = displayName.trim(), role = role,
            passwordHash = Passwords.hash(password), mustChangePassword = mustChange, createdAtEpochMs = now(),
        )
        replace(user)
        return user
    }

    @Synchronized
    fun delete(id: String) = update { list -> list.removeAll { it.id == id } }

    fun activeAdminCount(): Int = all().count { it.isAdmin && it.active }

    fun setPassword(user: User, password: String, mustChange: Boolean): User {
        Passwords.problem(password)?.let { throw IllegalArgumentException(it) }
        val updated = user.copy(
            passwordHash = Passwords.hash(password), mustChangePassword = mustChange,
            sessionVersion = user.sessionVersion + 1, failedLogins = 0, lockedUntilEpochMs = 0,
        )
        replace(updated)
        return updated
    }

    /** Anmeldung mit Sperre nach 5 Fehlversuchen für 15 Minuten. */
    @Synchronized
    fun login(username: String, password: String): LoginResult {
        val user = byName(username)
        if (user == null) {
            Passwords.verify(password, Passwords.dummyHash)
            return LoginResult.fail(WRONG)
        }
        if (user.lockedUntilEpochMs > now()) {
            return LoginResult.fail("Zu viele Fehlversuche. Das Konto ist bis ${formatTime(user.lockedUntilEpochMs)} gesperrt.")
        }
        if (!Passwords.verify(password, user.passwordHash)) {
            val fails = user.failedLogins + 1
            replace(user.copy(failedLogins = fails, lockedUntilEpochMs = if (fails >= 5) now() + 15 * 60_000 else 0))
            return LoginResult.fail(WRONG)
        }
        if (!user.active) return LoginResult.fail("Dieses Konto ist deaktiviert.")
        val updated = user.copy(failedLogins = 0, lockedUntilEpochMs = 0, lastLoginEpochMs = now())
        replace(updated)
        return LoginResult.ok(updated)
    }

    companion object {
        private const val WRONG = "Benutzername oder Passwort ist falsch."
    }
}
