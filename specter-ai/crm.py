"""RLS-backed Specter CRM API client.

Only the public Supabase anon key and the current user's short-lived session are
used here. Every query is also constrained by owner_id; Supabase RLS remains the
actual security boundary.
"""

from __future__ import annotations

import json
import re
import urllib.error
import urllib.parse
import urllib.request
from typing import Any

from accounts import _load_cloud_backend, _valid_cloud_session


ENTITIES: dict[str, tuple[str, set[str]]] = {
    "accounts": ("crm_accounts", {"name", "website", "industry", "phone", "notes"}),
    "contacts": ("crm_contacts", {"first_name", "last_name", "email", "phone", "title", "account_id", "notes"}),
    "deals": ("crm_deals", {"name", "amount", "currency", "stage", "account_id", "contact_id", "expected_close_date", "notes"}),
    "tasks": ("crm_tasks", {"title", "description", "status", "priority", "due_at", "account_id", "contact_id", "deal_id"}),
}


def _request(entity: str, method: str, record_id: str = "", payload: dict[str, Any] | None = None) -> tuple[int, Any]:
    if entity not in ENTITIES:
        return 404, {"error": "Unknown CRM collection."}
    backend = _load_cloud_backend()
    session = _valid_cloud_session()
    if not backend:
        return 503, {"error": "Specter Cloud is not configured on this system."}
    if not session:
        return 401, {"error": "Sign in to your Specter Account to use the cloud CRM."}

    table = ENTITIES[entity][0]
    params = {"select": "*", "owner_id": f"eq.{session['user']['id']}", "order": "updated_at.desc"}
    if record_id:
        if not re.fullmatch(r"[0-9a-fA-F-]{36}", record_id):
            return 400, {"error": "Invalid record ID."}
        params["id"] = f"eq.{record_id}"
    url = f"{backend['url']}/rest/v1/{table}?{urllib.parse.urlencode(params)}"
    body = None
    headers = {
        "apikey": backend["key"],
        "Authorization": f"Bearer {session['access_token']}",
        "Accept": "application/json",
    }
    if payload is not None:
        allowed = ENTITIES[entity][1]
        clean = {key: value for key, value in payload.items() if key in allowed}
        if not clean:
            return 400, {"error": "No supported CRM fields were supplied."}
        body = json.dumps(clean).encode("utf-8")
        headers["Content-Type"] = "application/json"
        if method in ("POST", "PATCH"):
            headers["Prefer"] = "return=representation"
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            data = json.loads(raw) if raw.strip() else []
            return resp.status, data
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        try:
            data = json.loads(raw)
            error = data.get("message") or data.get("details") or data.get("hint") or "CRM request failed."
        except json.JSONDecodeError:
            error = "CRM request failed. Apply the Specter CRM database migration and retry."
        return exc.code, {"error": str(error)}
    except Exception as exc:
        return 502, {"error": f"Specter Cloud is unreachable: {exc}"}


def list_records(entity: str) -> tuple[int, dict[str, Any]]:
    status, data = _request(entity, "GET")
    if status >= 300:
        return status, data if isinstance(data, dict) else {"error": "CRM request failed."}
    return status, {"records": data if isinstance(data, list) else []}


def create_record(entity: str, payload: dict[str, Any]) -> tuple[int, dict[str, Any]]:
    status, data = _request(entity, "POST", payload=payload)
    if status >= 300:
        return status, data if isinstance(data, dict) else {"error": "CRM request failed."}
    record = data[0] if isinstance(data, list) and data else data
    return status, {"record": record}


def update_record(entity: str, record_id: str, payload: dict[str, Any]) -> tuple[int, dict[str, Any]]:
    status, data = _request(entity, "PATCH", record_id=record_id, payload=payload)
    if status >= 300:
        return status, data if isinstance(data, dict) else {"error": "CRM request failed."}
    record = data[0] if isinstance(data, list) and data else data
    return status, {"record": record}


def delete_record(entity: str, record_id: str) -> tuple[int, dict[str, Any]]:
    status, data = _request(entity, "DELETE", record_id=record_id)
    if status >= 300:
        return status, data if isinstance(data, dict) else {"error": "CRM request failed."}
    return status, {"ok": True}
