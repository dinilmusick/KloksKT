package com.dinilmusick.ultrstarmada.kloks

interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
    fun clear()
}

class InMemoryKeyValueStore : KeyValueStore {
    private val map = linkedMapOf<String, String>()

    override fun get(key: String): String? = map[key]

    override fun put(key: String, value: String) {
        map[key] = value
    }

    override fun remove(key: String) {
        map.remove(key)
    }

    override fun clear() {
        map.clear()
    }
}

data class SseEvent(
    val id: String? = null,
    val event: String = "message",
    val data: String,
    val retryMs: Long? = null
)

class SseParser {
    private var currentId: String? = null
    private var currentEvent: String? = null
    private val dataLines = mutableListOf<String>()
    private var currentRetryMs: Long? = null

    fun parse(chunk: String, flushTrailing: Boolean = false): List<SseEvent> {
        val normalized = chunk.replace("\r\n", "\n").replace('\r', '\n')
        val events = mutableListOf<SseEvent>()

        for (line in normalized.split('\n')) {
            if (line.isEmpty()) {
                dispatch()?.let { events.add(it) }
                continue
            }
            if (line.startsWith(':')) {
                continue
            }
            val colonIdx = line.indexOf(':')
            val field: String
            val rawValue: String
            if (colonIdx == -1) {
                field = line
                rawValue = ""
            } else {
                field = line.substring(0, colonIdx)
                val afterColon = line.substring(colonIdx + 1)
                rawValue = if (afterColon.startsWith(' ')) afterColon.substring(1) else afterColon
            }
            when (field) {
                "id" -> currentId = rawValue
                "event" -> currentEvent = rawValue
                "data" -> dataLines.add(rawValue)
                "retry" -> rawValue.toLongOrNull()?.takeIf { it >= 0L }?.let { currentRetryMs = it }
            }
        }

        if (flushTrailing) {
            dispatch()?.let { events.add(it) }
        }
        return events
    }

    fun flush(): SseEvent? = dispatch()

    private fun dispatch(): SseEvent? {
        if (dataLines.isEmpty()) {
            currentEvent = null
            currentRetryMs = null
            return null
        }
        val dispatched = SseEvent(
            id = currentId,
            event = currentEvent?.ifBlank { "message" } ?: "message",
            data = dataLines.joinToString("\n"),
            retryMs = currentRetryMs
        )
        currentEvent = null
        dataLines.clear()
        currentRetryMs = null
        return dispatched
    }
}

data class AuthSession(
    val token: String,
    val accountId: String,
    val expiresAtEpochMs: Long
) {
    fun isExpired(nowEpochMs: Long): Boolean = nowEpochMs >= expiresAtEpochMs
}

class AuthSessionManager(private val store: KeyValueStore) {
    fun saveSession(session: AuthSession) {
        store.put(KEY_TOKEN, session.token)
        store.put(KEY_ACCOUNT_ID, session.accountId)
        store.put(KEY_EXPIRES_AT, session.expiresAtEpochMs.toString())
    }

    fun currentSession(nowEpochMs: Long): AuthSession? {
        val token = store.get(KEY_TOKEN) ?: return null
        val accountId = store.get(KEY_ACCOUNT_ID) ?: return null
        val expiresAt = store.get(KEY_EXPIRES_AT)?.toLongOrNull() ?: return null
        val session = AuthSession(token, accountId, expiresAt)
        return if (session.isExpired(nowEpochMs)) null else session
    }

    fun isAuthenticated(nowEpochMs: Long): Boolean = currentSession(nowEpochMs) != null

    fun clearSession() {
        store.remove(KEY_TOKEN)
        store.remove(KEY_ACCOUNT_ID)
        store.remove(KEY_EXPIRES_AT)
    }

    private companion object {
        const val KEY_TOKEN = "kloks.auth.token"
        const val KEY_ACCOUNT_ID = "kloks.auth.account_id"
        const val KEY_EXPIRES_AT = "kloks.auth.expires_at"
    }
}

data class AppUpdateManifest(
    val latestVersion: String,
    val minSupportedVersion: String,
    val downloadUrl: String,
    val releaseNotes: String = ""
)

sealed class UpdateCheckResult {
    data object UpToDate : UpdateCheckResult()
    data class OptionalUpdate(val manifest: AppUpdateManifest) : UpdateCheckResult()
    data class MandatoryUpdate(val manifest: AppUpdateManifest) : UpdateCheckResult()
    data class InvalidManifest(val reason: String) : UpdateCheckResult()
}

object UpdateChecker {
    private val SEMVER_REGEX = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)$")

    fun check(currentVersion: String, manifest: AppUpdateManifest): UpdateCheckResult {
        if (!manifest.downloadUrl.trim().lowercase().startsWith("https://")) {
            return UpdateCheckResult.InvalidManifest("downloadUrl must use https://")
        }
        val current = parseTriple(currentVersion)
            ?: return UpdateCheckResult.InvalidManifest("Invalid currentVersion: $currentVersion")
        val latest = parseTriple(manifest.latestVersion)
            ?: return UpdateCheckResult.InvalidManifest("Invalid latestVersion: ${manifest.latestVersion}")
        val minSupported = parseTriple(manifest.minSupportedVersion)
            ?: return UpdateCheckResult.InvalidManifest("Invalid minSupportedVersion: ${manifest.minSupportedVersion}")

        if (compareTriples(current, minSupported) < 0) {
            return UpdateCheckResult.MandatoryUpdate(manifest)
        }
        if (compareTriples(current, latest) < 0) {
            return UpdateCheckResult.OptionalUpdate(manifest)
        }
        return UpdateCheckResult.UpToDate
    }

    private fun parseTriple(raw: String): Triple<Int, Int, Int>? {
        val m = SEMVER_REGEX.matchEntire(raw.trim()) ?: return null
        val a = m.groupValues[1].toIntOrNull() ?: return null
        val b = m.groupValues[2].toIntOrNull() ?: return null
        val c = m.groupValues[3].toIntOrNull() ?: return null
        return Triple(a, b, c)
    }

    private fun compareTriples(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): Int {
        if (a.first != b.first) return a.first.compareTo(b.first)
        if (a.second != b.second) return a.second.compareTo(b.second)
        return a.third.compareTo(b.third)
    }
}
