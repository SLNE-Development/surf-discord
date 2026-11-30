package dev.slne.surf.core.core.common.discordlink

import dev.slne.surf.redis.request.RedisResponse
import kotlinx.serialization.Serializable

/** The answer to [DiscordMemberShipRequest]; same fully qualified name as in surf-core. */
@Serializable
data class DiscordMemberShipResponse(
    val isMember: Boolean
) : RedisResponse()
