"""Counters that survive a restart. They hold no question, no address and no raw install ID."""
import math
import sqlite3
import threading


def micros(usd: float) -> int:
    return math.ceil(usd * 1_000_000)


class Ledger:
    """One SQLite file. BEGIN IMMEDIATE keeps two workers from passing a limit together."""

    def __init__(self, path: str):
        self._lock = threading.Lock()
        self._db = sqlite3.connect(path, isolation_level=None, check_same_thread=False, timeout=5)
        self._db.execute("CREATE TABLE IF NOT EXISTS calls (day TEXT, install TEXT, n INTEGER, PRIMARY KEY (day, install))")
        self._db.execute("CREATE TABLE IF NOT EXISTS spend (month TEXT PRIMARY KEY, micros INTEGER NOT NULL)")

    def _write(self, work):
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                result = work(self._db)
                self._db.execute("COMMIT")
                return result
            except BaseException:
                self._db.execute("ROLLBACK")
                raise

    def take(self, install: str, day: str, limit: int) -> bool:
        """Count one question for this install today. Counts of earlier days are deleted on the way."""
        def work(db):
            db.execute("DELETE FROM calls WHERE day < ?", (day,))
            row = db.execute("SELECT n FROM calls WHERE day = ? AND install = ?", (day, install)).fetchone()
            if row and row[0] >= limit:
                return False
            db.execute("INSERT INTO calls VALUES (?, ?, 1) ON CONFLICT (day, install) DO UPDATE SET n = n + 1", (day, install))
            return True
        return self._write(work)

    def reserve(self, month: str, amount: int, cap: int) -> bool:
        """Set the worst case aside before calling a vendor, so parallel requests cannot pass the cap."""
        def work(db):
            row = db.execute("SELECT micros FROM spend WHERE month = ?", (month,)).fetchone()
            if (row[0] if row else 0) + amount > cap:
                return False
            db.execute("INSERT INTO spend VALUES (?, ?) ON CONFLICT (month) DO UPDATE SET micros = micros + excluded.micros", (month, amount))
            return True
        return self._write(work)

    def settle(self, month: str, reserved: int, actual: int):
        self._write(lambda db: db.execute("UPDATE spend SET micros = micros + ? WHERE month = ?", (actual - reserved, month)))

    def spent(self, month: str) -> int:
        with self._lock:
            row = self._db.execute("SELECT micros FROM spend WHERE month = ?", (month,)).fetchone()
        return row[0] if row else 0

    def total(self) -> int:
        with self._lock:
            return self._db.execute("SELECT COALESCE(SUM(micros), 0) FROM spend").fetchone()[0]
