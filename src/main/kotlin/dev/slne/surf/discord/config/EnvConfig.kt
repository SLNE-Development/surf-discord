package dev.slne.surf.discord.config

import dev.slne.surf.api.core.environment.env

object EnvConfig {
    val BOT_TOKEN by env.required(sensitive = true)
    val TICKET_NOTIFICATION_CHANNEL by env.optionalLong()
    val TICKET_WEBSITE_URL by env.optional()
    val TICKET_PANEL_URL by env.optional()
    val TICKET_INFORMATION_MESSAGE by env.optionalLong()

    val LUCKPERMS_URL by env.optional()
    val LUCKPERMS_TOKEN by env.optional(sensitive = true)

    val PREMIUM_ROLE_ID by env.long()
    val WHITELISTED_ROLE_ID by env.long()
}