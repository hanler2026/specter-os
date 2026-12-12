"""Live Internet Access (Web Search + Web Fetch) for Specter AI & Specter Studio.

Zero external dependencies — works automatically whenever Specter OS has Wi-Fi/Ethernet.
"""

from __future__ import annotations

import html
import re
import urllib.parse
import urllib.request
from typing import Any


def _strip_html(raw: str) -> str:
    text = re.sub(r"(?is)<(script|style|noscript).*?>.*?</\1>", " ", raw)
    text = re.sub(r"(?s)<[^>]+>", " ", text)
    text = html.unescape(text)
    return re.sub(r"\s+", " ", text).strip()


def web_search(query: str, max_results: int = 5) -> dict[str, Any]:
    """Perform a live web search via DuckDuckGo HTML endpoint."""
    q = query.strip()
    if not q:
        return {"ok": False, "results": [], "error": "Empty search query"}
    url = f"https://html.duckduckgo.com/html/?q={urllib.parse.quote_plus(q)}"
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36"
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=12) as resp:
            page = resp.read().decode("utf-8", errors="replace")
    except Exception as exc:
        return {"ok": False, "results": [], "error": f"Internet search unavailable: {exc}"}

    results = []
    # Extract result title/link and snippet blocks
    blocks = re.findall(
        r'<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>(.*?)</a>.*?(?:<a[^>]+class="result__snippet"[^>]*>(.*?)</a>|<div[^>]+class="result__snippet"[^>]*>(.*?)</div>)',
        page,
        flags=re.DOTALL,
    )
    for href, title_html, snip1, snip2 in blocks[:max_results]:
        # Unwrap DDG redirect uddg param if present
        parsed = urllib.parse.parse_qs(urllib.parse.urlparse(href).query)
        clean_url = parsed.get("uddg", [href])[0]
        results.append(
            {
                "title": _strip_html(title_html),
                "url": clean_url,
                "snippet": _strip_html(snip1 or snip2),
            }
        )
    return {"ok": True, "query": q, "results": results}


def web_fetch(url: str, max_chars: int = 8000) -> dict[str, Any]:
    """Fetch a webpage and return clean readable text for AI context."""
    target = url.strip()
    if not target.startswith(("http://", "https://")):
        return {"ok": False, "error": "URL must start with http:// or https://"}
    req = urllib.request.Request(
        target,
        headers={"User-Agent": "Mozilla/5.0 (X11; Linux x86_64) SpecterOS/0.2"},
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            raw = resp.read(300_000).decode("utf-8", errors="replace")
            return {"ok": True, "url": target, "text": _strip_html(raw)[:max_chars]}
    except Exception as exc:
        return {"ok": False, "url": target, "error": str(exc)}


def format_search_context(query: str) -> str:
    """Return a concise live web-search context block to inject into an AI prompt."""
    res = web_search(query, max_results=5)
    if not res.get("ok") or not res.get("results"):
        return ""
    lines = [f"[Live Web Search Results for: {query}]"]
    for i, item in enumerate(res["results"], 1):
        lines.append(f"{i}. {item['title']} ({item['url']})\n   {item['snippet']}")
    return "\n".join(lines)
