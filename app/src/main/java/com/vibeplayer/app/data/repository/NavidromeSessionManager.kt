package com.vibeplayer.app.data.repository

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory credential cache for active Navidrome connections when the user
 * chose not to persist the password in secure storage. Never serialized to disk.
 */
@Singleton
class NavidromeSessionManager @Inject constructor() {
    private val passwords = ConcurrentHashMap<String, String>()

    fun putPassword(serverId: String, password: String) {
        if (serverId.isNotBlank() && password.isNotEmpty()) {
            passwords[serverId] = password
        }
    }

    fun password(serverId: String): String? = passwords[serverId]

    fun hasActivePassword(serverId: String): Boolean = !passwords[serverId].isNullOrEmpty()

    fun clear(serverId: String) {
        passwords.remove(serverId)
    }

    fun clearAll() {
        passwords.clear()
    }
}
