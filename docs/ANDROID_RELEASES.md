# Updating Spectre on installed phones

Social and Admin have separate release channels. The source repository is [hanler2026/specter-os](https://github.com/hanler2026/specter-os). Pushing the matching paths to `main` publishes updates, so confirm release scope first. The desktop OS remains paused. A change under `supabase/` also triggers the developer ISO workflow.

| Release | Production package | Phone checks |
| --- | --- | --- |
| [Social workflow](../.github/workflows/build-spectre-social.yml) | `com.spectreos.social` | GitHub latest release, semantic tag and Social APK |
| [Admin workflow](../.github/workflows/build-spectre-admin.yml) | `com.spectreos.admin` | Supabase `spectre_admin_latest_release` RPC, highest version code and signed download from the private `spectre-admin-releases` bucket |

## Before pushing

1. Confirm the remote and compare local HEAD with `origin/main`. Check the last released APKs and increase both version name and integer version code for each changed app. Keep the original production package IDs. The [debug previews](ANDROID_PREVIEWS.md) use separate IDs and cannot update production installations.
2. Run each changed project's `testDebugUnitTest assembleDebug`. Review database changes and test locally. For support history, run `python tests/test_support_history.py`.
3. Match the configured project with the intended Supabase environment. Check the live function definitions and grants against the expected prior schema. Follow the [migration notes](../supabase/migrations/README.md). Apply only the reviewed pending migration in a transaction, then verify its effect and compatibility with existing clients. Never replay all migrations on this project. Management API changes can exist without CLI history rows.
4. Stage only the intended files. Inspect the staged diff for unrelated changes, credentials, build output and private data. Keep the signing backup, database details and tokens out of Git and logs.

## Publish and verify

1. Push the reviewed commit to `main`. Watch both Android runs for that exact commit. Each uses the same permanent signing secrets, runs tests, builds the release APK and verifies the production package and certificate before publishing.
2. Compare the SHA-256 certificate digest with the last working Social and Admin releases using `apksigner verify --print-certs`. The workflows pin the common certificate observed on Social 1.6.0 and Admin 1.2.0. Stop on a mismatch. Do not replace the keystore, change the pin to bypass a mismatch, or tell users to uninstall.
3. For Social, check [the same latest-release endpoint used by phones](https://api.github.com/repos/hanler2026/specter-os/releases/latest). Confirm tag, asset name and digest. Download the asset and verify its certificate, package, version and code with `apksigner` and `aapt dump badging`.
4. For Admin, verify the highest-code row in `admin_app_releases` and fetch its actual object through authorized private storage access. Check the same APK metadata and certificate. Never publish Admin as a public release or public artifact.
5. Record the commit, workflow links, versions, applied SQL and any untested steps. On a phone with the prior production versions, use Social Settings → Check for updates and the Admin update icon. Confirm Android offers an update and existing data remains after installation.

## 16 December 2026 release record

Commit [d193372](https://github.com/hanler2026/specter-os/commit/d1933728697cb6551b9eefcfef868186139f6c0f) shipped after applying migration 015. Both workflows passed. The published APKs were downloaded from their respective channels and matched the package IDs and shared signing certificate of the previous builds.

- [Social 1.7.0](https://github.com/hanler2026/specter-os/actions/runs/49881611207) advanced version code 9 to 10. The latest release returned v1.7.0.
- [Admin 1.3.0](https://github.com/hanler2026/specter-os/actions/runs/49881611050) advanced version code 3 to 4. The private storage object matched the latest database row.

On-device installation, signed-in support chat and full UI acceptance remain unverified.
