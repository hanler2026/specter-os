# Spectre Social upgrade log

This file tracks the native Android app work and the connected Supabase changes.
The Android app is one part of the wider Spectre OS project; it is not the OS
desktop shell.

## Current update

### Implemented in the app source

- Spectre usernames are normalized to lowercase and validated before signup.
- Signup, profile discovery, and chat creation use the protected account RPCs.
- Session refresh and on-device cache cover the profile, conversations,
  messages, and Moments. Passwords are not stored in the phone cache.
- Profile photos and Moments can be uploaded to their private/public storage
  buckets. Moments support text, a photo, or a photo with a caption.
- New Moments default to accepted connections, with an option to keep one
  private. Authors can allow photo downloads or sharing. The feed has likes,
  view counts, a save-to-phone action when enabled, and an OS share sheet when
  resharing is enabled.
- Search now offers Add/Accept states, and the new People screen lists incoming
  requests and accepted connections. Connected users can start a chat from
  search or the People screen. The chat creation RPC reuses an existing
  matching thread instead of making duplicates.
- Chat supports text replies, sender edits during the first 30 minutes,
  image/audio/document attachments, and saving received attachments to the
  phone's Downloads folder. A received attachment's temporary cloud copy is
  removed after the recipient saves it locally.
- Users can delete their Moments, including cleanup of an attached photo.
- The profile screen includes a control to hide or show online/last-seen status.
- The profile screen can hide Moment view receipts. When disabled, that user's
  past and future views are removed from other people's view counts. Chat shows
  a Seen marker for the latest message when the recipient allows read receipts.
- Audio attachments can play in chat. Session refresh retries once after an
  expired access token, and the header has been simplified.
- Chat presence is refreshed while a conversation is open. Message refresh is
  supplied by a private Supabase Realtime channel, with a database change
  fallback on reconnect. Typing indicators and message read cursors use that
  channel. Push alerts while the app is backgrounded remain to be implemented.

### Supabase migrations

- `../supabase/migrations/004_spectre_social_accounts.sql` creates the account
  profile trigger, secure profile search, atomic chat RPC, Moments RPC, and
  avatar/Moment storage rules.
- `../supabase/migrations/005_spectre_social_chat_presence.sql` adds activity
  visibility, 30-minute message edits, message attachment storage/download
  acknowledgement, and the conversation list RPC. Its final local revision
  also hardens the edit rule, validates explicit attachment MIME types, and
  reuses existing direct chats.
- `../supabase/migrations/006_spectre_connections.sql` adds connection
  requests, accept/decline, the connections directory, and relationship state
  in profile search. Accepted connections are the private Moments audience.
- `../supabase/migrations/007_spectre_moment_engagement.sql` adds Moment likes,
  view receipt controls, viewer/liker lists, view/like counts, and author
  download/reshare options. The local revision also clears old view receipts
  when a user hides them.
- `../supabase/migrations/008_spectre_chat_realtime.sql` enables database
  events for chats, restricts typing broadcasts to conversation members, and
  adds message read cursors that respect each user's read-receipt preference.
- `../supabase/migrations/009_spectre_social_full_suite.sql` adds Dormant
  account mode (with 1-hour reactivation), account deletion request queue
  (`account_deletion_requests` for the future Spectre Admin APK), optional phone
  number, username change RPC, chat pin (max 3), mark unread, clear/delete chat,
  block/unblock users, Ghost Mode view-once consumption, Delete for Me and
  7-day Delete for Everyone, scheduled messages, scheduled Moments, Moment
  inbox replies, and Moment comments (public/private, hide from public, like,
  delete).
- Migrations 005–009 have been applied to the configured Supabase project.
- The account and social tables are in the Supabase project. Do not put a
  Supabase management token or database password in this repository or in an
  Android build. The Android client uses only the project's public anon key.

## Product work requested

The target is a cohesive social app in the Spectre ecosystem, with a native
Android experience and a native Spectre OS desktop experience. The attached
designs are visual references; they are not product behavior specifications.

Next product areas, in order:

1. Chat reliability: delivery states, voice-note recording, and Android push
   notifications while the app is in the background.
2. Chat organization: pin up to three conversations, mark unread, clear/delete
   a conversation, and block users.
3. Profile and account settings: username/email/password changes, optional
   phone number, account deletion, privacy, themes, storage controls, and update
   checks.
4. Update delivery: publish signed app releases and install updates through a
   user-confirmed Android update flow. A GitHub release can host artifacts, but
   the app must verify signatures and Android must approve installation.

Some account operations need server-side functions and configuration that are
not present yet. In particular, account deletion cannot safely be implemented
with the public Android key, and push notifications need Firebase/FCM project
configuration. Those are explicit follow-up tasks, not working features today.

## Supabase setup

For a fresh project, follow the exact script sequence in
`../supabase/migrations/README.md`. The configured project has these changes
applied manually through the Management API; that does not create Supabase CLI
migration-history rows. Reconcile history before using `supabase db push` on
that existing project. The Android app cannot create database triggers, RPC
functions, or Storage policies using its public client key. Keep management
credentials outside Git and never paste them into app source.

The account email and password are handled by Supabase Auth. The password is
never copied into the public `profiles` table or local cache.

## Build status

Kotlin compile-only validation passed. No APK has been built, published, or
installed. Building and installing must wait until the user explicitly requests
it.
