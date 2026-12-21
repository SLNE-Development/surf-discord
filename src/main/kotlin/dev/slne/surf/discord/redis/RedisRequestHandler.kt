package dev.slne.surf.discord.redis

import com.github.benmanes.caffeine.cache.Caffeine
import dev.slne.surf.core.core.common.discordlink.DiscordMemberShipRequest
import dev.slne.surf.core.core.common.discordlink.DiscordMemberShipResponse
import dev.slne.surf.discord.faq.FaqPlatform
import dev.slne.surf.discord.faq.FaqService
import dev.slne.surf.discord.jda
import dev.slne.surf.discord.util.findMember
import dev.slne.surf.moderation.tools.faq.redis.MinecraftFaqData
import dev.slne.surf.moderation.tools.faq.redis.MinecraftFaqsRequest
import dev.slne.surf.moderation.tools.faq.redis.MinecraftFaqsResponse
import dev.slne.surf.redis.request.HandleRedisRequest
import dev.slne.surf.redis.request.RequestContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import net.dv8tion.jda.api.JDA
import kotlin.time.Duration.Companion.days
import kotlin.time.toJavaDuration

object RedisRequestHandler {
    private val confirmedMembers = Caffeine.newBuilder()
        .maximumSize(100_000)
        .expireAfterWrite(7.days.toJavaDuration())
        .build<Long, Unit>()

    @HandleRedisRequest
    fun handleDiscordMembershipRequest(context: RequestContext<DiscordMemberShipRequest>) =
        context.launch(Dispatchers.IO) {
            val discordUserId = context.request.discordUserId

            context.respond(DiscordMemberShipResponse(isMember(discordUserId)))
        }

    /**
     * Returns whether the user is a member of any guild of the bot.
     *
     * While guilds are missing from the cache, for example during a Discord outage, a member confirmed
     * earlier still counts as one.
     */
    private suspend fun isMember(discordUserId: Long): Boolean {
        if (jda.guilds.any { it.findMember(discordUserId) != null }) {
            confirmedMembers.put(discordUserId, Unit)
            return true
        }

        if (isGuildCacheComplete()) {
            confirmedMembers.invalidate(discordUserId)
            return false
        }

        return confirmedMembers.getIfPresent(discordUserId) != null
    }

    private fun isGuildCacheComplete(): Boolean {
        return jda.status == JDA.Status.CONNECTED && jda.unavailableGuilds.isEmpty()
    }

    @HandleRedisRequest
    suspend fun handleMinecraftFaqsRequest(context: RequestContext<MinecraftFaqsRequest>) {
        if (context.request.refresh) {
            FaqService.refresh()
        }

        context.respond(
            MinecraftFaqsResponse(
                FaqService.all()
                    .filter { it.isActive(FaqPlatform.MINECRAFT) }
                    .map {
                        val translation = it.translation()
                        MinecraftFaqData(it.key, translation.question, translation.shortText)
                    }
            )
        )
    }
}