package com.dinilmusick.ultrstarmada.kloks

import com.dinilmusick.ultrstarmada.gut.GutError
import com.dinilmusick.ultrstarmada.gut.GutResult
import com.dinilmusick.ultrstarmada.gut.GutStrings
import com.dinilmusick.ultrstarmada.gut.Semver
import com.dinilmusick.ultrstarmada.gut.UrlValidator
import com.dinilmusick.ultrstarmada.krnl.TelemetryController
import com.dinilmusick.ultrstarmada.krnl.TelemetryLevel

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

class AuthSessionManager(
    private val store: KeyValueStore,
    private val telemetry: TelemetryController? = null
) {
    fun saveSession(session: AuthSession) {
        store.put(KEY_TOKEN, session.token)
        store.put(KEY_ACCOUNT_ID, session.accountId)
        store.put(KEY_EXPIRES_AT, session.expiresAtEpochMs.toString())
        telemetry?.record(
            event = "kloks.auth.saved",
            requiredLevel = TelemetryLevel.STANDARD,
            attributes = mapOf("accountId" to session.accountId)
        )
    }

    fun saveSessionChecked(session: AuthSession): GutResult<AuthSession> {
        if (GutStrings.isBlankOrEmpty(session.token)) {
            return GutResult.Err(GutError("INVALID_SESSION", "Session token must not be blank"))
        }
        if (GutStrings.isBlankOrEmpty(session.accountId)) {
            return GutResult.Err(GutError("INVALID_SESSION", "Session accountId must not be blank"))
        }
        saveSession(session)
        return GutResult.Ok(session)
    }

    fun currentSession(nowEpochMs: Long): AuthSession? {
        val token = store.get(KEY_TOKEN) ?: return null
        val accountId = store.get(KEY_ACCOUNT_ID) ?: return null
        val expiresAt = store.get(KEY_EXPIRES_AT)?.toLongOrNull() ?: return null
        val session = AuthSession(token, accountId, expiresAt)
        if (session.isExpired(nowEpochMs)) {
            telemetry?.record(
                event = "kloks.auth.expired",
                requiredLevel = TelemetryLevel.DETAILED,
                attributes = mapOf("accountId" to accountId)
            )
            return null
        }
        return session
    }

    fun isAuthenticated(nowEpochMs: Long): Boolean = currentSession(nowEpochMs) != null

    fun clearSession() {
        store.remove(KEY_TOKEN)
        store.remove(KEY_ACCOUNT_ID)
        store.remove(KEY_EXPIRES_AT)
        telemetry?.record(
            event = "kloks.auth.cleared",
            requiredLevel = TelemetryLevel.STANDARD
        )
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
    fun check(
        currentVersion: String,
        manifest: AppUpdateManifest,
        telemetry: TelemetryController? = null
    ): UpdateCheckResult {
        when (val urlRes = UrlValidator.validateHttps(manifest.downloadUrl)) {
            is GutResult.Err -> return UpdateCheckResult.InvalidManifest(urlRes.error.message)
            is GutResult.Ok -> Unit
        }
        val current = when (val res = Semver.parse(currentVersion)) {
            is GutResult.Ok -> res.value
            is GutResult.Err -> return UpdateCheckResult.InvalidManifest(res.error.message)
        }
        val latest = when (val res = Semver.parse(manifest.latestVersion)) {
            is GutResult.Ok -> res.value
            is GutResult.Err -> return UpdateCheckResult.InvalidManifest(res.error.message)
        }
        val minSupported = when (val res = Semver.parse(manifest.minSupportedVersion)) {
            is GutResult.Ok -> res.value
            is GutResult.Err -> return UpdateCheckResult.InvalidManifest(res.error.message)
        }

        val result = when {
            current < minSupported -> UpdateCheckResult.MandatoryUpdate(manifest)
            current < latest -> UpdateCheckResult.OptionalUpdate(manifest)
            else -> UpdateCheckResult.UpToDate
        }
        telemetry?.record(
            event = "kloks.update.checked",
            requiredLevel = TelemetryLevel.DETAILED,
            attributes = mapOf(
                "current" to current.toString(),
                "latest" to latest.toString(),
                "result" to (result::class.simpleName ?: "Unknown")
            )
        )
        return result
    }
}
