package dev.slne.surf.discord.notifications

import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class DiscordQueueTest {
    @Test
    fun everyDeliveryMentionsTheRecipientOnce() {
        val kinds = listOf(
            "form", "deadline", "closed", "rejected", "reopened", "newTicket", "staffCreated",
            "creatorMention", "guestAdded", "guestMention", "person", "role", "requestAnswered", "assigned", "test"
        )
        for (kind in kinds) {
            val ticket = if (kind == "test") null else 42
            val job = Delivery("123", null, 0L, listOf(1), ticket, kind, false, 0)
            val content = job.notificationContent()
            assertTrue(content.startsWith("<@123> "), kind)
            assertEquals(1, content.count { it == '@' }, kind)
        }
    }

    @Test
    fun staffCreatedTicketsOnlyCarryTheTicketNumber() {
        val job = Delivery("123", null, 0L, listOf(1), 42, "staffCreated", false, 0)

        assertEquals(
            "<@123> **Ticket #42** · Das Serverteam hat ein Ticket mit dir eröffnet.\n\n" +
                "Das Team möchte eine Angelegenheit mit dir klären. Bitte öffne das Ticket auf " +
                "unserer Website und lies dir die Nachricht durch.",
            job.notificationContent(),
        )
    }

    @Test
    fun roleAndAssignedRenderTheirExactTexts() {
        val role = Delivery(
            user = "123",
            thread = null,
            lease = 0L,
            ids = listOf(1),
            ticket = 42,
            kind = "role",
            staff = true,
            attempts = 0,
        )
        val assigned = Delivery(
            user = "123",
            thread = null,
            lease = 0L,
            ids = listOf(2),
            ticket = 42,
            kind = "assigned",
            staff = true,
            attempts = 0,
        )

        assertEquals(
            "<@123> **Ticket #42** · Eine deiner Rollen wird in einem Ticket angefragt.",
            role.notificationContent(),
        )
        assertEquals(
            "<@123> **Ticket #42** · Ein Spieler hat in einem deiner Tickets geantwortet.",
            assigned.notificationContent(),
        )
    }

    @Test
    fun excludedEventsCannotBeRendered() {
        for (kind in listOf("reply", "internal_note")) {
            assertFailsWith<IllegalStateException> { notificationText(kind) }
        }
    }

    /** Uses the isolated fixture created by surf-web/packages/database/scripts/test-ticket-discord.ts. */
    @Test
    fun deliveryLeaseAndRetry() {
        val port = System.getenv("DISCORD_TEST_POSTGRES_PORT")?.toInt() ?: return
        R2dbcDatabase.connect(
            url = "r2dbc:postgresql://127.0.0.1:$port/discord_queue_test",
            user = "postgres",
            password = System.getenv("DISCORD_TEST_POSTGRES_PASSWORD")
        )
        runBlocking {
            suspendTransaction {
                exec("""UPDATE "surf-ticket-system".discord_recipients SET probe=false, lease=0""")
                exec("""UPDATE "surf-ticket-system".discord_outbox SET authorized_until=0""")
                exec("""UPDATE "surf-ticket-system".discord_outbox SET state='pending', due=0, attempts=0,
                    authorized_until=${System.currentTimeMillis() + 30000} WHERE kind='test'""")
            }
            val first = assertNotNull(DiscordQueue.claim())
            assertEquals("111", first.user)
            assertTrue(DiscordQueue.authorized(first))
            assertNull(DiscordQueue.claim())
            DiscordQueue.thread(first, "1234")
            DiscordQueue.finish(first, "member", "Test", "retry")
            assertFalse(DiscordQueue.authorized(first))
            assertNull(DiscordQueue.claim())
            suspendTransaction {
                exec("""UPDATE "surf-ticket-system".discord_outbox SET due=0,
                    authorized_until=${System.currentTimeMillis() + 30000} WHERE kind='test'""")
            }
            val second = assertNotNull(DiscordQueue.claim())
            assertEquals("1234", second.thread)
            assertEquals(1, second.attempts)
            DiscordQueue.finish(second, "member", "Test", "sent")
            assertNull(DiscordQueue.claim())
            suspendTransaction {
                exec("""UPDATE "surf-ticket-system".discord_recipients SET probe=true WHERE discord_id='111'""")
            }
            val probe = assertNotNull(DiscordQueue.claim())
            assertNull(probe.kind)
            assertTrue(probe.ids.isEmpty())
            DiscordQueue.finish(probe, "absent", null, "probe")
            assertNull(DiscordQueue.claim())
            suspendTransaction {
                exec("""INSERT INTO "surf-ticket-system".discord_outbox
                    (user_id,discord_id,ticket_id,kind,staff,due,created,authorized_until)
                    SELECT 'player','111',1,'reply',false,0,0,${System.currentTimeMillis() + 30000}
                    FROM generate_series(1,2)""")
            }
            assertNull(DiscordQueue.claim())
        }
    }
}
