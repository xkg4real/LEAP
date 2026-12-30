"""Counters that survive a restart. They hold no question, no address and no raw install ID."""
import logging
import math
import sqlite3
import threading
from collections import Counter
from datetime import datetime, timedelta, timezone

KST = timezone(timedelta(hours=9))
REFUSALS = 3  # What a vendor would not answer. After so many in one day an install gets nothing more until the next.
log = logging.getLogger("leap.backend")


def micros(usd: float) -> int:
    return math.ceil(usd * 1_000_000)


class Ledger:
    """One SQLite file. BEGIN IMMEDIATE keeps two workers from passing a limit together."""

    def __init__(self, path: str):
        self._lock = threading.Lock()
        self._db = sqlite3.connect(path, isolation_level=None, check_same_thread=False, timeout=5)
        self._db.execute("CREATE TABLE IF NOT EXISTS calls (day TEXT, install TEXT, n INTEGER, PRIMARY KEY (day, install))")
        # `micros` is spent. `held` is set aside for the calls that are on their way.
        self._db.execute("CREATE TABLE IF NOT EXISTS spend (month TEXT PRIMARY KEY, micros INTEGER NOT NULL DEFAULT 0, held INTEGER NOT NULL DEFAULT 0)")
        # The assistant counts apart from /v1/route: questions, the daily look and cost of one install, and the last step of a talk. `refused` is
        # for both, and `fresh` tells that the install came for the first time on this day.
        self._db.execute("CREATE TABLE IF NOT EXISTS days (day TEXT, install TEXT, asked INTEGER NOT NULL DEFAULT 0, looked INTEGER NOT NULL DEFAULT 0, refused INTEGER NOT NULL DEFAULT 0, "
                         "micros INTEGER NOT NULL DEFAULT 0, held INTEGER NOT NULL DEFAULT 0, fresh INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (day, install))")
        self._db.execute("CREATE TABLE IF NOT EXISTS talks (talk TEXT PRIMARY KEY, step INTEGER NOT NULL, until REAL NOT NULL)")
        # The numbers that a company told the operator to stop, and the day on which each may ask again.
        self._db.execute("CREATE TABLE IF NOT EXISTS blocked (id TEXT PRIMARY KEY, until TEXT NOT NULL)")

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
        """Delete the counts of earlier days, the talks that can no longer go on and the blocks that are over. A talk outlives its last state,
        so an old state never finds a free row."""
        def work(db):
            for table in ("calls", "days"):
                db.execute(f"DELETE FROM {table} WHERE day < ?", (date_of(now),))
            db.execute("DELETE FROM talks WHERE until < ?", (now,))
            db.execute("DELETE FROM blocked WHERE until <= ?", (date_of(now),))
        self._write(work)

    def carry(self):
        """When the server starts, no call is on its way. What is still set aside belonged to calls that broke off, and a vendor may charge for them."""
        def work(db):
            for table in ("spend", "days"):
                db.execute(f"UPDATE {table} SET micros = micros + held, held = 0 WHERE held")
        self._write(work)

    # Installs that get nothing.

    def decline(self, install: str, day: str):
        """Count words of this install that a vendor would not answer."""
        self._write(lambda db: db.execute("INSERT INTO days (day, install, refused) VALUES (?, ?, 1) ON CONFLICT (day, install) DO UPDATE SET refused = refused + 1", (day, install)))

    def closed(self, install: str, day: str, ids) -> bool:
        """Whether this install was refused too often today, or the operator blocked one of its numbers."""
        with self._lock:
            row = self._db.execute("SELECT refused FROM days WHERE day = ? AND install = ?", (day, install)).fetchone()
            return bool(row and row[0] >= REFUSALS) or any(self._db.execute("SELECT 1 FROM blocked WHERE id = ? AND until > ?", (one, day)).fetchone() for one in ids)

    def block(self, number: str, until: str):
        self._write(lambda db: db.execute("INSERT INTO blocked VALUES (?, ?) ON CONFLICT (id) DO UPDATE SET until = excluded.until", (number, until)))

    def unblock(self, number: str) -> bool:
        return self._write(lambda db: db.execute("DELETE FROM blocked WHERE id = ?", (number,)).rowcount == 1)

    def take(self, install: str, day: str, limit: int) -> bool:
        """Count one question for this install today."""
        def work(db):
            row = db.execute("SELECT n FROM calls WHERE day = ? AND install = ?", (day, install)).fetchone()
            if row and row[0] >= limit:
                return False
            db.execute("INSERT INTO calls VALUES (?, ?, 1) ON CONFLICT (day, install) DO UPDATE SET n = n + 1", (day, install))
            return True
        return self._write(work)

    def reserve(self, month: str, amount: int, cap: int) -> str:
        """Set the worst case aside before calling a vendor, so parallel requests cannot pass the cap. Returns what is in the way, or ""."""
        def work(db):
            way = _way(db, amount, [("month", cap, "spend WHERE month = ?", (month,))])
            if not way:
                db.execute("INSERT INTO spend (month, held) VALUES (?, ?) ON CONFLICT (month) DO UPDATE SET held = held + excluded.held", (month, amount))
            return way
        return self._write(work)

    def settle(self, month: str, reserved: int, actual: int):
        self._write(lambda db: db.execute("UPDATE spend SET held = held - ?, micros = micros + ? WHERE month = ?", (reserved, actual, month)))

    def spent(self, month: str) -> int:
        return self._sum("spend WHERE month = ?", month)[0]

    def held(self, month: str) -> int:
        return self._sum("spend WHERE month = ?", month)[1]

    def total(self) -> int:
        return self._sum("spend")[0]

    def _sum(self, where: str, *values) -> tuple[int, int]:
        with self._lock:
            return _sum(self._db, where, values)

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

    def hold(self, install: str, day: str, amount: int, daily: int, monthly: int, everyone: int | None = None, fresh: int | None = None) -> str:
        """Like reserve, for one install's day, everyone's month and, with [everyone], everyone's day together. [fresh] is given for an install
        that came for the first time today: the most that all of those may cost in this day. Returns the limit that is in the way, or ""."""
        def work(db):
            # The rows of a day are the installs of that day, so their sums need no counters of their own.
            way = _way(db, amount, [limit for limit in (
                ("day", daily, "days WHERE day = ? AND install = ?", (day, install)), ("month", monthly, "spend WHERE month = ?", (talking(day),)),
                ("everyone", everyone, "days WHERE day = ?", (day,)), ("fresh", fresh, "days WHERE day = ? AND fresh", (day,))) if limit[1] is not None])
            if not way:
                db.execute("INSERT INTO days (day, install, held, fresh) VALUES (?, ?, ?, ?) ON CONFLICT (day, install) DO UPDATE SET held = held + excluded.held, "
                           "fresh = MAX(fresh, excluded.fresh)", (day, install, amount, fresh is not None))
                db.execute("INSERT INTO spend (month, held) VALUES (?, ?) ON CONFLICT (month) DO UPDATE SET held = held + excluded.held", (talking(day), amount))
            return way
        return self._write(work)

    def release(self, install: str, day: str, held: int, actual: int):
        def work(db):
            db.execute("UPDATE days SET held = held - ?, micros = micros + ? WHERE day = ? AND install = ?", (held, actual, day, install))
            db.execute("UPDATE spend SET held = held - ?, micros = micros + ? WHERE month = ?", (held, actual, talking(day)))
        self._write(work)

    def begin(self, talk: str, until: float):
        """Remember a talk whose first step is done."""
        self._write(lambda db: db.execute("INSERT INTO talks VALUES (?, 1, ?)", (talk, until)))

    def turn(self, talk: str, step: int, until: float) -> bool:
        """Use a state once. Of two requests with the same state only one gets True."""
        return self._write(lambda db: db.execute("UPDATE talks SET step = step + 1, until = ? WHERE talk = ? AND step = ?", (until, talk, step)).rowcount == 1)

    def turn_back(self, talk: str, step: int):
        self._write(lambda db: db.execute("UPDATE talks SET step = ? WHERE talk = ? AND step = ?", (step, talk, step + 1)))


def _sum(db, where: str, values) -> tuple[int, int]:
    return db.execute(f"SELECT COALESCE(SUM(micros), 0), COALESCE(SUM(held), 0) FROM {where}", values).fetchone()


def _way(db, amount: int, limits) -> str:
    """The first limit that what is spent and this amount would pass. "busy" when it only is what others have set aside, because most of that comes back."""
    sums = [(name, cap, *_sum(db, where, values)) for name, cap, where, values in limits]
    over = next((name for name, cap, spent, _ in sums if spent + amount > cap), "")
    return over or ("busy" if any(spent + held + amount > cap for _, cap, spent, held in sums) else "")


class Tally:
    """The refusals of a minute, one line for each reason. Anybody can send what is refused, and a line for each would push the rest out of the log."""

    def __init__(self):
        self._lock, self._seen = threading.Lock(), Counter()

    def add(self, level: int, text: str):
        with self._lock:
            self._seen[level, text] += 1

    def tell(self):
        with self._lock:
            seen, self._seen = self._seen, Counter()
        for (level, text), n in seen.items():
            log.log(level, "%s n=%d", text, n)


def today(now: float) -> datetime:
    return datetime.fromtimestamp(now, KST)


def date_of(now: float) -> str:
    return today(now).strftime("%Y-%m-%d")


def resets_in(now: float) -> int:
    """Seconds until the day ends in Korea and the counts start anew. Korea has no daylight saving time."""
    return math.ceil(86_400 - (now + 9 * 3600) % 86_400)


def talking(day: str) -> str:
    """The row of the assistant's own month."""
    return f"{day[:7]} agent"
