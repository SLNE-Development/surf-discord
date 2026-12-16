package dev.slne.surf.discord.database

import dev.slne.surf.api.core.service.PlayerLookupService
import java.util.*

data class SocialEntry(
    val webUserId: UUID,
    val discordId: Long,
    val minecraftUuid: UUID,
    val blocked: Boolean = false
) {
    suspend fun getMinecraftName() = PlayerLookupService.getUsername(minecraftUuid)
}
