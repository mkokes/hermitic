package com.martronics.hermitic.core.data

import com.martronics.hermitic.core.data.dao.MessageDao
import com.martronics.hermitic.core.data.dao.SessionDao
import com.martronics.hermitic.core.data.entity.MessageEntity
import com.martronics.hermitic.core.data.entity.SessionEntity
import com.martronics.hermitic.core.network.HermesApiClient
import com.martronics.hermitic.core.network.dto.SessionDto
import com.martronics.hermitic.core.network.dto.messageIdText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

data class SessionPageResult(
    val fetchedCount: Int,
    val hasMore: Boolean,
)

@Singleton
class SessionRepository @Inject constructor(
    private val apiClient: HermesApiClient,
    private val sessionDao: SessionDao,
    private val messageDao: MessageDao,
) {
    fun observeSessions(query: String = ""): Flow<List<SessionEntity>> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            sessionDao.observeAll()
        } else {
            sessionDao.observeByTitle(trimmed)
        }
    }

    fun observeSession(sessionId: String): Flow<SessionEntity?> =
        sessionDao.observeById(sessionId)

    fun observeMessages(sessionId: String): Flow<List<MessageEntity>> =
        messageDao.observeForSession(sessionId)

    suspend fun refreshSessions(limit: Int = 30, offset: Int = 0): SessionPageResult {
        val page = apiClient.listSessions(limit = limit, offset = offset)
        val now = System.currentTimeMillis()
        val entities = page.items.map { it.toEntity(now) }
        if (entities.isNotEmpty()) {
            sessionDao.upsertAll(entities)
        }
        val hasMore = page.hasMore ?: (page.items.size >= limit)
        if (offset == 0 && !hasMore) {
            if (entities.isEmpty()) {
                sessionDao.deleteAll()
            } else {
                sessionDao.deleteMissing(entities.map { it.id })
            }
        }
        return SessionPageResult(
            fetchedCount = entities.size,
            hasMore = hasMore,
        )
    }

    suspend fun createSession(title: String? = null): SessionEntity {
        val created = apiClient.createSession(title)
        val entity = created.toEntity(System.currentTimeMillis())
        sessionDao.upsert(entity)
        return entity
    }

    suspend fun renameSession(sessionId: String, title: String): SessionEntity {
        val updated = apiClient.updateSession(sessionId = sessionId, title = title.trim())
        val entity = updated.toEntity(System.currentTimeMillis())
        sessionDao.upsert(entity)
        return entity
    }

    suspend fun deleteSession(sessionId: String) {
        apiClient.deleteSession(sessionId)
        sessionDao.deleteById(sessionId)
    }

    suspend fun refreshMessages(sessionId: String): List<MessageEntity> {
        ensureSessionRow(sessionId)
        val remote = apiClient.getSessionMessages(sessionId = sessionId)
        val entities = remote.mapIndexed { idx, dto ->
            val stableId = messageIdText(dto.id)
                ?: "$sessionId:$idx:${dto.role}:${dto.createdAt ?: dto.timestamp ?: idx}"
            MessageEntity(
                id = stableId,
                sessionId = sessionId,
                sequenceIndex = idx,
                role = dto.role,
                content = MessageContentParser.toDisplayText(dto.content),
                createdAt = dto.createdAt ?: dto.timestamp?.toIsoInstant(),
                toolName = dto.toolName,
                toolCallId = dto.toolCallId,
                timestampMs = dto.timestamp?.toEpochMillis(),
                displayKind = dto.displayKind,
            )
        }
        messageDao.replaceForSession(sessionId, entities)
        return entities
    }

    /** Most recent assistant reply text, used to resync the streaming bubble after SSE replay gaps. */
    suspend fun latestAssistantText(sessionId: String): String? =
        messageDao.observeForSession(sessionId).first()
            .lastOrNull { it.role == "assistant" && it.content.isNotBlank() }
            ?.content

    suspend fun ensureSessionRow(sessionId: String) {
        if (sessionDao.getById(sessionId) == null) {
            sessionDao.upsert(
                SessionEntity(
                    id = sessionId,
                    title = "Session $sessionId",
                    source = "api_server",
                    model = null,
                    createdAt = null,
                    updatedAt = null,
                    lastActiveAt = null,
                    messageCount = 0,
                    endReason = null,
                    syncedAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    suspend fun appendOrUpdateLocalMessage(message: MessageEntity) {
        ensureSessionRow(message.sessionId)
        messageDao.upsert(message)
    }

    suspend fun deleteLocalMessage(messageId: String) {
        messageDao.deleteById(messageId)
    }

    suspend fun wipeCache() {
        messageDao.deleteAll()
        sessionDao.deleteAll()
    }

    private fun SessionDto.toEntity(syncedAtMs: Long): SessionEntity {
        val startedAtMs = startedAt.toEpochMillis()
            ?: createdAt.toEpochMillisOrNull()
            ?: updatedAt.toEpochMillisOrNull()
        val lastActiveAtMs = lastActive.toEpochMillis()
            ?: lastActiveAt.toEpochMillisOrNull()
            ?: updatedAt.toEpochMillisOrNull()
            ?: createdAt.toEpochMillisOrNull()
        val createdAtIso = createdAt ?: startedAtMs?.let { Instant.ofEpochMilli(it).toString() }
        val updatedAtIso = updatedAt ?: lastActiveAtMs?.let { Instant.ofEpochMilli(it).toString() }
        val lastActiveIso = lastActiveAt
            ?: lastActiveAtMs?.let { Instant.ofEpochMilli(it).toString() }
        return SessionEntity(
            id = id,
            title = title?.takeIf { it.isNotBlank() } ?: "Untitled session",
            source = source,
            model = model,
            createdAt = createdAtIso,
            updatedAt = updatedAtIso,
            lastActiveAt = lastActiveIso,
            messageCount = messageCount ?: 0,
            endReason = endReason,
            syncedAtMs = syncedAtMs,
            startedAtMs = startedAtMs,
            lastActiveAtMs = lastActiveAtMs,
            preview = preview,
            pinned = pinned ?: false,
        )
    }
}

private fun Double?.toEpochMillis(): Long? = this?.let { (it * 1000.0).toLong() }

private fun Double?.toIsoInstant(): String? =
    this?.let { Instant.ofEpochMilli((it * 1000.0).toLong()).toString() }

/**
 * Parses the timestamp shapes the server/client may use: epoch seconds as number or numeric
 * string (10 digits), epoch millis as numeric string (13 digits), or an ISO-8601 string.
 */
private fun String?.toEpochMillisOrNull(): Long? {
    val raw = this?.trim().orEmpty()
    if (raw.isEmpty()) return null
    raw.toLongOrNull()?.let { value ->
        return if (value > 100_000_000_000L) value else value * 1000L
    }
    raw.toDoubleOrNull()?.let { return (it * 1000.0).toLong() }
    return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
}
