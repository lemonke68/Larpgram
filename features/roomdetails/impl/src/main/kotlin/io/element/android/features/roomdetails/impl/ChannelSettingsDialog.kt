/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */
package io.element.android.features.roomdetails.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.element.android.libraries.channelcomments.ChannelDiscussion
import io.element.android.libraries.channelcomments.ChannelReactionPolicy
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.room.CurrentUserMembership
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.RoomMembershipState
import io.element.android.libraries.matrix.api.room.StateEventType
import io.element.android.libraries.matrix.api.createroom.CreateRoomParameters
import io.element.android.libraries.matrix.api.createroom.RoomPreset
import io.element.android.libraries.matrix.api.roomdirectory.RoomVisibility
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

private enum class ChannelSettingsPane { Main, Discussion, Reactions }

@Composable
internal fun ChannelSettingsDialog(
    room: JoinedRoom,
    client: MatrixClient,
    onEditProfile: () -> Unit,
    onAccess: (() -> Unit)?,
    onRoles: (() -> Unit)?,
    onClose: () -> Unit,
) {
    var pane by remember { mutableStateOf(ChannelSettingsPane.Main) }
    var busy by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var linked by remember { mutableStateOf<RoomId?>(null) }
    var selected by remember { mutableStateOf<RoomId?>(null) }
    var created by remember { mutableStateOf<RoomId?>(null) }
    var policy by remember { mutableStateOf(ChannelReactionPolicy()) }
    var keys by remember { mutableStateOf("") }
    var mayLink by remember { mutableStateOf(false) }
    var mayConfigureReactions by remember { mutableStateOf(false) }
    val rooms by client.roomListService.allRooms.summaries.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val defaultDiscussionName = stringResource(R.string.channel_default_discussion_name, room.info().name.orEmpty())
    val eligible = rooms.filter { summary ->
        val info = summary.info
        info.id != room.roomId && info.currentUserMembership == CurrentUserMembership.JOINED &&
            !info.isSpace && !info.isDm && (info.roomPowerLevels?.values?.eventsDefault ?: 0L) == 0L &&
            (room.info().isEncrypted != true || info.isEncrypted == true)
    }
    fun perform(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            failed = runCatchingExceptions { block() }.isFailure
            busy = false
        }
    }

    LaunchedEffect(room.roomId) {
        failed = runCatchingExceptions {
            val permissions = room.roomPermissions().getOrThrow()
            mayLink = permissions.canOwnUserSendState(StateEventType.Custom(ChannelDiscussion.DISCUSSION_STATE_TYPE))
            mayConfigureReactions = permissions.canOwnUserSendState(StateEventType.Custom(ChannelReactionPolicy.STATE_TYPE))
            if (mayLink) linked = ChannelDiscussion.resolveDiscussionRoomId(room, client)
            selected = linked
            if (mayConfigureReactions) policy = ChannelReactionPolicy.load(room, client).getOrThrow()
            keys = policy.keys.joinToString(" ")
            ready = true
        }.isFailure
    }

    suspend fun saveDiscussion(id: RoomId?) {
        val content = buildJsonObject { put("room", id?.let { JsonPrimitive(it.value) } ?: JsonNull) }
        room.sendRawStateEvent(ChannelDiscussion.DISCUSSION_STATE_TYPE, "", content.toString()).getOrThrow()
        linked = id
        selected = id
        pane = ChannelSettingsPane.Main
    }

    val title = when (pane) {
        ChannelSettingsPane.Main -> R.string.channel_settings
        ChannelSettingsPane.Discussion -> R.string.channel_discussion
        ChannelSettingsPane.Reactions -> R.string.channel_reactions
    }
    val selectedKeys = keys.trim().split(Regex("\\s+")).filter(String::isNotBlank).distinct()
    AlertDialog(
        onDismissRequest = {
            if (!busy) {
                if (pane == ChannelSettingsPane.Main) onClose() else pane = ChannelSettingsPane.Main
            }
        },
        title = { Text(stringResource(title)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when (pane) {
                    ChannelSettingsPane.Main -> {
                        TextButton(onClick = onEditProfile) { Text(stringResource(R.string.channel_edit_profile)) }
                        if (onAccess != null) TextButton(onClick = onAccess) { Text(stringResource(R.string.channel_access)) }
                        if (onRoles != null) TextButton(onClick = onRoles) { Text(stringResource(R.string.channel_roles)) }
                        if (mayLink && ready) TextButton(onClick = { pane = ChannelSettingsPane.Discussion }) {
                            Text(stringResource(R.string.channel_discussion))
                        }
                        if (mayConfigureReactions && ready) TextButton(onClick = { pane = ChannelSettingsPane.Reactions }) {
                            Text(stringResource(R.string.channel_reactions))
                        }
                    }
                    ChannelSettingsPane.Discussion -> {
                        val linkedName = rooms.firstOrNull { it.roomId == linked }?.info?.name ?: linked?.value
                        Text(linkedName ?: stringResource(R.string.channel_discussion_unlinked))
                        eligible.forEach { summary ->
                            ChannelSettingChoice(summary.info.name ?: summary.roomId.value, selected == summary.roomId) {
                                selected = summary.roomId
                            }
                        }
                        TextButton(enabled = !busy, onClick = {
                            perform {
                                val invitees = room.getMembers(limit = room.info().activeMembersCount.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()).getOrThrow().filter { member ->
                                    member.membership == RoomMembershipState.JOIN && member.userId.value != room.sessionId.value
                                }.map { it.userId }
                                val group = created ?: client.createRoom(
                                    CreateRoomParameters(
                                        name = defaultDiscussionName,
                                        isEncrypted = room.info().isEncrypted == true,
                                        isDirect = false,
                                        visibility = RoomVisibility.Private,
                                        preset = RoomPreset.PRIVATE_CHAT,
                                        invite = invitees,
                                    )
                                ).getOrThrow().also { created = it }
                                saveDiscussion(group)
                                created = null
                            }
                        }) { Text(stringResource(R.string.channel_discussion_create)) }
                        if (linked != null) TextButton(enabled = !busy, onClick = { perform { saveDiscussion(null) } }) {
                            Text(stringResource(R.string.channel_discussion_unlink))
                        }
                    }
                    ChannelSettingsPane.Reactions -> {
                        ChannelReactionPolicy.Mode.entries.forEach { mode ->
                            val label = when (mode) {
                                ChannelReactionPolicy.Mode.All -> R.string.channel_reactions_all
                                ChannelReactionPolicy.Mode.Selected -> R.string.channel_reactions_selected
                                ChannelReactionPolicy.Mode.Off -> R.string.channel_reactions_off
                            }
                            ChannelSettingChoice(stringResource(label), policy.mode == mode) { policy = policy.copy(mode = mode) }
                        }
                        if (policy.mode == ChannelReactionPolicy.Mode.Selected) {
                            OutlinedTextField(
                                value = keys,
                                onValueChange = { keys = it },
                                enabled = !busy,
                                label = { Text(stringResource(R.string.channel_reactions_keys)) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                if (failed) Text(stringResource(CommonStrings.common_error))
            }
        },
        confirmButton = {
            when (pane) {
                ChannelSettingsPane.Main -> TextButton(onClick = onClose) { Text(stringResource(CommonStrings.action_close)) }
                ChannelSettingsPane.Discussion -> TextButton(
                    enabled = !busy && selected != null && selected != linked,
                    onClick = { perform { saveDiscussion(selected) } },
                ) { Text(stringResource(CommonStrings.action_save)) }
                ChannelSettingsPane.Reactions -> TextButton(
                    enabled = !busy && (policy.mode != ChannelReactionPolicy.Mode.Selected || selectedKeys.isNotEmpty()),
                    onClick = {
                        perform {
                            if (policy.mode != ChannelReactionPolicy.Mode.Off) ChannelReactionPolicy.enableSubscriberReactions(room, client)
                            room.sendRawStateEvent(ChannelReactionPolicy.STATE_TYPE, "", policy.copy(keys = selectedKeys).encode()).getOrThrow()
                            pane = ChannelSettingsPane.Main
                        }
                    },
                ) { Text(stringResource(CommonStrings.action_save)) }
            }
        },
        dismissButton = {
            if (pane != ChannelSettingsPane.Main) TextButton(enabled = !busy, onClick = {
                failed = false
                pane = ChannelSettingsPane.Main
            }) { Text(stringResource(CommonStrings.action_back)) }
        },
    )
}

@Composable
private fun ChannelSettingChoice(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.weight(1f))
    }
}
