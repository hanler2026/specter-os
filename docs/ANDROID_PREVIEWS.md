# Spectre Android previews · 16 December 2026

The current checkout points to `hanler2026/specter-os`. The two Android projects build independently. Their existing main-branch workflows can publish releases. Preview APKs stay local. GitHub builds the production APKs separately from the same source using the permanent release key.

| App | Preview package | Focus |
| --- | --- | --- |
| Social 1.7.0 | `com.spectreos.social.preview` | Inbox filters, text drafts, support, People and Moments |
| Admin 1.3.0 | `com.spectreos.admin.preview` | Review queues, support triage, action confirmations and sync status |

Debug builds have their own launcher labels, application IDs and app-local state. They use the existing cloud configuration. **Actions on live accounts affect real data.** Keep the Admin preview private. Use dedicated test accounts and a staging backend for moderation, broadcasts, deletions and recovery tests. Use the original production app for in-app updates. The Preview app uses a separate package ID.

## Build and test

Use JDK 17, Gradle 8.9, Android SDK 35 and build tools 36.0.0. From the repository root run

```sh
gradle -p spectre-social testDebugUnitTest assembleDebug
gradle -p spectre-admin testDebugUnitTest assembleDebug
python tests/test_support_history.py
```

Each app writes `app/build/outputs/apk/debug/app-debug.apk`. Migration [015](../supabase/migrations/015_latest_support_messages.sql) is a separate database change. The Python test runs the SELECT statements on SQLite fixtures. Verify the complete RPCs on staging with PostgreSQL before deployment. Follow the [migration notes](../supabase/migrations/README.md) for existing databases.

## Device acceptance checklist

- Install alongside the current apps. Check preview names, separate sign-in and the absence of any request to uninstall the releases.
- In Social, test small screens, large text, both themes, system Back and the keyboard. Search connections by handle. Switch between Recent, My Moments and Hidden.
- Type in two chats, leave and reopen them. Check the Drafts filter and reply context. A failed text send should leave the draft intact. Check the thread before retrying a timeout. Drafts live in the running Social session and clear on sign-out or process exit. They do not cover media attachments.
- Try opening a locked conversation from Chats and People. Confirm the PIN prompt, hidden previews and exclusion of its message text from search. Try clearing a chat and cancel.
- Scroll up in a busy chat and check the Latest messages control. Test a normal reply, edit and scheduled message.
- Send a support request from Social on staging. Refresh Admin, open Needs reply and search by handle. Switch between two threads, check the drafts and reply. Refresh Social and verify receipt. The support queue covers the latest 100 threads returned by the existing service.
- On staging, check the report, email review and deletion queues with appropriate roles. Verify cancellation of moderation actions and the broadcast preview. Simulate failed network calls and confirm the interface reports failures without claiming success.
