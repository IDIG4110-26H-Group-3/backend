package no.ntnu.smarthouse

import org.mindrot.jbcrypt.BCrypt

object PasswordHasher {
    fun hash(password: String): String = BCrypt.hashpw(password, BCrypt.gensalt(12))

    fun verify(password: String, passwordHash: String): Boolean =
        BCrypt.checkpw(password, passwordHash)

    fun accepts(password: String): Boolean = password.toByteArray(Charsets.UTF_8).size <= 72
}
