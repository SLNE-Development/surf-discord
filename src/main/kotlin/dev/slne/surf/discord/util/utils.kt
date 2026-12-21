package dev.slne.surf.discord.util

import dev.minn.jda.ktx.coroutines.await
import it.unimi.dsi.fastutil.objects.ObjectArrayList
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet
import net.dv8tion.jda.api.entities.Guild
import net.dv8tion.jda.api.entities.Member
import net.dv8tion.jda.api.interactions.InteractionHook
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

val random = Random

fun Long.relativeDiscordTimeStamp() = "<t:${this.div(1000)}:R>"
fun Long.absoluteDiscordTimeStamp() = "<t:${this.div(1000)}:F>"

fun String.escapeCodeBlock() = replace("`", "`" + Char(0x200B))

fun InteractionHook.replyError() = this.editOriginal("Ein Fehler ist aufgetreten.").queue()

/**
 * Returns the member of this guild with the Discord id [userId].
 *
 * A guild whose member cache is complete answers from that cache alone. Otherwise the member is
 * retrieved from Discord.
 *
 * @return `null` if the user is not a member or the retrieval failed
 */
suspend fun Guild.findMember(userId: Long): Member? {
    if (isLoaded) return getMemberById(userId)

    return try {
        retrieveMemberById(userId).await()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

fun <T> mutableObjectListOf(vararg elements: T) = ObjectArrayList<T>(elements)
fun <T> mutableObjectListOf() = ObjectArrayList<T>()
fun <T> mutableObjectSetOf(vararg elements: T) = ObjectOpenHashSet(elements)
fun <T> mutableObjectSetOf() = ObjectOpenHashSet<T>()

val String.formattedEnumEntryName
    get() = this.split("_").joinToString(" ") { word ->
        word.lowercase().replaceFirstChar { it.uppercase() }
    }
