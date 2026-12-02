/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.createroom.impl.configureroom

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import im.vector.app.features.analytics.plan.CreatedRoom
import io.element.android.features.createroom.impl.R
import io.element.android.features.enterprise.api.SessionEnterpriseService
import io.element.android.libraries.architecture.AsyncAction
import io.element.android.libraries.architecture.Presenter
import io.element.android.libraries.architecture.runCatchingUpdatingState
import io.element.android.libraries.channelcomments.ChannelDiscussion
import io.element.android.libraries.channelcomments.ChannelReactionPolicy
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.featureflag.api.FeatureFlags
import io.element.android.libraries.matrix.api.MatrixClient
import io.element.android.libraries.matrix.api.core.RoomId
import io.element.android.libraries.matrix.api.createroom.CreateRoomParameters
import io.element.android.libraries.matrix.api.createroom.RoomPreset
import io.element.android.libraries.matrix.api.room.alias.RoomAliasHelper
import io.element.android.libraries.matrix.api.room.history.RoomHistoryVisibility
import io.element.android.libraries.matrix.api.room.join.JoinRule
import io.element.android.libraries.matrix.api.roomdirectory.RoomVisibility
import io.element.android.libraries.matrix.api.spaces.SpaceRoom
import io.element.android.libraries.matrix.api.user.MatrixUser
import io.element.android.libraries.matrix.ui.media.AvatarAction
import io.element.android.libraries.matrix.ui.room.address.RoomAddressValidity
import io.element.android.libraries.matrix.ui.room.address.RoomAddressValidityEffect
import io.element.android.libraries.mediapickers.api.PickerProvider
import io.element.android.libraries.mediaupload.api.MediaOptimizationConfigProvider
import io.element.android.libraries.mediaupload.api.MediaPreProcessor
import io.element.android.libraries.permissions.api.PermissionsEvent
import io.element.android.libraries.permissions.api.PermissionsPresenter
import io.element.android.services.analytics.api.AnalyticsService
import io.element.android.services.toolbox.api.strings.StringProvider
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import timber.log.Timber
import kotlin.jvm.optionals.getOrDefault
import kotlin.jvm.optionals.getOrNull
import kotlin.time.Duration.Companion.seconds

@AssistedInject
class ConfigureRoomPresenter(
    @Assisted private val isSpace: Boolean,
    @Assisted private val isChannel: Boolean,
    @Assisted private val initialParentSpaceId: RoomId?,
    // Правка форка: приглашённые с шага выбора людей.
    @Assisted private val initialInvites: List<MatrixUser>,
    private val dataStore: CreateRoomConfigStore,
    private val matrixClient: MatrixClient,
    private val mediaPickerProvider: PickerProvider,
    private val mediaPreProcessor: MediaPreProcessor,
    private val analyticsService: AnalyticsService,
    permissionsPresenterFactory: PermissionsPresenter.Factory,
    private val featureFlagService: FeatureFlagService,
    private val roomAliasHelper: RoomAliasHelper,
    private val mediaOptimizationConfigProvider: MediaOptimizationConfigProvider,
    private val sessionEnterpriseService: SessionEnterpriseService,
    // Правка форка: имя обсуждения канала на языке создателя.
    private val stringProvider: StringProvider,
) : Presenter<ConfigureRoomState> {
    @AssistedFactory
    interface Factory {
        fun create(isSpace: Boolean, isChannel: Boolean, initialParentSpaceId: RoomId?, initialInvites: List<MatrixUser>): ConfigureRoomPresenter
    }

    private val cameraPermissionPresenter: PermissionsPresenter = permissionsPresenterFactory.create(android.Manifest.permission.CAMERA)
    private var pendingPermissionRequest = false
    private val createdDiscussions = mutableMapOf<RoomId, RoomId>()

    @Composable
    override fun present(): ConfigureRoomState {
        val cameraPermissionState = cameraPermissionPresenter.present()
        val createRoomConfig by dataStore.getCreateRoomConfigFlow().collectAsState()
        val homeserverName = remember { matrixClient.userIdServerName() }
        val isKnockFeatureEnabled by remember {
            featureFlagService.isFeatureEnabledFlow(FeatureFlags.Knock)
        }.collectAsState(initial = false)
        val arePublicRoomsDisabled by produceState(false) {
            value = sessionEnterpriseService.arePublicRoomsDisabledByHomeserver()
        }
        val roomAddressValidity = remember {
            mutableStateOf<RoomAddressValidity>(RoomAddressValidity.Unknown)
        }

        val cameraPhotoPicker = mediaPickerProvider.registerCameraPhotoPicker(
            onResult = { uri -> if (uri != null) dataStore.setAvatarUri(uri = uri, cached = true) },
        )
        val galleryImagePicker = mediaPickerProvider.registerGalleryImagePicker(
            onResult = { uri -> if (uri != null) dataStore.setAvatarUri(uri = uri) }
        )

        val avatarActions by remember(createRoomConfig.avatarUri) {
            derivedStateOf {
                listOfNotNull(
                    AvatarAction.TakePhoto,
                    AvatarAction.ChoosePhoto,
                    AvatarAction.Remove.takeIf { createRoomConfig.avatarUri != null },
                ).toImmutableList()
            }
        }

        var spaces by remember { mutableStateOf<ImmutableList<SpaceRoom>>(persistentListOf()) }
        LaunchedEffect(Unit) {
            dataStore.setInvites(initialInvites)
            spaces = matrixClient.spaceService.editableSpaces().getOrElse { emptyList() }.toImmutableList()
            val parentSpace = spaces.find { it.roomId == initialParentSpaceId }
            parentSpace?.let {
                dataStore.setParentSpace(parentSpace = parentSpace, updateVisibility = true)
            }
        }

        LaunchedEffect(cameraPermissionState.permissionGranted) {
            if (cameraPermissionState.permissionGranted && pendingPermissionRequest) {
                pendingPermissionRequest = false
                cameraPhotoPicker.launch()
            }
        }

        RoomAddressValidityEffect(
            client = matrixClient,
            roomAliasHelper = roomAliasHelper,
            newRoomAddress = createRoomConfig.visibilityState.roomAddress().getOrDefault(""),
            knownRoomAddress = null,
        ) { newRoomAddressValidity ->
            roomAddressValidity.value = newRoomAddressValidity
        }

        val localCoroutineScope = rememberCoroutineScope()
        val createRoomAction: MutableState<AsyncAction<RoomId>> = remember { mutableStateOf(AsyncAction.Uninitialized) }
        // Larpgram: remember the room already created by a previous attempt, so retrying a failed
        // multi-step channel setup (power levels + discussion group) does not create a duplicate.
        val createdRoomId: MutableState<RoomId?> = remember { mutableStateOf(null) }

        // Calculate available join rules based:
        // 1. If we are creating a space.
        // 2. If it has a parent space.
        // 3. If knocking is enabled.
        // 4. If the homeserver forbids public rooms.
        val parentSpace = createRoomConfig.parentSpace
        val availableJoinRules = remember(parentSpace, isSpace, isKnockFeatureEnabled, arePublicRoomsDisabled) {
            when {
                isSpace && parentSpace != null -> TODO("Adding a space to a parent space is not supported yet! How did you get here?")
                parentSpace == null || parentSpace.joinRule == JoinRule.Public -> listOfNotNull(
                    JoinRuleItem.PublicVisibility.Public.takeIf { !arePublicRoomsDisabled },
                    JoinRuleItem.PublicVisibility.AskToJoin.takeIf { !isSpace && isKnockFeatureEnabled },
                    JoinRuleItem.PrivateVisibility.Private,
                ).toImmutableList()
                else -> listOfNotNull(
                    JoinRuleItem.PrivateVisibility.Restricted(parentSpace.roomId),
                    JoinRuleItem.PrivateVisibility.AskToJoinRestricted(parentSpace.roomId).takeIf { isKnockFeatureEnabled },
                    JoinRuleItem.PrivateVisibility.Private,
                ).toImmutableList()
            }
        }
        val currentJoinRule = createRoomConfig.visibilityState.joinRuleItem
        LaunchedEffect(availableJoinRules, currentJoinRule) {
            // Find matching rule by type (ignoring parentSpaceId parameter for Restricted types)
            val matchingRule = when (currentJoinRule) {
                is JoinRuleItem.PrivateVisibility.Restricted ->
                    availableJoinRules.filterIsInstance<JoinRuleItem.PrivateVisibility.Restricted>().firstOrNull()
                is JoinRuleItem.PrivateVisibility.AskToJoinRestricted ->
                    availableJoinRules.filterIsInstance<JoinRuleItem.PrivateVisibility.AskToJoinRestricted>().firstOrNull()
                else -> availableJoinRules.find { it == currentJoinRule }
            }
            when {
                matchingRule == null -> {
                    // No matching type fallback to Private (always available)
                    dataStore.setJoinRule(JoinRuleItem.PrivateVisibility.Private)
                }
                matchingRule != currentJoinRule -> {
                    // Same type but different params (e.g., different parentSpaceId), update
                    dataStore.setJoinRule(matchingRule)
                }
            }
        }

        fun createRoom(config: CreateRoomConfig) {
            createRoomAction.value = AsyncAction.Uninitialized
            localCoroutineScope.createRoom(config, createRoomAction, createdRoomId)
        }

        fun handleEvent(event: ConfigureRoomEvent) {
            when (event) {
                is ConfigureRoomEvent.RoomNameChanged -> dataStore.setRoomName(event.name)
                is ConfigureRoomEvent.TopicChanged -> dataStore.setTopic(event.topic)
                is ConfigureRoomEvent.JoinRuleChanged -> dataStore.setJoinRule(event.joinRuleItem)
                is ConfigureRoomEvent.RoomAddressChanged -> dataStore.setRoomAddress(event.roomAddress)
                is ConfigureRoomEvent.CreateRoom -> createRoom(createRoomConfig)
                is ConfigureRoomEvent.HandleAvatarAction -> {
                    when (event.action) {
                        AvatarAction.ChoosePhoto -> galleryImagePicker.launch()
                        AvatarAction.TakePhoto -> if (cameraPermissionState.permissionGranted) {
                            cameraPhotoPicker.launch()
                        } else {
                            pendingPermissionRequest = true
                            cameraPermissionState.eventSink(PermissionsEvent.RequestPermissions)
                        }
                        AvatarAction.Remove -> dataStore.setAvatarUri(uri = null)
                    }
                }
                is ConfigureRoomEvent.SetParentSpace -> {
                    dataStore.setParentSpace(event.space, false)
                }
                ConfigureRoomEvent.CancelCreateRoom -> {
                    createRoomAction.value = AsyncAction.Uninitialized
                }
            }
        }

        return ConfigureRoomState(
            config = createRoomConfig,
            avatarActions = avatarActions,
            createRoomAction = createRoomAction.value,
            cameraPermissionState = cameraPermissionState,
            homeserverName = homeserverName,
            roomAddressValidity = roomAddressValidity.value,
            availableJoinRules = availableJoinRules,
            spaces = spaces,
            isSpace = isSpace,
            isChannel = isChannel,
            eventSink = ::handleEvent,
        )
    }

    private fun CoroutineScope.createRoom(
        config: CreateRoomConfig,
        createRoomAction: MutableState<AsyncAction<RoomId>>,
        createdRoomId: MutableState<RoomId?>,
    ) = launch {
        suspend {
            val avatarUrl = config.avatarUri?.let { uploadAvatar(it.toUri()) }
            val params = when (config.visibilityState) {
                is RoomVisibilityState.Public -> {
                    CreateRoomParameters(
                        name = config.roomName,
                        topic = config.topic,
                        isEncrypted = false,
                        isDirect = false,
                        visibility = RoomVisibility.Public,
                        joinRuleOverride = config.visibilityState.joinRuleItem.toJoinRule()
                            // No need to specify the public join rule override, since the preset is already PUBLIC_CHAT
                            .takeIf { it != JoinRule.Public },
                        preset = RoomPreset.PUBLIC_CHAT,
                        invite = config.invites.map { it.userId },
                        avatar = avatarUrl,
                        roomAliasName = config.visibilityState.roomAddress(),
                        isSpace = isSpace,
                    )
                }
                is RoomVisibilityState.Private -> {
                    CreateRoomParameters(
                        name = config.roomName,
                        topic = config.topic,
                        isEncrypted = !sessionEnterpriseService.isEncryptionDisabledByHomeserver(),
                        isDirect = false,
                        visibility = RoomVisibility.Private,
                        // Правка форка: как в TG, новый участник группы видит всю историю. При
                        // `shared` rust SDK при приглашении передаёт ему ключи прошлых сообщений
                        // (MSC4268, enableShareHistoryOnInvite), шифрование при этом остаётся.
                        historyVisibilityOverride = RoomHistoryVisibility.Shared,
                        joinRuleOverride = config.visibilityState.joinRuleItem.toJoinRule()
                            // No need to specify the Invite join rule override, since the preset is already PRIVATE_CHAT
                            .takeIf { it != JoinRule.Invite },
                        preset = RoomPreset.PRIVATE_CHAT,
                        invite = config.invites.map { it.userId },
                        avatar = avatarUrl,
                        isSpace = isSpace,
                    )
                }
            }
            // Reuse the room from a previous failed attempt instead of creating a duplicate.
            val roomId = createdRoomId.value ?: matrixClient.createRoom(params)
                .onFailure { failure ->
                    Timber.e(failure, "Failed to create room")
                }
                .getOrThrow()
                .also { createdRoomId.value = it }

            // Add the newly created room to the parent space too
            if (config.parentSpace != null) {
                Timber.d("Adding room $roomId to parent space ${config.parentSpace.roomId}")
                // Wait until we receive the power level info for the room, as it's needed to check if it can be added to a space
                // TODO create some SDK function that does this instead?
                withTimeoutOrNull(30.seconds) {
                    matrixClient.getRoomInfoFlow(roomId).first { it.getOrNull()?.roomPowerLevels != null }
                } ?: error("Did not receive created room power levels for room $roomId, needed for adding it to a space")

                matrixClient.spaceService.addChildToSpace(spaceId = config.parentSpace.roomId, childId = roomId).getOrThrow()
            }

            // Channel: raise the power level required to send messages so only admins (PL 100)
            // can post — everyone else reads. Regular members will still be able to comment via
            // a linked discussion room. Done after creation as CreateRoomParameters
            // has no power-level override.
            if (isChannel) {
                val channel = matrixClient.getJoinedRoom(roomId) ?: error("Created channel is not joined yet")
                channel.use { room ->
                    val currentValues = room.powerLevels().getOrThrow()
                    room.updatePowerLevels(currentValues.copy(eventsDefault = CHANNEL_POST_POWER_LEVEL)).getOrThrow()
                    runCatchingExceptions {
                        ChannelReactionPolicy.enableSubscriberReactions(room, matrixClient)
                    }.onFailure { Timber.w(it, "Could not enable channel subscriber reactions") }
                }
                // Create the linked discussion group (Telegram-style comments): a normal group
                // where members can post; channel posts get mirrored here and replies are the
                // comments. Publish the link in shared state and cache it in account data.
                createLinkedDiscussionGroup(channelId = roomId, config = config, avatarUrl = avatarUrl)
            }

            // Everything succeeded — only now clear the form and record analytics, so a retry after
            // a mid-flow failure still has the config it needs (name, invites, avatar).
            dataStore.clearCachedData()
            analyticsService.capture(CreatedRoom(isDM = false))

            roomId
        }.runCatchingUpdatingState(createRoomAction)
            .onFailure { Timber.e(it, "Could not create room or add it to parent space ${config.parentSpace?.roomId}") }
    }

    private suspend fun createLinkedDiscussionGroup(
        channelId: RoomId,
        config: CreateRoomConfig,
        avatarUrl: String?,
    ) {
        // Idempotent on retry: if this channel already has a linked discussion group, don't create
        // a second one.
        val existing = matrixClient.getAccountData(ChannelDiscussion.ACCOUNT_DATA_TYPE).getOrThrow()
        val currentMap = existing
            ?.let { channelDiscussionsJson.decodeFromString<Map<String, String>>(it) }
            .orEmpty()
        val existingDiscussion = currentMap[channelId.value]?.let(::RoomId)
        val discussionParams = CreateRoomParameters(
            name = config.roomName?.let { stringProvider.getString(R.string.larpgram_channel_discussion_name, it) },
            topic = null,
            isEncrypted = !sessionEnterpriseService.isEncryptionDisabledByHomeserver(),
            isDirect = false,
            visibility = RoomVisibility.Private,
            preset = RoomPreset.PRIVATE_CHAT,
            invite = config.invites.map { it.userId },
            avatar = avatarUrl,
        )
        val discussionId = existingDiscussion ?: createdDiscussions[channelId] ?: matrixClient.createRoom(discussionParams).getOrThrow()
            .also { createdDiscussions[channelId] = it }
        val channel = matrixClient.getJoinedRoom(channelId) ?: error("Created channel is not joined yet")
        channel.use {
            it.sendRawStateEvent(
                ChannelDiscussion.DISCUSSION_STATE_TYPE,
                "",
                "{\"room\":" + channelDiscussionsJson.encodeToString(discussionId.value) + "}",
            ).getOrThrow()
        }
        // Cache the shared link for the creator and legacy clients.
        val updated = currentMap + (channelId.value to discussionId.value)
        matrixClient.setAccountData(
            ChannelDiscussion.ACCOUNT_DATA_TYPE,
            channelDiscussionsJson.encodeToString(updated),
        ).getOrThrow()
    }

    private suspend fun uploadAvatar(avatarUri: Uri): String {
        val preprocessed = mediaPreProcessor.process(
            uri = avatarUri,
            mimeType = MimeTypes.Jpeg,
            deleteOriginal = false,
            mediaOptimizationConfig = mediaOptimizationConfigProvider.get(),
        ).getOrThrow()
        val byteArray = preprocessed.file.readBytes()
        return matrixClient.uploadMedia(MimeTypes.Jpeg, byteArray).getOrThrow()
    }
}

/** Power level a member needs to post in a channel: admin only. */
private const val CHANNEL_POST_POWER_LEVEL = 100L

private val channelDiscussionsJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
