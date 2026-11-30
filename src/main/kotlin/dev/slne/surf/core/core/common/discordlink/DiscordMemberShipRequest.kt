package dev.slne.surf.core.core.common.discordlink

import dev.slne.surf.redis.request.RedisRequest
import kotlinx.serialization.Serializable

/**
 * Sent by surf-core's `discord-link` join gate (formerly surf-whitelist). surf-redis identifies the
 * request by its fully qualified class name, so package and name must stay identical to
 * `dev.slne.surf.core.core.common.discordlink.DiscordMemberShipRequest` in surf-core.
 */
@Serializable
data class DiscordMemberShipRequest(
    val discordUserId: Long
) : RedisRequest()
