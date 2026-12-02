/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */
package io.element.android.features.roomdetails.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.element.android.libraries.channelcomments.ChannelRoles
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.designsystem.theme.components.Text
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.UserId
import io.element.android.libraries.matrix.api.room.JoinedRoom
import io.element.android.libraries.matrix.api.room.RoomMember
import io.element.android.libraries.matrix.api.room.RoomMembershipState
import io.element.android.libraries.matrix.api.room.StateEventType
import io.element.android.libraries.ui.strings.CommonStrings
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

private enum class MembersPane { Members, Rights, Role, Moderate }

@Composable
internal fun ChannelMembersDialog(room: JoinedRoom, client: MatrixClient, close: () -> Unit) {
    var pane by remember { mutableStateOf(MembersPane.Members) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var power by remember { mutableStateOf<JsonObject?>(null) }
    var rights by remember { mutableStateOf(ChannelRoles.defaultRights) }
    var members by remember { mutableStateOf<List<RoomMember>>(emptyList()) }
    var target by remember { mutableStateOf<RoomMember?>(null) }
    var chosen by remember { mutableStateOf(ChannelRoles.Role.Subscriber) }
    var search by remember { mutableStateOf("") }
    var invitee by remember { mutableStateOf("") }
    var mayEdit by remember { mutableStateOf(false) }
    var mayInvite by remember { mutableStateOf(false) }
    var mayKick by remember { mutableStateOf(false) }
    var mayBan by remember { mutableStateOf(false) }
    val ownerIds = room.info().creators
    val currentUser = UserId(room.sessionId.value)
    val rawOwnLevel = room.info().roomPowerLevels?.powerLevelOf(currentUser) ?: 0L
    val ownLevel = if (room.info().privilegedCreatorRole && currentUser in ownerIds) Long.MAX_VALUE else rawOwnLevel
    val ownRole = ChannelRoles.role(ownLevel, currentUser in ownerIds)
    val configured = power?.let(ChannelRoles::configured) == true
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        val state = ChannelRoles.load(room, client)
        power = state
        rights = ChannelRoles.assistantRights(state)
        val permissions = room.roomPermissions().getOrThrow()
        mayEdit = ownRole == ChannelRoles.Role.Owner && permissions.canOwnUserSendState(StateEventType.RoomPowerLevels)
        mayInvite = permissions.canOwnUserInvite()
        mayKick = permissions.canOwnUserKick()
        mayBan = permissions.canOwnUserBan()
        val limit = room.info().activeMembersCount.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
        members = room.getMembers(limit).getOrThrow().filter { it.membership == RoomMembershipState.JOIN }
    }

    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            failed = runCatchingExceptions {
                block()
                refresh()
                pane = MembersPane.Members
            }.isFailure
            busy = false
        }
    }

    LaunchedEffect(room.roomId) {
        failed = runCatchingExceptions { refresh() }.isFailure
        busy = false
    }

    fun roleOf(member: RoomMember) = ChannelRoles.role(member.powerLevel, member.userId in ownerIds)
    fun back() {
        failed = false
        if (pane == MembersPane.Members) close() else pane = MembersPane.Members
    }

    val title = when (pane) {
        MembersPane.Members -> R.string.channel_roles
        MembersPane.Rights -> R.string.channel_assistant_rights
        MembersPane.Role -> R.string.channel_change_member_role
        MembersPane.Moderate -> R.string.channel_member_actions
    }
    AlertDialog(
        onDismissRequest = { if (!busy) back() },
        title = { Text(stringResource(title)) },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 470.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when (pane) {
                    MembersPane.Members -> {
                        item {
                            Text(stringResource(R.string.channel_own_role, stringResource(ownRole.title())))
                            if (mayEdit) TextButton(enabled = !busy, onClick = { pane = MembersPane.Rights }) {
                                Text(stringResource(if (configured) R.string.channel_assistant_rights else R.string.channel_apply_roles))
                            }
                            if (mayInvite) {
                                OutlinedTextField(
                                    value = invitee,
                                    onValueChange = { invitee = it },
                                    label = { Text(stringResource(R.string.channel_invitee_id)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                TextButton(enabled = !busy && invitee.trim().startsWith("@"), onClick = {
                                    perform {
                                        room.inviteUserById(UserId(invitee.trim())).getOrThrow()
                                        invitee = ""
                                    }
                                }) { Text(stringResource(R.string.channel_invite_member)) }
                            }
                            OutlinedTextField(
                                value = search,
                                onValueChange = { search = it },
                                label = { Text(stringResource(R.string.channel_find_member)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        ChannelRoles.Role.entries.forEach { role ->
                            val group = members.filter { member ->
                                roleOf(member) == role && (member.displayNameOrDefault.contains(search.trim(), ignoreCase = true) ||
                                    member.userId.value.contains(search.trim(), ignoreCase = true))
                            }
                            if (group.isNotEmpty()) item { Text(stringResource(role.groupTitle(), group.size)) }
                            items(group, key = { it.userId.value }) { member ->
                                val edit = mayEdit && configured && member.userId != currentUser &&
                                    ChannelRoles.canAssign(ownRole, ownLevel, role, member.powerLevel)
                                val moderate = member.userId != currentUser && role != ChannelRoles.Role.Owner &&
                                    ownLevel > member.powerLevel && (mayKick || mayBan)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(member.displayNameOrDefault)
                                        Text(member.userId.value)
                                    }
                                    if (edit) TextButton(enabled = !busy, onClick = {
                                        target = member
                                        chosen = role
                                        pane = MembersPane.Role
                                    }) { Text(stringResource(R.string.channel_change_member_role)) }
                                    if (moderate) TextButton(enabled = !busy, onClick = {
                                        target = member
                                        pane = MembersPane.Moderate
                                    }) { Text(stringResource(R.string.channel_member_actions)) }
                                }
                            }
                        }
                    }
                    MembersPane.Rights -> {
                        if (!configured) item { Text(stringResource(R.string.channel_roles_apply_description)) }
                        items(ChannelRoles.Right.entries) { right ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = right in rights, enabled = !busy, onCheckedChange = { enabled ->
                                    rights = if (enabled) rights + right else rights - right
                                })
                                Text(stringResource(right.title()))
                            }
                        }
                    }
                    MembersPane.Role -> {
                        item { Text(target?.displayNameOrDefault.orEmpty()) }
                        items(ChannelRoles.Role.entries.filterNot { it == ChannelRoles.Role.Owner }) { role ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = role == chosen, enabled = !busy, onClick = { chosen = role })
                                Text(stringResource(role.title()))
                            }
                        }
                    }
                    MembersPane.Moderate -> {
                        item { Text(target?.displayNameOrDefault.orEmpty()) }
                        target?.let { member ->
                            if (mayKick) item { TextButton(enabled = !busy, onClick = {
                                perform { room.kickUser(member.userId).getOrThrow() }
                            }) { Text(stringResource(R.string.channel_remove_member)) } }
                            if (mayBan) item { TextButton(enabled = !busy, onClick = {
                                perform { room.banUser(member.userId).getOrThrow() }
                            }) { Text(stringResource(R.string.channel_ban_member)) } }
                        }
                    }
                }
                if (failed) item { Text(stringResource(CommonStrings.common_error)) }
            }
        },
        confirmButton = {
            when (pane) {
                MembersPane.Members, MembersPane.Moderate -> TextButton(enabled = !busy, onClick = ::back) {
                    Text(stringResource(if (pane == MembersPane.Members) CommonStrings.action_close else CommonStrings.action_back))
                }
                MembersPane.Rights -> TextButton(enabled = mayEdit && !busy, onClick = {
                    perform { ChannelRoles.saveAssistantRights(room, client, rights) }
                }) { Text(stringResource(CommonStrings.action_save)) }
                MembersPane.Role -> target?.let { member ->
                    TextButton(enabled = !busy && chosen != roleOf(member), onClick = {
                        perform { ChannelRoles.assign(room, client, member.userId, chosen) }
                    }) { Text(stringResource(CommonStrings.action_save)) }
                }
            }
        },
        dismissButton = {
            if (pane == MembersPane.Role || pane == MembersPane.Rights) TextButton(enabled = !busy, onClick = ::back) {
                Text(stringResource(CommonStrings.action_back))
            }
        },
    )
}

private fun ChannelRoles.Role.title() = when (this) {
    ChannelRoles.Role.Owner -> R.string.channel_owner
    ChannelRoles.Role.Administrator -> R.string.channel_admin
    ChannelRoles.Role.Assistant -> R.string.channel_assistant
    ChannelRoles.Role.Subscriber -> R.string.channel_subscriber
}

private fun ChannelRoles.Role.groupTitle() = when (this) {
    ChannelRoles.Role.Owner -> R.string.channel_owners
    ChannelRoles.Role.Administrator -> R.string.channel_admins
    ChannelRoles.Role.Assistant -> R.string.channel_assistants
    ChannelRoles.Role.Subscriber -> R.string.channel_subscribers
}

private fun ChannelRoles.Right.title() = when (this) {
    ChannelRoles.Right.Publish -> R.string.channel_right_publish
    ChannelRoles.Right.Pin -> R.string.channel_right_pin
    ChannelRoles.Right.RemovePosts -> R.string.channel_right_remove_posts
    ChannelRoles.Right.Invite -> R.string.channel_right_invite
    ChannelRoles.Right.ModerateMembers -> R.string.channel_right_moderate
    ChannelRoles.Right.EditProfile -> R.string.channel_right_edit_profile
}
