"""Exercise migration 015's SELECTs with local fixtures, without contacting Supabase."""

from pathlib import Path
import re
import sqlite3
import unittest


class SupportHistoryTest(unittest.TestCase):
    def test_latest_in_display_order(self):
        migration = Path(__file__).resolve().parents[1] / "supabase/migrations/015_latest_support_messages.sql"
        queries = re.findall(r"select recent.*?;", migration.read_text(encoding="utf8"), re.S)
        self.assertEqual(len(queries), 2)
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.execute("attach database ':memory:' as public")
        db.execute("""create table public.support_messages(
            id integer, user_id text, from_admin integer, sender_label text, body text, created_at integer
        )""")
        for size in (0, 3, 100, 101, 150, 151):
            db.execute("delete from public.support_messages")
            # Tied timestamps plus one later message in a different thread.
            db.executemany(
                "insert into public.support_messages values(?,?,?,?,?,?)",
                [(i, "x", 1, "Team", "hello", i // 2) for i in range(1, size + 1)]
                + [(200, "y", 0, "User", "hi", 300)],
            )
            for query, limit in zip(queries, (100, 150)):
                with self.subTest(size=size, limit=limit):
                    statement = query.replace("auth.uid()", "?").replace("target_user_id", "?")
                    ids = [row[0] for row in db.execute(statement, ("x",))]
                    self.assertEqual(ids, list(range(max(size - limit + 1, 1), size + 1)))


if __name__ == "__main__":
    unittest.main()
