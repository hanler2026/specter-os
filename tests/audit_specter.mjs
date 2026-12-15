import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
let issues = 0;

function warn(message) {
  issues += 1;
  console.error(`[ISSUE] ${message}`);
}

function checkDomIds(htmlRel, jsRel) {
  const html = fs.readFileSync(path.join(root, htmlRel), "utf8");
  const js = fs.readFileSync(path.join(root, jsRel), "utf8");
  const idsInHtml = new Set([...html.matchAll(/id=["']([^"']+)["']/g)].map((match) => match[1]));
  const idsInJs = new Set([...js.matchAll(/getElementById\(["']([^"']+)["']\)/g)].map((match) => match[1]));
  const missing = [...idsInJs].filter((id) => !idsInHtml.has(id));
  if (missing.length) warn(`DOM ID mismatch (${jsRel} -> ${htmlRel}): ${missing.join(", ")}`);
  else console.log(`[OK] DOM IDs (${jsRel} -> ${htmlRel}): ${idsInJs.size}`);
}

function read(rel) {
  return fs.readFileSync(path.join(root, rel), "utf8");
}

function check(condition, message) {
  if (!condition) warn(message);
  else console.log(`[OK] ${message}`);
}

checkDomIds("specter-ui/web/index.html", "specter-ui/web/app.js");
checkDomIds("specter-mobile/index.html", "specter-mobile/mobile.js");

for (const file of ["index.html", "mobile.js", "manifest.json"]) {
  const source = read(`specter-mobile/${file}`);
  const android = read(`specter-mobile/android/app/src/main/assets/${file}`);
  check(source === android, `Android asset matches source: ${file}`);
}

const mobileJs = read("specter-mobile/mobile.js");
const mobileHtml = read("specter-mobile/index.html");
const mobileManifest = read("specter-mobile/android/app/src/main/AndroidManifest.xml");
const mobileActivity = read("specter-mobile/android/app/src/main/java/com/spectreos/mobile/MainActivity.kt");
check(!/\bfetch\s*\(/.test(mobileJs), "Mobile prototype does not send remote requests");
check(mobileHtml.includes("Remote control is not connected in this build"), "Mobile UI labels remote control as unavailable");
check(mobileManifest.includes('android:allowBackup="false"') && !mobileManifest.includes("usesCleartextTraffic"), "Mobile app disables backup and cleartext traffic");
check(mobileActivity.includes("request.deny()") && !mobileActivity.includes("request.grant("), "Mobile WebView denies embedded web permissions");

const packageList = read("os/config/package-lists/specter.list.chroot");
const configureHook = read("os/config/hooks/live/0120-configure-specter.hook.chroot");
const buildScript = read("os/build.sh");
const containerBuild = read("scripts/build-container.sh");
const wslBuild = read("scripts/build-wsl.sh");
const lightdmConfig = read("os/config/includes.chroot/etc/lightdm/lightdm.conf.d/60-specter.conf");
const greeterConfig = read("os/config/includes.chroot/etc/lightdm/lightdm-gtk-greeter.conf.d/60-specter.conf");
const sessionDesktop = read("os/config/includes.chroot/usr/share/wayland-sessions/specter.desktop");
const sessionLauncher = read("os/config/includes.chroot/usr/local/bin/specter-session");
const accountUi = [
  "specter-ui/native/welcome.py",
  "specter-ui/native/hub.py",
  "specter-ui/web/index.html",
  "specter-ui/web/app.js",
  "specter-ui/web/setup.html",
  "specter-ui/web/crm.html",
  "specter-ui/web/crm.js",
].map(read).join("\n");
check(!/^calamares/m.test(packageList), "Unvalidated installer is not in the live image");
check(!/^kde-plasma-desktop$|^kwin-wayland$/m.test(packageList) && !sessionLauncher.includes("startplasma-wayland"), "KDE Plasma is not installed or launched by the Specter session");
check(/^labwc$/m.test(packageList) && /^gir1\.2-gtklayershell-0\.1$/m.test(packageList), "Wayland compositor and native layer-shell dependencies are installed");
check(!fs.existsSync(path.join(root, "os/config/includes.chroot/etc/polkit-1/rules.d/50-specter-privileges.rules")), "Image does not ship a broad custom PolicyKit allow rule");
check(!fs.existsSync(path.join(root, "os/config/includes.chroot/etc/dconf/db/specter.d/99-specter-liquid-glass")), "Image does not ship inactive GNOME Shell settings");
check(!fs.existsSync(path.join(root, "os/config/includes.chroot/usr/share/applications/specter-control-center.desktop")), "Image does not advertise the Chromium prototype as a native control center");
check(!fs.existsSync(path.join(root, "os/config/includes.chroot/etc/calamares/branding/specter/branding.desc")), "Image does not ship stale installer branding");
const wineHook = read("os/config/hooks/live/0090-enable-wine32.hook.chroot");
check(!/(^|\s)libgnutls30(?::i386)?(\s|$)/m.test(wineHook) && packageList.includes("bluez-firmware"), "Image uses Trixie-compatible Wine32 setup and declares Bluetooth firmware");
check(!configureHook.includes("specter-session-init") && !configureHook.includes("native/crm.py"), "Image hook has no deleted app references");
check(configureHook.includes('sed -i "s|^${key}=.*|${key}=\\"${value}\\"|"'), "OS release branding preserves spaces inside quoted values");
check(configureHook.includes("specter-ai-gateway.service"), "Image hook enables the local gateway unit");
check(buildScript.includes('if [ "${SUITE}" != "trixie" ]'), "ISO build is limited to the configured Debian suite");
check(buildScript.includes("username=specter") && buildScript.includes("noautologin"), "Live image explicitly requests local interactive login for the temporary user");
check(buildScript.includes('cd "${DIST_DIR}" && sha256sum "${ISO_NAME}"') && containerBuild.includes("--exclude=dist") && wslBuild.includes("--exclude=dist"), "Build helpers create verifiable checksums and omit stale output artifacts");
check(fs.existsSync(path.join(root, "os/config/includes.chroot/etc/systemd/user/specter-ai-gateway.service")), "Gateway user service exists");
check(lightdmConfig.includes("user-session=specter") && lightdmConfig.includes("autologin-user=") && !lightdmConfig.includes("autologin-user=specter") && lightdmConfig.includes("greeter-session=lightdm-gtk-greeter"), "LightDM shows the local device login and selects the Specter session");
check(accountUi.includes("Create Specter Account") && !/supabase|specter id|spectre id/i.test(accountUi), "Account and CRM screens use Specter branding without provider names");
check(sessionDesktop.includes("Exec=/usr/local/bin/specter-session") && sessionDesktop.includes("TryExec=/usr/bin/labwc") && sessionLauncher.includes("labwc --session /usr/local/bin/specter-shell"), "LightDM launches Labwc with the Specter shell as its session client");
for (const file of ["shell.py", "launcher.py", "files.py", "settings.py"]) {
  check(fs.existsSync(path.join(root, "specter-ui/native", file)), `Native Specter component exists: ${file}`);
}
check(fs.existsSync(path.join(root, "os/config/includes.chroot/etc/skel/.config/labwc/rc.xml")) && fs.existsSync(path.join(root, "os/config/includes.chroot/usr/share/applications/specter-files.desktop")), "Labwc shortcuts and native file-manager entry are staged in the image");
const overlayPath = (value) => path.join(root, "os/config/includes.chroot", value.replace(/^[/\\]+/, ""));
check(
  fs.existsSync(overlayPath(greeterConfig.match(/^background=(.+)$/m)?.[1] ?? "")) &&
  fs.existsSync(overlayPath(greeterConfig.match(/^logo=(.+)$/m)?.[1] ?? "")),
  "Branded login background and logo are present in the live image overlay"
);

const isoWorkflow = read(".github/workflows/build-iso.yml");
const mobileWorkflow = read(".github/workflows/build-mobile.yml");
check(isoWorkflow.includes("python scripts/check-debian-packages.py") && fs.existsSync(path.join(root, "scripts/check-debian-packages.py")), "ISO workflow validates Debian package names before the slow image build");
check(isoWorkflow.includes('sudo chown -R "$(id -u):$(id -g)" dist'), "GitHub runner can write build metadata after the root container emits the ISO");
check(!isoWorkflow.includes("specter-mobile/android"), "ISO workflow is independent from Android packaging");
check(mobileWorkflow.includes("android-actions/setup-android@v4"), "Android project has a separate SDK-backed workflow");

const bridge = read("specter-ai/gateway.py");
const systemOps = read("specter-ai/system_ops.py");
const diagnostics = read("os/config/includes.chroot/usr/local/bin/specter-diagnostics");
const nativeHub = read("specter-ui/native/hub.py");
const optionalToolsHook = read("os/config/hooks/live/0130-install-pro-tools.hook.chroot");
const appUi = read("specter-ui/web/app.js");
check(bridge.includes('"macos_darling"') && bridge.includes('"web_apps"') && !bridge.includes('"apple_compat"'), "Runtime status separates macOS from web apps");
check(appUi.includes("EXPERIMENTAL") && appUi.includes("PWAs are web applications"), "Compatibility UI avoids universal app claims");
check(!systemOps.includes("plasma-") && systemOps.includes('"specter-settings"') && systemOps.includes('"specter-files"') && systemOps.includes('"specter-lock"'), "System controls target Specter apps and the Specter screen locker");
check(!diagnostics.includes("pkill") && !diagnostics.includes("update-grub") && !diagnostics.includes("pwsh") && diagnostics.includes("specter-ai-gateway.service"), "Live diagnostic tool avoids destructive or unavailable recovery actions");
check(nativeHub.includes("specter-launcher") && !nativeHub.includes("dolphin") && !nativeHub.includes("konsole") && !nativeHub.includes("plasma"), "Legacy hub shortcut now routes to the native launcher without KDE tools");
check(optionalToolsHook.includes("bind9-dnsutils") && !optionalToolsHook.includes("scrcpy"), "Optional tool hook uses packages available in Debian Trixie");

console.log(`\nAudit finished with ${issues} issue(s).`);
process.exit(issues > 0 ? 1 : 0);
