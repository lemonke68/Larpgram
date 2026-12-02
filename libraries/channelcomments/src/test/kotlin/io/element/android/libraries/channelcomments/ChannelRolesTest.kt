/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 */
package io.element.android.libraries.channelcomments

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Test

class ChannelRolesTest {
    @Test
    fun `applying the role scheme preserves legacy members and unrelated thresholds`() {
        val existing = ChannelDiscussion.json.parseToJsonElement(
            """{"events_default":100,"users":{"@creator:example.org":100,"@admin:example.org":100},"events":{"example.custom":120}}"""
        ).jsonObject
        assertThat(ChannelRoles.configured(existing)).isFalse()
        val updated = ChannelRoles.configure(existing, ChannelRoles.defaultRights)
        assertThat(updated["users"]).isEqualTo(existing["users"])
        assertThat(updated["events"]!!.jsonObject["example.custom"]!!.jsonPrimitive.long).isEqualTo(120L)
        assertThat(ChannelRoles.configured(updated)).isTrue()
    }

    @Test
    fun `assistant permissions apply to plain and encrypted posts with a separate moderation threshold`() {
        val rights = setOf(ChannelRoles.Right.Pin, ChannelRoles.Right.RemovePosts, ChannelRoles.Right.Invite)
        val power = ChannelRoles.configure(kotlinx.serialization.json.JsonObject(emptyMap()), rights)
        val events = power["events"]!!.jsonObject
        assertThat(ChannelRoles.assistantRights(power)).containsExactlyElementsIn(rights)
        assertThat(events["m.room.message"]!!.jsonPrimitive.long).isEqualTo(90L)
        assertThat(events["m.room.encrypted"]!!.jsonPrimitive.long).isEqualTo(90L)
        assertThat(events["m.room.pinned_events"]!!.jsonPrimitive.long).isEqualTo(50L)
        assertThat(events["m.room.power_levels"]!!.jsonPrimitive.long).isEqualTo(100L)
        assertThat(events["m.reaction"]!!.jsonPrimitive.long).isEqualTo(0L)
        assertThat(power["redact"]!!.jsonPrimitive.long).isEqualTo(50L)
        assertThat(power["invite"]!!.jsonPrimitive.long).isEqualTo(50L)
    }

    @Test
    fun `owner can assign lower roles and cannot change another owner or an equal level`() {
        val owner = ChannelRoles.Role.Owner
        val admin = ChannelRoles.Role.Administrator
        val assistant = ChannelRoles.Role.Assistant
        assertThat(ChannelRoles.role(100, creator = true)).isEqualTo(owner)
        assertThat(ChannelRoles.role(100, creator = false)).isEqualTo(admin)
        assertThat(ChannelRoles.canAssign(owner, 100, admin, 90)).isTrue()
        assertThat(ChannelRoles.canAssign(owner, 100, admin, 100)).isFalse()
        assertThat(ChannelRoles.canAssign(owner, 100, owner, 0)).isFalse()
        assertThat(ChannelRoles.canAssign(admin, 90, assistant, 50)).isFalse()
    }
}
