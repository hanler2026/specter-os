# Spectre Supabase migrations

These SQL files define the database schema and access policies used by Spectre
Cloud and Spectre Social. The credential file in the project root is private and
must never be committed.

## Existing script order

Apply the scripts in this order when creating a fresh database:

1. `001_init_spectre_cloud.sql`
2. `002_specter_crm.sql`
3. `002_spectre_social_schema.sql`
4. `003_private_profiles.sql`
5. `004_spectre_social_accounts.sql`
6. `005_spectre_social_chat_presence.sql`
7. `006_spectre_connections.sql`
8. `007_spectre_moment_engagement.sql`
9. `008_spectre_chat_realtime.sql`
10. `009_spectre_social_full_suite.sql`
11. `010_strict_username_guard.sql`
12. `011_spectre_social_pro_fixes.sql`
13. `012_spectre_admin_suite.sql`
14. `013_spectre_notifications_support_admin_updates.sql`
15. `014_spectre_security_privacy_requests.sql`
16. `015_latest_support_messages.sql`
17. `016_admin_users_email_type.sql`

Migration 016 was applied through the Management API on 16 December 2026. It casts the Admin user list email result to the declared PostgreSQL text type. The admin check and grants were verified. Refreshing Users with All selected in Admin 1.3.0 on the phone replaced the error with user rows. No stored account values changed.

Migration 015 was applied through the Management API on 16 December 2026 after comparing the live function bodies with migration 013. It keeps the latest 100 Social or 150 Admin messages per thread, in chronological order. Both previews can use the prior RPCs. On staging with 151 sequential messages, check that Social sees 52–151 and Admin sees 2–151. Check empty and short threads too. The live function bodies and grants were verified after deployment.

The two `002_` files predate a unified migration-numbering convention. Keep the
order above for a new project; do not infer order by filename alone.

## Current project status

The configured project has migrations 005–008 applied through the Supabase
Management API. Those API executions do not automatically create Supabase CLI
migration-history records. Before using `supabase db push` on that existing
project, reconcile its migration history with the schema first. Do not rerun the
scripts blindly against production data.

## Credential handling

Never commit database passwords, Management API access tokens, service-role
keys, or `.env` files. Android uses the public anon key with Row Level Security;
administrative credentials belong in a trusted deployment environment only.
