# Ticket notifications

The website owns ticket state and the three Discord tables in `surf-ticket-system`.
Ticket writes enqueue notifications in the same PostgreSQL transaction. There is no
historical scan. The panel authorizes pending jobs independently of browser push and
VAPID. The bot reads only authorized jobs and checks the current Discord account link.
No ticket text, attachments, internal notes or player data are copied into Discord.

## Rollout

1. Review the Drizzle diff in surf-web. Apply the three new tables
   `discord_preferences`, `discord_recipients` and `discord_outbox` with their
   indexes and foreign keys before deploying either web app. Use the existing
   `pnpm --filter @slne/database db:push` workflow on the intended database.
   Do not accept unrelated schema changes. The bot needs schema usage, SELECT on
   `public.account` and SELECT/UPDATE on recipients and outbox.
2. Run the panel as a persistent Node process and deploy the ticket app against
   the same database. All processes need synchronized clocks.
3. Use a dedicated guild text channel. Allow everyone View Channel and Read
   Message History. Deny Send Messages, Send Messages in Threads, Create Threads,
   Manage Threads and Add Reactions to ordinary roles. Check role overrides for
   staff as well. Allow the bot View Channel, Read Message History, Send Messages,
   Create Private Threads, Send Messages in Threads and Manage Threads. Enable the
   Guild Members intent. Administrators bypass channel restrictions and moderators
   with Manage Threads can see private threads. See the
   [Discord thread permissions](https://docs.discord.com/developers/topics/threads#permissions).
4. Set `TICKET_NOTIFICATION_CHANNEL` to the text channel ID. Set
   `TICKET_WEBSITE_URL` and `TICKET_PANEL_URL` to the HTTPS app roots, without
   `/tickets`. Both apps use `/tickets/{id}`. Set `TICKET_INFORMATION_MESSAGE`
   to the ID of the old bot-owned Components V2 ticket post in that channel to
   replace it with a website link and whitelist check. Without this optional ID
   the bot leaves existing posts alone. Without the channel ID the worker is off.
   Retire `TICKET_CHANNEL` and `TICKET_LOG_CHANNEL`.
5. Restart the bot. Guild command registration replaces the old ticket commands.
   Existing Discord history and legacy database tables are left intact.

## Team-created tickets

The panel lets staff open a ticket for one or several players. Each player of such a
ticket gets one `staffCreated` job, subject to the same link, membership and preference
checks as every other player notification. The message names only the ticket number and
links to the player website. It carries no subject, message text, staff name or other
recipient. Staff who opted in to new tickets get the usual `newTicket` job, except the
team member who opened the ticket.

A bot that does not know a kind retries the job and then marks it failed. Deploy the bot
before the panel version that writes `staffCreated`.

## Verification

- Use two non-admin accounts. Check that the player only sees their own private
  thread and cannot post or invite anyone. Test an archived and a deleted thread.
- Open the user menu in each app. A manual test is limited to one per minute.
  Player notifications default on. Staff opt in to new tickets and assigned replies.
  Direct and role requests are independently enabled by default.
- Verify that an unlinked player sees the account link, a non-member sees the
  invite, and the panel shows membership, preferences and last delivery.
- Send two quick replies, an interactive message and a deadline. Verify the
  deep link, no notification for internal notes, and no player alert after opt-out.
  Test a withdrawn request before dispatch and a role with two different preferences.
- Check `discord_outbox.state` for pending, sent and failed deliveries. Sent means
  Discord accepted the message. It does not confirm that anyone read it.
  The panel renews authorization for 30 seconds. The bot leases a recipient for
  up to 90 seconds and retries transient failures six times with exponential
  delays. Discord nonces limit duplicates on short retries. A crash after sending
  and before recording success can still cause a duplicate. Rows expire after
  seven days, including undelivered jobs. Unlinked recipient mappings are pruned
  hourly without deleting Discord history.

## Local integration test

Use an empty disposable PostgreSQL database named `discord_queue_test` on
`127.0.0.1`, with user `postgres`. Set `DATABASE_URL` only for the test process.
From surf-web run `pnpm --filter @slne/database exec tsx scripts/test-ticket-discord.ts`.
From `apps/panel` run
`node --conditions=react-server --import ../../packages/database/node_modules/tsx/dist/loader.mjs scripts/test-ticket-discord.ts`
against that same fixture to check ticket permissions, team membership, message
retraction and request resolution. Then set `DISCORD_TEST_POSTGRES_PORT` and `DISCORD_TEST_POSTGRES_PASSWORD` in the
bot checkout and run `./gradlew test --rerun-tasks`. The JVM test consumes the
web fixture. No test sends a Discord message.
