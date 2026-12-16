package dev.slne.surf.discord.config

import kotlinx.serialization.Serializable
import org.jetbrains.annotations.ApiStatus

@ApiStatus.Internal
@Serializable
data class BotConfig(
    val botToken: String,
    val luckpermsApi: LuckpermsApiConfig = LuckpermsApiConfig(),
    val roles: RoleConfig = RoleConfig()
)

val botConfig by lazy {
    BotConfig(
        EnvConfig.BOT_TOKEN,
        LuckpermsApiConfig(
            EnvConfig.LUCKPERMS_URL,
            EnvConfig.LUCKPERMS_TOKEN
        ),
        RoleConfig(
            EnvConfig.PREMIUM_ROLE_ID,
            EnvConfig.WHITELISTED_ROLE_ID
        )
    )
}