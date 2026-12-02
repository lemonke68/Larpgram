/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */
package io.element.android.libraries.channelcomments

import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.timeline.item.event.EventOrTransactionId
import io.element.android.libraries.matrix.api.room.BaseRoom
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.StateEventType
import io.element.android.libraries.matrix.api.timeline.MatrixTimelineItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.Normalizer

data class ChannelReactionPolicy(val mode: Mode = Mode.All, val keys: List<String> = emptyList()) {
    enum class Mode(val value: String) {
        All("all"),
        Selected("selected"),
        Off("off"),
    }

    fun allows(key: String): Boolean = when (mode) {
        Mode.All -> true
        Mode.Off -> false
        Mode.Selected -> keys.any { identity(it) == identity(key) }
    }

    fun encode(): String = buildJsonObject {
        put("mode", mode.value)
        put("keys", JsonArray(keys.map(::JsonPrimitive)))
    }.toString()

    companion object {
        const val STATE_TYPE = "ru.mangokokos.larpgram.reactions"

        fun decode(content: JsonObject?): ChannelReactionPolicy {
            val mode = Mode.entries.firstOrNull { it.value == (content?.get("mode") as? JsonPrimitive)?.content } ?: Mode.All
            val keys = (content?.get("keys") as? JsonArray).orEmpty().filterIsInstance<JsonPrimitive>()
                .filter { it.isString }.map { it.content }
            return ChannelReactionPolicy(mode, keys)
        }

        suspend fun load(room: BaseRoom, client: MatrixClient): Result<ChannelReactionPolicy> {
            if (!ChannelDiscussion.isChannel(room)) return Result.success(ChannelReactionPolicy())
            return ChannelDiscussion.readRoomState(client, room.roomId, STATE_TYPE).map(::decode)
        }

        suspend fun enableSubscriberReactions(room: JoinedRoom, client: MatrixClient) {
            val permissions = room.roomPermissions().getOrThrow()
            if (!permissions.canOwnUserSendState(StateEventType.RoomPowerLevels)) return
            val powerLevels = ChannelDiscussion.readRoomState(client, room.roomId, "m.room.power_levels").getOrThrow() ?: return
            val events = powerLevels["events"] as? JsonObject ?: JsonObject(emptyMap())
            val additions = listOf("m.reaction", "m.room.redaction").filterNot(events::containsKey)
            if (additions.isEmpty()) return
            val updatedEvents = JsonObject(events + additions.associateWith { JsonPrimitive(0) })
            val updatedPowerLevels = JsonObject(powerLevels + ("events" to updatedEvents))
            room.sendRawStateEvent("m.room.power_levels", "", updatedPowerLevels.toString()).getOrThrow()
        }

        private fun identity(key: String) = if (key.startsWith("mxc://")) key else {
            Normalizer.normalize(key, Normalizer.Form.NFC).replace("\uFE0F", "")
        }
    }
}

fun List<MatrixTimelineItem>.hasOwnReaction(room: BaseRoom, id: EventOrTransactionId, key: String): Boolean =
    filterIsInstance<MatrixTimelineItem.Event>().any { item ->
        val event = item.event
        (when (id) {
            is EventOrTransactionId.Event -> event.eventId == id.id
            is EventOrTransactionId.Transaction -> event.transactionId == id.id
        }) && event.reactions.any { reaction ->
            reaction.key == key && reaction.senders.any { it.senderId.value == room.sessionId.value }
        }
    }
