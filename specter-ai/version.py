"""Read Specter OS's single release version from the source or built image."""

from pathlib import Path


def get_version() -> str:
    candidates = (
        Path("/etc/specter/version"),
        Path(__file__).resolve().parent.parent / "VERSION",
    )
    for candidate in candidates:
        try:
            value = candidate.read_text(encoding="utf-8").strip()
            if value:
                return value
        except OSError:
            continue
    return "0.4.0-dev"
