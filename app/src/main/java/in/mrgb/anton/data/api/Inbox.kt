package `in`.mrgb.anton.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One row of GET /api/notifications (anton-v2 src/services/notify/notifications.ts). */
@Serializable
data class NoticeDto(
    val id: String,
    val kind: String = "",
    val category: String = "",
    val sessionId: String? = null,
    val spaceId: String? = null,
    val title: String = "",
    val body: String = "",
    val createdAt: String = "",
    val read: Boolean = false,
) {
    /** A question, plan or approval is answered in the Inbox; any other row opens its task. */
    val answerable: Boolean get() = sessionId != null && kind in setOf("question", "plan", "approval")
}

@Serializable
data class UnreadDto(@SerialName("needs-you") val needsYou: Int = 0, val replies: Int = 0, val done: Int = 0, val failures: Int = 0) {
    /** Sandbox rows never light the dot. */
    val loud: Int get() = needsYou + replies + done + failures
}

@Serializable
data class InboxDto(val notifications: List<NoticeDto> = emptyList(), val unread: UnreadDto = UnreadDto())

/** GET /api/push: the key subscriptions are made for, and whether finished tasks notify too. */
@Serializable
data class PushViewDto(val publicKey: String = "", val finished: Boolean = false)

/** Newest first, under Today, Yesterday, This week and Older. */
fun inboxDays(rows: List<NoticeDto>, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, List<NoticeDto>>> =
    rows.map { it to (runCatching { Instant.parse(it.createdAt) }.getOrNull() ?: Instant.EPOCH) }
        .sortedByDescending { it.second }
        .groupBy { (_, at) ->
            val day = at.atZone(zone).toLocalDate()
            when {
                !day.isBefore(today) -> "Today"
                !day.isBefore(today.minusDays(1)) -> "Yesterday"
                !day.isBefore(today.minusDays(6)) -> "This week"
                else -> "Older"
            }
        }.map { (label, group) -> label to group.map { it.first } }
