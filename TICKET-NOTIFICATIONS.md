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

## Notification preferences

Every user controls Discord notifications with switches in `discord_preferences`. The
switches sit in the user menu of each app. A user without a row gets the defaults.

Team members, in the panel:

| Switch | Notification | Default |
| --- | --- | --- |
| New tickets | A new ticket of a type the member handles | off |
| Requests for me | A request that waits for the member, created manually or by an @user mention | on |
| Requests for my roles | A request on a role the member holds directly, created manually or by an @role mention | off |
| Replies to my requests | Someone the member asked replies, writes a note or marks the request as done, once per request | on |
| Player replies in my tickets | A player writes in a ticket the member is assigned to or collaborates on | off |

Players, in the ticket app. All three switches default to on.

| Switch | Notification |
| --- | --- |
| New tickets and mentions | Ticket opened by the team, added to a ticket, mentioned by the team |
| Forms and deadlines | Interactive message, deadline set or changed |
| Status changes | Ticket closed, rejected or reopened |

Plain team replies and internal notes never reach Discord. A reply or note that answers a request only pings the
member who made the request, without its text.

The panel fans a role request out into one job per team member who holds the role
directly and has the switch on. Each member gets their own message in their own private
thread. Each message mentions only its recipient and never a Discord role. The message
names no role, ticket text or player data. Team jobs link to the panel, player jobs to
the website.

A bot that does not claim `role` and `assigned` leaves those jobs pending until they
expire. Deploy the bot before the panel and ticket-system versions that write them.

## Release order

1. Run `packages/database/scripts/sql/2026-12-20-discord-preference-split.sql` from
   surf-web. It splits the `player` switch into the three player switches and keeps
   `player` for the running apps.
2. Deploy the bot.
3. Deploy the panel and the ticket app.
4. Run `2026-12-20-discord-preference-split-cleanup.sql` once no process reads the old
   `player` column. `2026-12-20-discord-preference-split.rollback.sql` undoes the split.

For `requestAnswered`, run `2026-12-26-discord-request-answered.sql`, then deploy the bot, then the panel, the ticket
app and the gdpr-worker.

## Verification

- Use two non-admin accounts. Check that the player only sees their own private
  thread and cannot post or invite anyone. Test an archived and a deleted thread.
- Open the user menu in each app. A manual test is limited to one per minute.
  Player switches default on. Team members opt in to new tickets, requests for their
  roles and player replies in their tickets. Requests for the member default on.
- Verify that an unlinked player sees the account link, a non-member sees the
  invite, and the panel shows membership, preferences and last delivery.
- Send two quick replies, an interactive message and a deadline. Verify the
  deep link, no notification for internal notes, and no player alert after opt-out.
  Test a withdrawn request before dispatch and a role with two different preferences.
  Check that a role request creates one message per member with the switch on, each in
  the member's own thread, and that a player reply creates one message for an assigned
  member with the switch on.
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
