package dev.slne.surf.discord.notifications

import dev.minn.jda.ktx.coroutines.await
import dev.slne.surf.discord.config.EnvConfig
import dev.slne.surf.discord.discordScope
import dev.slne.surf.discord.interaction.button.impl.WhitelistCreateButton
import dev.slne.surf.discord.jda
import dev.slne.surf.discord.logger
import kotlinx.coroutines.*
import kotlinx.coroutines.future.await
import net.dv8tion.jda.api.Permission
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.container.Container
import net.dv8tion.jda.api.components.section.Section
import net.dv8tion.jda.api.components.separator.Separator
import net.dv8tion.jda.api.components.textdisplay.TextDisplay
import net.dv8tion.jda.api.components.thumbnail.Thumbnail
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel
import net.dv8tion.jda.api.entities.channel.concrete.ThreadChannel
import net.dv8tion.jda.api.exceptions.ErrorResponseException
import net.dv8tion.jda.api.requests.ErrorResponse
import java.net.URI
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal fun Delivery.notificationContent(): String {
    val title = ticket?.let { "**Ticket #$it** · " }.orEmpty()
    return "<@$user> $title${notificationText(requireNotNull(kind))}"
}

internal fun notificationText(kind: String): String {
    return when (kind) {
        "form" -> "Eine neue interaktive Nachricht wartet auf dich."
        "deadline" -> "Für deine Antwort wurde eine Frist gesetzt oder geändert."
        "closed" -> "Dein Ticket wurde geschlossen."
        "rejected" -> "Dein Ticket wurde abgelehnt."
        "reopened" -> "Dein Ticket wurde wieder geöffnet."
        "newTicket" -> "Ein neues Ticket wurde erstellt."
        "staffCreated" -> "Das Serverteam hat ein Ticket mit dir eröffnet.\n\n" +
            "Das Team möchte eine Angelegenheit mit dir klären. Bitte öffne das Ticket auf " +
            "unserer Website und lies dir die Nachricht durch."
        "guestAdded" -> "Du wurdest zu diesem Ticket hinzugefügt."
        "creatorMention", "guestMention" -> "Das Team hat dich in einer Antwort erwähnt."
        "person" -> "Das Team wartet auf deine Rückmeldung."
        "role" -> "Eine deiner Rollen wird in einem Ticket angefragt."
        "requestAnswered" -> "Jemand hat auf deine Anfrage reagiert."
        "assigned" -> "Ein Spieler hat in einem deiner Tickets geantwortet."
        "test" -> "Test erfolgreich! Hier erhältst du deine Ticket-Benachrichtigungen."
        else -> error("Unknown notification kind")
    }
}

object TicketNotifications {
    private val IDLE_POLL_INTERVAL = 3.seconds

    private var worker: Job? = null

    private fun base(value: String?): String {
        val url = URI(requireNotNull(value).trimEnd('/'))
        require(url.scheme == "https" && url.host != null && url.query == null && url.fragment == null)
        return url.toString()
    }

    fun start() {
        val id = EnvConfig.TICKET_NOTIFICATION_CHANNEL ?: return
        val website = base(EnvConfig.TICKET_WEBSITE_URL)
        val panel = base(EnvConfig.TICKET_PANEL_URL)
        worker = discordScope.launch {
            var connected = false
            var misses = 0
            while (isActive) {
                try {
                    val channel = jda.getTextChannelById(id)
                    if (channel == null) {
                        connected = false
                        if (misses++ % 6 == 0) {
                            logger.warn(
                                "Ticket delivery paused: channel=$id, type=${jda.getGuildChannelById(id)?.type}, " +
                                    "bot=${jda.selfUser.id}, guilds=${jda.guilds.map { it.id }}, " +
                                    "unavailable=${jda.unavailableGuilds}, status=${jda.status}. Retrying in 10s."
                            )
                        }
                        delay(10.seconds)
                        continue
                    }
                    if (!connected) {
                        connected = true
                        misses = 0
                        logger.info("Ticket channel $id available in guild ${channel.guild.id} for bot ${jda.selfUser.id}")
                        updateInformation(channel, website)
                    }
                    val job = DiscordQueue.claim()
                    if (job == null) {
                        delay(IDLE_POLL_INTERVAL)
                    } else {
                        deliver(channel, job, if (job.staff) panel else website)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error("Ticket notification worker failed", e)
                    delay(10000.milliseconds)
                }
            }
        }
    }

    suspend fun stop() = worker?.cancelAndJoin()

    private fun updateInformation(channel: TextChannel, website: String) {
        val message = EnvConfig.TICKET_INFORMATION_MESSAGE ?: return
        val info = Container.of(
            Section.of(
                Thumbnail.fromUrl("https://castcrafter.de/favicon.png"),
                TextDisplay.of("## Ticket erstellen"),
                TextDisplay.of(
                    """
                    Du möchtest einen Spieler oder ein Problem melden oder einen Entbannungsantrag stellen? Über **Ticket erstellen** kommst du direkt zu unserer Website.

                    Bitte mach dich vorher mit den [verschiedenen Tickettypen](https://docs.castcrafter.de/support) vertraut. Allgemeine Fragen kannst du in den dafür vorgesehenen öffentlichen Kanälen stellen.

                    Wir bearbeiten dein Ticket so schnell wie möglich. Unser gesamtes Team arbeitet ehrenamtlich. Gerade unter der Woche kann die Bearbeitung deshalb etwas länger dauern.

                    Lies und beantworte Rückfragen auf der Website. Wenn du Discord verknüpft und Benachrichtigungen aktiviert hast, erinnern wir dich in deinem persönlichen Thread an persönliche Erwähnungen, offene Formulare und Fristen.
                    """.trimIndent()
                )
            ),
            Separator.createDivider(Separator.Spacing.LARGE),
            TextDisplay.of("Mit **Whitelist überprüfen** kannst du deinen Whitelist-Status einsehen."),
            Separator.createDivider(Separator.Spacing.LARGE),
            ActionRow.of(Button.link(website, "Ticket erstellen"), WhitelistCreateButton.button)
        )
        channel.editMessageComponentsById(message, info).useComponentsV2().queue(
            { logger.info("Updated ticket information message") },
            { logger.warn("Could not update ticket information message", it) }
        )
    }

    private suspend fun deliver(channel: TextChannel, job: Delivery, base: String) {
        var name: String? = null
        var membership = "unknown"
        val result = try {
            withTimeout(60_000) {
                val member = channel.guild.retrieveMemberById(job.user).useCache(false).await()
                name = member.effectiveName
                val readable = member.hasPermission(channel, Permission.VIEW_CHANNEL, Permission.MESSAGE_HISTORY)
                val writable = member.hasPermission(channel, Permission.MESSAGE_SEND_IN_THREADS)
                val admin = member.hasPermission(Permission.ADMINISTRATOR)
                val botReady = channel.guild.selfMember.hasPermission(
                    channel, Permission.VIEW_CHANNEL, Permission.MESSAGE_HISTORY, Permission.CREATE_PRIVATE_THREADS,
                    Permission.MANAGE_THREADS, Permission.MESSAGE_SEND_IN_THREADS
                )
                membership = if (botReady && readable && (!writable || admin)) "member" else "blocked"
                when {
                    job.kind == null -> "probe"
                    !botReady -> "retry"
                    membership != "member" -> "failed"
                    !DiscordQueue.authorized(job) -> "defer"
                    else -> send(channel, job, base)
                }
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            when ((e as? ErrorResponseException)?.errorResponse) {
                ErrorResponse.UNKNOWN_MEMBER, ErrorResponse.UNKNOWN_USER -> {
                    membership = "absent"
                    "failed"
                }
                ErrorResponse.UNKNOWN_CHANNEL -> {
                    DiscordQueue.thread(job, null)
                    "retry"
                }
                else -> {
                    logger.warn("Discord notification failed for job ${job.ids.firstOrNull()}", e)
                    "retry"
                }
            }
        }
        DiscordQueue.finish(job, membership, name, result)
    }

    private suspend fun send(channel: TextChannel, job: Delivery, base: String): String {
        val thread = resolve(channel, job)
        thread.addThreadMemberById(job.user).await()
        if (!DiscordQueue.authorized(job)) return "defer"
        val action = thread.sendMessage(job.notificationContent())
            .setAllowedMentions(emptySet())
            .mentionUsers(job.user)
            .setNonce("surf-ticket-${job.ids.first()}")
        job.ticket?.let { action.setComponents(ActionRow.of(Button.link("$base/tickets/$it", "Ticket öffnen"))) }
        action.await()
        return "sent"
    }

    private suspend fun resolve(channel: TextChannel, job: Delivery): ThreadChannel {
        val name = "CastCrafter Ticketbenachrichtigungen · ${job.user}"
        var thread = channel.threadChannels.firstOrNull {
            it.id == job.thread
        }
        if (thread == null && job.thread != null) {
            channel.retrieveArchivedPrivateJoinedThreadChannels().forEachAsync {
                if (it.id == job.thread) thread = it
                thread == null
            }.await()
        }
        val found = thread ?: channel.createThreadChannel(name, true).setInvitable(false).await()
        check(!found.isPublic && found.parentChannel.id == channel.id && found.ownerIdLong == jda.selfUser.idLong)
        if (found.id != job.thread) DiscordQueue.thread(job, found.id)
        if (found.isArchived) {
            found.manager.setArchived(false).await()
            while (channel.guild.getThreadChannelById(found.id)?.isArchived != false) delay(100)
        }
        val active = channel.guild.getThreadChannelById(found.id) ?: found
        if (active.name != name) active.manager.setName(name).await()
        if (active.isInvitable) active.manager.setInvitable(false).await()
        check(active.retrieveThreadMembers().takeUntilAsync { false }.await().all {
            it.idLong == jda.selfUser.idLong || it.id == job.user
        }) { "Unexpected private thread member" }
        return active
    }
}
