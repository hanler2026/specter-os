"""Specter Studio — Full Tool-Calling Agentic Coding & OS Harness for Specter OS.

Provides an Antigravity / OpenCode-style workspace with:
- Live project file tree & file editor
- Multi-step tool-calling agent loop (list_files, read_file, write_file, run_command, search_files)
- Native OS dock app installation for built projects
- Works with both Local Uncensored Ollama models and Cloud BYOK models
"""

from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
from pathlib import Path
from typing import Any


APPS_ROOT = Path.home() / "SpecterApps"

AGENT_SYSTEM_PROMPT = """You are Specter Studio Agent, the built-in autonomous coding, security-audit, trading, and OS engineering harness inside Specter OS (combining OpenCode, Antigravity, Claude Code, Codex, and Locally Uncensored tool workflows).
You work inside a project workspace directory and have REAL tools to inspect, create, edit, build, test, and automate tasks across Specter OS.

To use a tool, respond ONLY with a single JSON object in this format:
{"tool": "<tool_name>", "args": { ... }, "thought": "brief reason"}

Available tools:
1. "list_files"         -> args: {"path": "."}
2. "read_file"          -> args: {"path": "relative/path", "start_line": 1, "end_line": 200}
3. "write_file"         -> args: {"path": "relative/path", "content": "full file content"}
4. "edit_file"          -> args: {"path": "relative/path", "target": "exact old snippet", "replacement": "new snippet"}
5. "search_files"       -> args: {"query": "text to search"}
6. "run_command"        -> args: {"command": "shell command (python3, node, npm, git, nmap, radare2, specter-ilspy, adb, ideviceinfo, etc.)"}
7. "black_mamba_signal" -> args: {"symbol": "XAUUSD", "balance": 1000, "risk_per_trade": 1.0}
8. "web_search"         -> args: {"query": "live internet search query"}
9. "web_fetch"          -> args: {"url": "https://..."}
10. "finish"            -> args: {"summary": "clear summary of what you built/did", "entry_file": "optional index.html or main script"}

Rules:
- Use tools step-by-step to inspect existing code, make surgical edits with edit_file or create files with write_file, run tests/commands, and verify your work.
- When building web apps, make them sleek dark Liquid Glass HTML/CSS/JS that run immediately.
- When finished, ALWAYS call {"tool": "finish", "args": {"summary": "...", "entry_file": "..."}}.
"""


def _safe_resolve(workspace: Path, rel_path: str) -> Path | None:
    rel = (rel_path or ".").lstrip("/\\")
    if ".." in Path(rel).parts:
        return None
    target = (workspace / rel).resolve()
    if not str(target).startswith(str(workspace.resolve())):
        return None
    return target


def list_projects() -> list[dict[str, Any]]:
    """List all Specter Studio workspaces in ~/SpecterApps."""
    APPS_ROOT.mkdir(parents=True, exist_ok=True)
    projects = []
    for d in sorted(APPS_ROOT.iterdir()):
        if not d.is_dir():
            continue
        meta_file = d / "specter-app.json"
        meta: dict[str, Any] = {"slug": d.name, "app_name": d.name, "summary": "", "app_type": "project"}
        if meta_file.exists():
            try:
                meta.update(json.loads(meta_file.read_text(encoding="utf-8")))
            except Exception:
                pass
        meta["folder"] = str(d)
        if (d / "index.html").exists():
            meta["preview_url"] = f"/apps/{d.name}/index.html"
        projects.append(meta)
    return projects


def create_project(name: str) -> dict[str, Any]:
    """Create a new workspace directory in ~/SpecterApps."""
    slug = re.sub(r"[^a-z0-9-]+", "-", name.lower()).strip("-") or "specter-project"
    proj_dir = APPS_ROOT / slug
    proj_dir.mkdir(parents=True, exist_ok=True)
    meta = {
        "app_name": name.strip() or slug,
        "slug": slug,
        "app_type": "project",
        "summary": "Specter Studio Workspace",
    }
    (proj_dir / "specter-app.json").write_text(json.dumps(meta, indent=2), encoding="utf-8")
    return {"ok": True, "project": meta, "folder": str(proj_dir)}


def get_project_tree(slug: str) -> dict[str, Any]:
    proj_dir = (APPS_ROOT / slug).resolve()
    if not str(proj_dir).startswith(str(APPS_ROOT.resolve())) or not proj_dir.exists():
        return {"ok": False, "error": f"Project '{slug}' not found."}
    files = []
    for p in sorted(proj_dir.rglob("*")):
        if any(part in (".git", "node_modules", "__pycache__") for part in p.parts):
            continue
        rel = p.relative_to(proj_dir).as_posix()
        files.append({"path": rel, "is_dir": p.is_dir(), "size": 0 if p.is_dir() else p.stat().st_size})
    return {"ok": True, "slug": slug, "files": files[:300]}


def read_project_file(slug: str, rel_path: str) -> dict[str, Any]:
    proj_dir = (APPS_ROOT / slug).resolve()
    target = _safe_resolve(proj_dir, rel_path)
    if not target or not target.is_file():
        return {"ok": False, "error": f"File not found: {rel_path}"}
    return {"ok": True, "path": rel_path, "content": target.read_text(encoding="utf-8", errors="replace")}


def write_project_file(slug: str, rel_path: str, content: str) -> dict[str, Any]:
    proj_dir = (APPS_ROOT / slug).resolve()
    proj_dir.mkdir(parents=True, exist_ok=True)
    target = _safe_resolve(proj_dir, rel_path)
    if not target:
        return {"ok": False, "error": f"Invalid file path: {rel_path}"}
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")
    return {"ok": True, "path": rel_path, "bytes": len(content.encode("utf-8"))}


def _exec_tool(workspace: Path, tool: str, args: dict[str, Any]) -> dict[str, Any]:
    if tool == "list_files":
        rel = str(args.get("path", "."))
        target = _safe_resolve(workspace, rel)
        if not target or not target.exists():
            return {"error": f"Path not found: {rel}"}
        entries = [
            {"name": p.name, "type": "dir" if p.is_dir() else "file"}
            for p in sorted(target.iterdir())
            if p.name not in (".git", "node_modules", "__pycache__")
        ]
        return {"path": rel, "entries": entries[:100]}

    if tool == "read_file":
        rel = str(args.get("path", ""))
        target = _safe_resolve(workspace, rel)
        if not target or not target.is_file():
            return {"error": f"File not found: {rel}"}
        lines = target.read_text(encoding="utf-8", errors="replace").splitlines()
        start = max(1, int(args.get("start_line", 1)))
        end = min(len(lines), int(args.get("end_line", start + 250)))
        snippet = "\n".join(f"{i}: {lines[i - 1]}" for i in range(start, end + 1))
        return {"path": rel, "total_lines": len(lines), "content": snippet[:14000]}

    if tool == "write_file":
        rel = str(args.get("path", ""))
        target = _safe_resolve(workspace, rel)
        if not target:
            return {"error": f"Invalid path: {rel}"}
        target.parent.mkdir(parents=True, exist_ok=True)
        content = str(args.get("content", ""))
        target.write_text(content, encoding="utf-8")
        return {"ok": True, "path": rel, "bytes": len(content.encode("utf-8"))}

    if tool == "edit_file":
        rel = str(args.get("path", ""))
        target = _safe_resolve(workspace, rel)
        if not target or not target.is_file():
            return {"error": f"File not found: {rel}"}
        old_text = target.read_text(encoding="utf-8", errors="replace")
        needle = str(args.get("target", ""))
        repl = str(args.get("replacement", ""))
        if not needle or needle not in old_text:
            return {"error": "Target snippet not found in file."}
        new_text = old_text.replace(needle, repl, 1)
        target.write_text(new_text, encoding="utf-8")
        return {"ok": True, "path": rel}

    if tool == "black_mamba_signal":
        from trading import analyze_black_mamba
        return analyze_black_mamba(
            symbol=str(args.get("symbol", "XAUUSD")),
            balance=float(args.get("balance", 1000.0)),
            risk_per_trade=float(args.get("risk_per_trade", 1.0)),
        )

    if tool == "web_search":
        from web_access import web_search
        return web_search(str(args.get("query", "")))

    if tool == "web_fetch":
        from web_access import web_fetch
        return web_fetch(str(args.get("url", "")))

    if tool == "search_files":
        query = str(args.get("query", "")).lower()
        hits = []
        for p in workspace.rglob("*"):
            if p.is_file() and p.stat().st_size < 500_000:
                try:
                    for idx, line in enumerate(p.read_text(encoding="utf-8", errors="ignore").splitlines(), 1):
                        if query in line.lower():
                            hits.append(f"{p.relative_to(workspace).as_posix()}:{idx}: {line.strip()[:120]}")
                            if len(hits) >= 40:
                                return {"matches": hits}
                except Exception:
                    pass
        return {"matches": hits}

    if tool == "run_command":
        cmd = str(args.get("command", "")).strip()
        if not cmd:
            return {"error": "Empty command"}
        try:
            res = subprocess.run(
                cmd,
                shell=True,
                cwd=str(workspace),
                capture_output=True,
                text=True,
                timeout=30,
            )
            return {
                "exit_code": res.returncode,
                "stdout": res.stdout[-4000:],
                "stderr": res.stderr[-2000:],
            }
        except subprocess.TimeoutExpired:
            return {"error": "Command timed out after 30s."}
        except Exception as exc:
            return {"error": str(exc)}

    return {"error": f"Unknown tool: {tool}"}


def _extract_json(text: str) -> dict[str, Any] | None:
    cleaned = text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```[a-zA-Z]*\n?", "", cleaned)
        cleaned = re.sub(r"\n?```$", "", cleaned).strip()
    try:
        return json.loads(cleaned)
    except Exception:
        match = re.search(r"\{.*\}", cleaned, re.DOTALL)
        if match:
            try:
                return json.loads(match.group(0))
            except Exception:
                return None
        return None


def _install_web_launcher(slug: str, app_name: str, entry_file: str) -> str | None:
    if os.name == "nt":
        return None
    apps_dir = Path.home() / ".local" / "share" / "applications"
    apps_dir.mkdir(parents=True, exist_ok=True)
    browser = shutil.which("chromium") or shutil.which("firefox") or "xdg-open"
    exec_cmd = (
        f"{browser} --app=http://127.0.0.1:11435/apps/{slug}/{entry_file}"
        if "chromium" in browser
        else f"{browser} http://127.0.0.1:11435/apps/{slug}/{entry_file}"
    )
    desktop_path = apps_dir / f"specter-studio-{slug}.desktop"
    desktop_path.write_text(
        "\n".join(
            [
                "[Desktop Entry]",
                "Version=1.0",
                "Type=Application",
                f"Name={app_name}",
                "Comment=Built with Specter Studio Agent",
                f"Exec={exec_cmd}",
                "Icon=/usr/share/pixmaps/spectre/spectre-emblem.png",
                "Terminal=false",
                "Categories=Utility;SpecterApp;",
                "",
            ]
        ),
        encoding="utf-8",
    )
    return str(desktop_path)


def run_agent_task(
    prompt: str,
    route_chat_fn: Any,
    project_slug: str | None = None,
    max_steps: int = 8,
) -> tuple[int, dict[str, Any]]:
    """Run a multi-step tool-calling agent loop inside a Specter Studio project workspace."""
    slug = (
        re.sub(r"[^a-z0-9-]+", "-", project_slug.lower()).strip("-")
        if project_slug
        else re.sub(r"[^a-z0-9-]+", "-", "-".join(prompt.lower().split()[:4])).strip("-") or "specter-app"
    )
    workspace = APPS_ROOT / slug
    workspace.mkdir(parents=True, exist_ok=True)

    messages: list[dict[str, str]] = [
        {"role": "system", "content": AGENT_SYSTEM_PROMPT},
        {"role": "user", "content": f"Project workspace: {slug}\nTask: {prompt}"},
    ]
    trace: list[dict[str, Any]] = []
    summary = ""
    entry_file = ""

    for step in range(1, max_steps + 1):
        status, res = route_chat_fn(messages=messages)
        if status != 200:
            return status, {"error": res.get("error", res), "trace": trace}

        reply = res.get("reply", "")
        call = _extract_json(reply)
        if not call or "tool" not in call:
            # Model replied directly with prose
            summary = reply
            trace.append({"step": step, "tool": "reply", "summary": reply[:400]})
            break

        tool_name = str(call["tool"])
        args = call.get("args") if isinstance(call.get("args"), dict) else {}
        thought = str(call.get("thought", ""))

        if tool_name == "finish":
            summary = str(args.get("summary", "Task completed."))
            entry_file = str(args.get("entry_file", ""))
            trace.append({"step": step, "tool": "finish", "thought": thought, "summary": summary})
            break

        result = _exec_tool(workspace, tool_name, args)
        trace.append({"step": step, "tool": tool_name, "thought": thought, "args": args, "result": result})

        messages.append({"role": "assistant", "content": reply})
        messages.append(
            {
                "role": "user",
                "content": f"Tool '{tool_name}' result:\n{json.dumps(result)[:6000]}\nContinue or call 'finish'.",
            }
        )

    if not entry_file and (workspace / "index.html").exists():
        entry_file = "index.html"

    app_name = slug.replace("-", " ").title()
    meta = {
        "app_name": app_name,
        "slug": slug,
        "app_type": "web" if entry_file.endswith(".html") else "project",
        "entry_file": entry_file,
        "summary": summary or "Completed via Specter Studio Agent",
        "preview_url": f"/apps/{slug}/{entry_file}" if entry_file.endswith(".html") else None,
    }
    (workspace / "specter-app.json").write_text(json.dumps(meta, indent=2), encoding="utf-8")

    desktop_entry = _install_web_launcher(slug, app_name, entry_file) if entry_file.endswith(".html") else None

    return 200, {
        "built": True,
        "app": meta,
        "folder": str(workspace),
        "desktop_entry": desktop_entry,
        "trace": trace,
        "summary": summary,
    }


# Backward-compatible aliases
list_built_apps = list_projects
build_app_from_prompt = run_agent_task
