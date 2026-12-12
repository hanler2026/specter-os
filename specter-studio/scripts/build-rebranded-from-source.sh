#!/usr/bin/env bash
set -euo pipefail

# Optional Developer Script: Clone https://github.com/anomalyco/opencode (MIT),
# apply Specter Studio branding patches, and build from source with Bun.

WORKDIR="${1:-/tmp/specter-studio-src}"
echo "[Specter Studio] Shallow-cloning anomalyco/opencode into ${WORKDIR}..."
rm -rf "${WORKDIR}"
git clone --depth 1 https://github.com/anomalyco/opencode.git "${WORKDIR}"

cd "${WORKDIR}"
echo "[Specter Studio] Applying Specter Studio branding..."
for f in packages/desktop/src-tauri/tauri.conf.json packages/app/index.html; do
  if [ -f "$f" ]; then
    sed -i 's/"productName": *"OpenCode"/"productName": "Specter Studio"/g' "$f" || true
    sed -i 's/<title>OpenCode<\/title>/<title>Specter Studio<\/title>/g' "$f" || true
  fi
done

if command -v bun >/dev/null 2>&1; then
  bun install
  echo "[Specter Studio] Ready to build with: cd ${WORKDIR} && bun run build"
else
  echo "[Specter Studio] Install Bun (https://bun.sh) to compile modified source: curl -fsSL https://bun.sh/install | bash"
fi
