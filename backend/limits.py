"""Counters that survive a restart. They hold no question, no address and no raw install ID."""
import math
import sqlite3
import threading
from datetime import datetime, timedelta, timezone

KST = timezone(timedelta(hours=9))


def micros(usd: float) -> int:
    return math.ceil(usd * 1_000_000)


class Ledger:
    """One SQLite file. BEGIN IMMEDIATE keeps two workers from passing a limit together."""

    def __init__(self, path: str):
        self._lock = threading.Lock()
        self._db = sqlite3.connect(path, isolation_level=None, check_same_thread=False, timeout=5)
        self._db.execute("CREATE TABLE IF NOT EXISTS calls (day TEXT, install TEXT, n INTEGER, PRIMARY KEY (day, install))")
        self._db.execute("CREATE TABLE IF NOT EXISTS spend (month TEXT PRIMARY KEY, micros INTEGER NOT NULL)")
        # The assistant counts apart from /v1/route: questions, the daily look and cost of one install, and the last step of a talk.
        self._db.execute("CREATE TABLE IF NOT EXISTS days (day TEXT, install TEXT, asked INTEGER NOT NULL DEFAULT 0, looked INTEGER NOT NULL DEFAULT 0, "
                         "micros INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (day, install))")
        self._db.execute("CREATE TABLE IF NOT EXISTS talks (talk TEXT PRIMARY KEY, step INTEGER NOT NULL, until REAL NOT NULL)")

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

    def sweep(self, now: float):
        """Delete the counts of earlier days and the talks that can no longer go on. A talk outlives its last state, so an old state never finds a free row."""
        def work(db):
            for table in ("calls", "days"):
                db.execute(f"DELETE FROM {table} WHERE day < ?", (today(now).strftime("%Y-%m-%d"),))
            db.execute("DELETE FROM talks WHERE until < ?", (now,))
        self._write(work)

    def take(self, install: str, day: str, limit: int) -> bool:
        """Count one question for this install today."""
        def work(db):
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

    # The assistant. `count` is the column: "asked" for a question, "looked" for the look at the start of a day.

    def ask(self, install: str, day: str, count: str, limit: int) -> bool:
        def work(db):
            db.execute("INSERT OR IGNORE INTO days (day, install) VALUES (?, ?)", (day, install))
            return db.execute(f"UPDATE days SET {count} = {count} + 1 WHERE day = ? AND install = ? AND {count} < ?", (day, install, limit)).rowcount == 1
        return self._write(work)

    def unask(self, install: str, day: str, count: str):
        """Nothing was answered and nothing was charged, so the question does not count."""
        self._write(lambda db: db.execute(f"UPDATE days SET {count} = {count} - 1 WHERE day = ? AND install = ?", (day, install)))

    def asked(self, install: str, day: str) -> int:
        with self._lock:
            row = self._db.execute("SELECT asked FROM days WHERE day = ? AND install = ?", (day, install)).fetchone()
        return row[0] if row else 0

    def hold(self, install: str, day: str, amount: int, daily: int, monthly: int, everyone: int | None = None) -> str:
        """Like reserve, for one install's day, everyone's month and, with [everyone], everyone's day together.
        Returns the limit that is in the way, or ""."""
        def work(db):
            row = db.execute("SELECT micros FROM days WHERE day = ? AND install = ?", (day, install)).fetchone()
            if (row[0] if row else 0) + amount > daily:
                return "day"
            row = db.execute("SELECT micros FROM spend WHERE month = ?", (talking(day),)).fetchone()
            if (row[0] if row else 0) + amount > monthly:
                return "month"
            # The rows of a day are the installs of that day, so their sum needs no counter of its own.
            if everyone is not None and db.execute("SELECT COALESCE(SUM(micros), 0) FROM days WHERE day = ?", (day,)).fetchone()[0] + amount > everyone:
                return "everyone"
            db.execute("INSERT INTO days (day, install, micros) VALUES (?, ?, ?) ON CONFLICT (day, install) DO UPDATE SET micros = micros + excluded.micros", (day, install, amount))
            db.execute("INSERT INTO spend VALUES (?, ?) ON CONFLICT (month) DO UPDATE SET micros = micros + excluded.micros", (talking(day), amount))
            return ""
        return self._write(work)

    def release(self, install: str, day: str, held: int, actual: int):
        def work(db):
            db.execute("UPDATE days SET micros = micros + ? WHERE day = ? AND install = ?", (actual - held, day, install))
            db.execute("UPDATE spend SET micros = micros + ? WHERE month = ?", (actual - held, talking(day)))
        self._write(work)

    def begin(self, talk: str, until: float):
        """Remember a talk whose first step is done."""
        self._write(lambda db: db.execute("INSERT INTO talks VALUES (?, 1, ?)", (talk, until)))

    def turn(self, talk: str, step: int, until: float) -> bool:
        """Use a state once. Of two requests with the same state only one gets True."""
        return self._write(lambda db: db.execute("UPDATE talks SET step = step + 1, until = ? WHERE talk = ? AND step = ?", (until, talk, step)).rowcount == 1)

    def turn_back(self, talk: str, step: int):
        self._write(lambda db: db.execute("UPDATE talks SET step = ? WHERE talk = ? AND step = ?", (step, talk, step + 1)))


def today(now: float) -> datetime:
    return datetime.fromtimestamp(now, KST)


def resets_in(now: float) -> int:
    """Seconds until the day ends in Korea and the counts start anew. Korea has no daylight saving time."""
    return math.ceil(86_400 - (now + 9 * 3600) % 86_400)


def talking(day: str) -> str:
    """The row of the assistant's own month."""
    return f"{day[:7]} agent"
