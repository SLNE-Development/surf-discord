package dev.slne.surf.discord.command

import dev.slne.surf.discord.DiscordBot.jda
import dev.slne.surf.discord.command.requests.RequestFullRollbackCommand
import dev.slne.surf.discord.command.requests.RequestRadiusRollbackCommand
import dev.slne.surf.discord.command.requests.RequestRefundCommand
import dev.slne.surf.discord.command.requests.RequestTimedRollbackCommand
import dev.slne.surf.discord.contextmenu.ContextCommandRegistrar
import dev.slne.surf.discord.discordScope
import dev.slne.surf.discord.faq.command.FaqCommand
import dev.slne.surf.discord.logger
import dev.slne.surf.discord.whitelist.ViewWhitelistCommand
import kotlinx.coroutines.launch
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.hooks.ListenerAdapter
import net.dv8tion.jda.api.interactions.commands.build.Commands

object CommandRegistrar {
    private val discordCommands = listOf(
        FaqCommand, ViewWhitelistCommand,
        RequestFullRollbackCommand, RequestTimedRollbackCommand,
        RequestRadiusRollbackCommand, RequestRefundCommand
    )
    private val commandNames = discordCommands.map {
        it.javaClass.getAnnotation(DiscordCommand::class.java) to it
    }.associateBy { it.first.name }

    fun init() {
        registerAllCommands()

        jda.addEventListener(object : ListenerAdapter() {
            override fun onSlashCommandInteraction(event: SlashCommandInteractionEvent) {
                commandNames[event.name]?.let { (_, command) ->
                    discordScope.launch { command.execute(event) }
                    logger.info("${event.user.name} executed discord command '${event.commandString}'")
                }
            }

            override fun onCommandAutoCompleteInteraction(event: CommandAutoCompleteInteractionEvent) {
                commandNames[event.name]?.let { (_, command) ->
                    discordScope.launch { command.autocomplete(event) }
                }
            }
        })
    }

    fun registerAllCommands() {
        val commands = commandNames.values.map { (annotation, _) ->
            Commands.slash(annotation.name, annotation.description)
                .addOptions(annotation.options.map { it.toOptionData() })
        } + ContextCommandRegistrar.commandData()

        jda.guilds.forEach { guild ->
            guild.updateCommands().addCommands(commands).queue()

            logger.info("Successfully registered ${commands.size} commands for guild '${guild.name}'")
        }

        if (commandNames.isEmpty()) {
            logger.warn("No Discord commands were found to register.")
        } else {
            logger.info("Registered ${commandNames.size} Discord commands.")
        }
    }

    fun unregisterAllCommands() {
        jda.guilds.forEach { guild ->
            guild.updateCommands().queue()
        }

        logger.info("Unregistered all Discord commands.")
    }
}
