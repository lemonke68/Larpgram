/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */
package io.element.android.libraries.channelcomments

import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.RoomMembershipState
import io.element.android.libraries.matrix.api.room.StateEventType
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

object ChannelRoles {
    private const val POWER_LEVELS = "m.room.power_levels"
    private const val VERSION = "ru.mangokokos.larpgram.channel_roles"
    private const val ASSISTANT = 50L
    private const val ADMIN = 90L
    private const val OWNER = 100L

    enum class Role(val level: Long?) {
        Owner(null),
        Administrator(ADMIN),
        Assistant(ASSISTANT),
        Subscriber(null),
    }

    enum class Right(val fields: List<String> = emptyList(), val events: List<String> = emptyList()) {
        Publish(events = listOf(
            "m.room.message",
            "m.room.encrypted",
            "m.sticker",
            "m.poll.start",
            "m.poll.end",
            "org.matrix.msc3381.poll.start",
            "org.matrix.msc3381.poll.end",
        )),
        Pin(events = listOf("m.room.pinned_events")),
        RemovePosts(fields = listOf("redact")),
        Invite(fields = listOf("invite")),
        ModerateMembers(fields = listOf("kick", "ban")),
        EditProfile(events = listOf("m.room.name", "m.room.avatar", "m.room.topic")),
    }

    val defaultRights = setOf(Right.Publish, Right.Pin)

    fun role(power: Long, creator: Boolean): Role = when {
        creator || power >= 150 -> Role.Owner
        power >= ADMIN -> Role.Administrator
        power >= ASSISTANT -> Role.Assistant
        else -> Role.Subscriber
    }

    fun configured(power: JsonObject): Boolean = power.level(VERSION) == 1L

    fun assistantRights(power: JsonObject): Set<Right> {
        if (!configured(power)) return defaultRights
        val events = power.objectAt("events")
        return Right.entries.filter { right ->
            right.fields.all { power.level(it, ADMIN) <= ASSISTANT } &&
                right.events.all { events.level(it, ADMIN) <= ASSISTANT }
        }.toSet()
    }

    fun configure(power: JsonObject, rights: Set<Right>): JsonObject {
        val updated = power.toMutableMap()
        val events = power.objectAt("events").toMutableMap()
        updated[VERSION] = JsonPrimitive(1)
        updated["users_default"] = JsonPrimitive(0)
        updated["events_default"] = JsonPrimitive(ADMIN)
        updated["state_default"] = JsonPrimitive(ADMIN)
        Right.entries.forEach { right ->
            val level = JsonPrimitive(if (right in rights) ASSISTANT else ADMIN)
            right.fields.forEach { updated[it] = level }
            right.events.forEach { events[it] = level }
        }
        listOf(POWER_LEVELS, "m.room.tombstone", "m.room.server_acl", "m.room.encryption").forEach { type ->
            events[type] = JsonPrimitive(maxOf((events[type] as? JsonPrimitive)?.longOrNull ?: 0L, OWNER))
        }
        listOf("m.reaction", "m.room.redaction", "m.poll.response", "org.matrix.msc3381.poll.response").forEach { type ->
            events.putIfAbsent(type, JsonPrimitive(0))
        }
        updated["events"] = JsonObject(events)
        return JsonObject(updated)
    }

    fun canAssign(actorRole: Role, actorPower: Long, targetRole: Role, targetPower: Long): Boolean =
        actorRole == Role.Owner && targetRole != Role.Owner && targetPower < actorPower

    suspend fun load(room: JoinedRoom, client: MatrixClient): JsonObject =
        checkNotNull(ChannelDiscussion.readRoomState(client, room.roomId, POWER_LEVELS).getOrThrow())

    suspend fun initialize(room: JoinedRoom, client: MatrixClient) {
        val power = load(room, client)
        if (!configured(power)) room.sendRawStateEvent(POWER_LEVELS, "", configure(power, defaultRights).toString()).getOrThrow()
    }

    suspend fun saveAssistantRights(room: JoinedRoom, client: MatrixClient, rights: Set<Right>) {
        val power = load(room, client)
        requireOwner(room, power)
        room.sendRawStateEvent(POWER_LEVELS, "", configure(power, rights).toString()).getOrThrow()
    }

    suspend fun assign(room: JoinedRoom, client: MatrixClient, target: UserId, desired: Role) {
        val power = load(room, client)
        val actor = requireOwner(room, power)
        val targetPower = userLevel(room, power, target)
        val targetRole = role(targetPower, target in room.info().creators)
        check(configured(power) && desired != Role.Owner && target.value != room.sessionId.value &&
            canAssign(Role.Owner, actor, targetRole, targetPower))
        check(room.getUpdatedMember(target).getOrThrow().membership == RoomMembershipState.JOIN)
        val users = power.objectAt("users").toMutableMap()
        val level = desired.level
        if (level != null) users[target.value] = JsonPrimitive(level) else users.remove(target.value)
        val updated = JsonObject(power + ("users" to JsonObject(users)))
        room.sendRawStateEvent(POWER_LEVELS, "", updated.toString()).getOrThrow()
    }

    private suspend fun requireOwner(room: JoinedRoom, power: JsonObject): Long {
        val actor = UserId(room.sessionId.value)
        val level = userLevel(room, power, actor)
        check(role(level, actor in room.info().creators) == Role.Owner &&
            room.roomPermissions().getOrThrow().canOwnUserSendState(StateEventType.RoomPowerLevels))
        return level
    }

    private fun userLevel(room: JoinedRoom, power: JsonObject, user: UserId): Long {
        if (room.info().privilegedCreatorRole && user in room.info().creators) return Long.MAX_VALUE
        return power.objectAt("users").level(user.value, power.level("users_default"))
    }

    private fun JsonObject.objectAt(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.level(key: String, default: Long = 0) = (this[key] as? JsonPrimitive)?.longOrNull ?: default
}
