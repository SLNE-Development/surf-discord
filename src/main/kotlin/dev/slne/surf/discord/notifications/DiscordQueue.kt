package dev.slne.surf.discord.notifications

import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.core.*
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.select
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.selectAll
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.update
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toList

// Web-owned tables. Epoch milliseconds are shared with the panel authorization worker.
private object Recipients : Table("surf-ticket-system.discord_recipients") {
    val discordId = text("discord_id")
    val threadId = text("thread_id").nullable()
    val name = text("member_name").nullable()
    val membership = text("membership").nullable()
    val checked = long("checked_at").nullable()
    val probe = bool("probe")
    val lease = long("lease")
}

private object Jobs : Table("surf-ticket-system.discord_outbox") {
    val id = integer("id")
    val userId = text("user_id")
    val discordId = text("discord_id")
    val ticket = integer("ticket_id").nullable()
    val kind = text("kind")
    val staff = bool("staff")
    val state = text("state")
    val due = long("due")
    val authorized = long("authorized_until")
    val attempts = integer("attempts")
}

private object Accounts : Table("public.account") {
    val userId = text("userId")
    val provider = text("provider")
    val discordId = text("providerAccountId")
}

internal data class Delivery(
    val user: String,
    val thread: String?,
    val lease: Long,
    val ids: List<Int>,
    val ticket: Int?,
    val kind: String?,
    val staff: Boolean,
    val attempts: Int
)

internal object DiscordQueue {
    private val linked = Jobs.join(Accounts, JoinType.INNER, Jobs.userId, Accounts.userId) {
        (Accounts.provider eq "discord") and (Accounts.discordId eq Jobs.discordId)
    }

    private fun ready(now: Long) = (Jobs.state eq "pending") and
            (Jobs.due lessEq now) and (Jobs.authorized greater now)

    /** Serializes thread creation and sends across replicas without holding a transaction during Discord I/O. */
    suspend fun claim(): Delivery? = suspendTransaction {
        val now = System.currentTimeMillis()
        val lease = now + 90_000
        val row = linked.join(
            otherTable = Recipients,
            joinType = JoinType.INNER,
            onColumn = Jobs.discordId,
            otherColumn = Recipients.discordId
        )
            .selectAll()
            .where { ready(now) and (Recipients.lease less now) }
            .orderBy(Jobs.due to SortOrder.ASC, Jobs.id to SortOrder.ASC)
            .limit(1)
            .firstOrNull()
            ?: Recipients.selectAll()
                .where { Recipients.probe and (Recipients.lease less now) }
                .limit(1)
                .firstOrNull() ?: return@suspendTransaction null

        val user = row[Recipients.discordId]
        val claimed = Recipients.update({ (Recipients.discordId eq user) and (Recipients.lease less now) }) {
            it[Recipients.lease] = lease
        }
        if (claimed == 0) return@suspendTransaction null
        val kind = row.getOrNull(Jobs.kind)
        val ticket = row.getOrNull(Jobs.ticket)
        val ids = if (ticket != null && kind in listOf("reply", "assigned")) {
            linked.select(Jobs.id).where {
                ready(now) and (Jobs.discordId eq user) and (Jobs.ticket eq ticket) and
                        (Jobs.kind eq requireNotNull(kind)) and (Jobs.attempts eq row[Jobs.attempts])
            }.orderBy(Jobs.id).toList().map { it[Jobs.id] }
        } else listOfNotNull(row.getOrNull(Jobs.id))
        Delivery(user, row[Recipients.threadId], lease, ids, ticket, kind,
            row.getOrNull(Jobs.staff) ?: false, row.getOrNull(Jobs.attempts) ?: 0)
    }

    private fun owned(job: Delivery) = (Recipients.discordId eq job.user) and (Recipients.lease eq job.lease)

    suspend fun authorized(job: Delivery) = suspendTransaction {
        val now = System.currentTimeMillis()
        job.lease > now && job.ids.isNotEmpty() && linked.select(Jobs.id)
            .where { ready(now) and (Jobs.id inList job.ids) }.count() == job.ids.size.toLong()
    }

    suspend fun thread(job: Delivery, id: String?) = suspendTransaction {
        check(Recipients.update({ owned(job) }) { it[threadId] = id } == 1)
    }

    suspend fun finish(job: Delivery, membership: String, memberName: String?, result: String) = suspendTransaction {
        val now = System.currentTimeMillis()
        val updated = Recipients.update({ owned(job) }) {
            it[lease] = 0L
            it[probe] = false
            it[checked] = now
            it[name] = memberName
            it[Recipients.membership] = membership
        }
        if (updated == 1 && job.ids.isNotEmpty() && result != "defer") {
            Jobs.update({ Jobs.id inList job.ids }) {
                if (result == "retry" && job.attempts < 6) {
                    it[attempts] = job.attempts + 1
                    it[due] = now + (10_000L shl job.attempts)
                    it[authorized] = 0L
                } else {
                    it[state] = if (result == "retry") "failed" else result
                }
            }
        }
    }
}
