package dev.slne.surf.discord.permission

import net.dv8tion.jda.api.entities.Member
import net.dv8tion.jda.api.entities.User

private val guildPermissionConfig: Map<Long, Map<Long, Set<DiscordPermission>>> = mapOf(

    // Test Discord (Timonso)
    1372675800083730464 to mapOf(
        // Admin
        1377631246297075733 to setOf(*DiscordPermission.entries.toTypedArray()),
        1508070571764744342 to setOf(*DiscordPermission.entries.toTypedArray())
    ),
    // Arty Development Discord (Red)
    1410944184231137332 to mapOf(
        // Admin
        1432660473916035133 to setOf(*DiscordPermission.entries.toTypedArray()),
    ),
    // CastCrafter Discord
    133198459531558912 to mapOf(
        // Server Admin
        949704206888079490 to setOf(*DiscordPermission.entries.toTypedArray()),

        // Discord Moderation
        156164562499010560 to setOf(
            DiscordPermission.COMMAND_FAQ,
            DiscordPermission.WHITELIST_VIEW,
        ),

        // Management
        1350468732555755570L to setOf(
            DiscordPermission.COMMAND_FAQ,
            DiscordPermission.WHITELIST_VIEW,
        ),

        // Developer
        1242929429747994664L to setOf(
            DiscordPermission.COMMAND_FAQ,
            DiscordPermission.WHITELIST_VIEW,
        ),

        // Development Azubi (Jr. Developer)

        1515760926853300404 to setOf(
            DiscordPermission.COMMAND_FAQ,
            DiscordPermission.WHITELIST_VIEW,
        ),

        // Moderator
        1242929223593758811L to setOf(
            DiscordPermission.COMMAND_FAQ,
            DiscordPermission.WHITELIST_VIEW,
        ),

        // Supporter
        1242929497041277099L to setOf(
            DiscordPermission.COMMAND_FAQ,
            DiscordPermission.WHITELIST_VIEW,
        ),

        // Community Management
        1403107386415386736L to setOf(
            DiscordPermission.COMMAND_FAQ,
        ),

        // Builder
        1242929846481453107L to setOf(
            DiscordPermission.COMMAND_FAQ
        ),

        // Server Team
        1001166778287792158L to setOf(
            DiscordPermission.COMMAND_FAQ
        )
    )
)

fun User.hasPermission(guildId: Long, permission: DiscordPermission): Boolean {
    val guild = jda.getGuildById(guildId) ?: return false
    val member = guild.getMember(this) ?: return false

    return member.hasPermission(permission)
}

fun Member?.hasPermission(permission: DiscordPermission): Boolean {
    if (this == null) {
        return false
    }

    val guildPerms = guildPermissionConfig[guild.idLong] ?: return false
    val memberRoleIds = roles.map { it.idLong }

    return memberRoleIds.any { roleId ->
        guildPerms[roleId]?.contains(permission) == true
    }
}

fun DiscordPermission.getRolesWithPermission(guildId: Long) =
    guildPermissionConfig[guildId]?.filterValues { this in it }?.keys ?: emptySet()

