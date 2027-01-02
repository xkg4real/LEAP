"""기존 원화 예약의 금액 정정만 다룬다. HTTP, 발급자, 실제 은행 연결은 없다."""

from contextlib import contextmanager
from dataclasses import asdict, dataclass
from enum import Enum
import json
import os
from pathlib import Path
import re
import sqlite3
import time
from typing import Callable, Protocol


class Denied(Exception):
    """권한, 대상 또는 1회 승인 불일치. 외부에는 식별자 존재 여부도 공개하지 않는다."""


class Unavailable(Exception):
    """권한을 확인하지 못했다. 명시적 거절이나 은행의 처리 실패와 구별한다."""


def _ref(value):
    # 원계좌번호가 아닌 기관별 불투명 참조만 받는다.
    return type(value) is str and re.fullmatch(r"[A-Za-z][A-Za-z0-9_-]{0,95}", value) is not None


def _positive(value):
    return type(value) is int and 0 < value < 2**63


@dataclass(frozen=True, slots=True, repr=False)
class Change:
    request_id: str
    user_id: str
    institution: str
    grant_id: str
    account: str
    order: str
    revision: str
    old_krw: int
    new_krw: int
    deadline: int  # Unix seconds, exclusive

    def __post_init__(self):
        if not all(map(_ref, (self.request_id, self.user_id, self.institution, self.grant_id,
                              self.account, self.order, self.revision))):
            raise ValueError("invalid reference")
        if not all(map(_positive, (self.old_krw, self.new_krw, self.deadline))) or self.old_krw == self.new_krw:
            raise ValueError("invalid amount or deadline")


@dataclass(frozen=True, slots=True, repr=False)
class Approval:
    """검증기가 신뢰할 수 있는 별도 원본에서 읽은 1회 승인. 기기의 주장으로 만들지 않는다."""

    approval_id: str
    change: Change
    scope: str
    issued_at: int
    expires_at: int


class Authority(Protocol):
    def verified(self, approval_id: str) -> Approval | None:
        """소유권, 약정, 본인 확인, 한도, 철회를 점검한다. 장애는 예외로 알린다."""
        ...

    def may_query(self, change: Change) -> bool:
        """정정 권한과 독립적으로 현재 이 요청의 상태를 읽을 수 있는지 확인한다."""
        ...


class Decision(Enum):
    APPLIED = "applied"
    REJECTED = "rejected"


@dataclass(frozen=True, slots=True, repr=False)
class Receipt:
    """기관이 인증한 최종 처리 결과만 담는다. 단순 접수와 처리 중은 None이다."""

    change: Change
    approval_id: str
    decision: Decision
    reference: str
    applied_krw: int | None = None
    new_revision: str | None = None


class Bank(Protocol):
    institution: str

    def amend(self, authority: Approval) -> Receipt | None:
        """기관이 요청 ID의 멱등성, 만료, 철회 및 기존 예약 버전을 원자적으로 확인해야 한다."""
        ...

    def lookup(self, change: Change) -> Receipt | None:
        """요청 ID로 원래 정정의 처리 결과만 읽는다. 조회 결과 없음은 거절이 아니다."""
        ...


class State(Enum):
    APPROVED = "approved"
    UNCERTAIN = "uncertain"
    APPLIED = "applied"
    REJECTED = "rejected"
    REVOKED = "revoked"
    EXPIRED = "expired"


@dataclass(frozen=True, slots=True, repr=False)
class _Entry:
    proof: Approval
    state: State


def _decision(receipt, proof):
    if (type(receipt) is not Receipt or type(receipt.change) is not Change or receipt.change != proof.change
            or receipt.approval_id != proof.approval_id or not _ref(receipt.reference)):
        return None
    if receipt.decision is Decision.APPLIED:
        if (_positive(receipt.applied_krw) and receipt.applied_krw == proof.change.new_krw
                and _ref(receipt.new_revision) and receipt.new_revision != proof.change.revision):
            return State.APPLIED
    if receipt.decision is Decision.REJECTED and receipt.applied_krw is None and receipt.new_revision is None:
        return State.REJECTED
    return None


class StandingOrders:
    """단일 영속 DB를 공유하는 작업자만 지원한다. user_id는 신원 확인을 마친 서버 주체다."""

    def __init__(self, database: Path, *, authority: Authority | None = None, bank: Bank | None = None,
                 clock: Callable[[], int] = lambda: int(time.time())):
        self._database = Path(database).absolute()
        self._authority, self._bank, self._clock = authority, bank, clock

    @classmethod
    def initialize(cls, database: Path):
        """최초 1회만 실행한다. 재시작 때 DB를 잃어도 빈 원장으로 재승인하지 않는다."""
        os.close(os.open(database, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600))
        with cls(database)._transaction() as db:
            db.execute("""CREATE TABLE amendments (
                request_id TEXT PRIMARY KEY, approval_id TEXT NOT NULL UNIQUE, user_id TEXT NOT NULL,
                institution TEXT NOT NULL, grant_id TEXT NOT NULL, account TEXT NOT NULL, standing_order TEXT NOT NULL,
                revision TEXT NOT NULL, proof TEXT NOT NULL, cutoff INTEGER NOT NULL,
                state TEXT NOT NULL, receipt TEXT, new_revision TEXT)""")
            db.execute("""CREATE UNIQUE INDEX open_order ON amendments
                (institution, account, standing_order) WHERE state IN ('approved', 'uncertain')""")
            db.execute("""CREATE TABLE withdrawn (
                user_id TEXT NOT NULL, institution TEXT NOT NULL, grant_id TEXT NOT NULL,
                PRIMARY KEY(user_id, institution, grant_id))""")

    @contextmanager
    def _transaction(self):
        db = sqlite3.connect(self._database.as_uri() + "?mode=rw", uri=True, timeout=5)
        try:
            db.execute("PRAGMA synchronous=FULL")
            db.execute("BEGIN IMMEDIATE")
            with db:
                yield db
        finally:
            db.close()

    def _now(self):
        now = self._clock()
        if not _positive(now):
            raise Unavailable()
        return now

    def _expire(self, db):
        db.execute("UPDATE amendments SET state='expired' WHERE state='approved' AND cutoff <= ?", (self._now(),))

    def _load(self, db, user_id, request_id):
        if not _ref(user_id) or not _ref(request_id):
            raise Denied()
        row = db.execute("SELECT proof, state FROM amendments WHERE user_id=? AND request_id=?",
                         (user_id, request_id)).fetchone()
        if row is None:
            raise Denied()
        values = json.loads(row[0])
        proof = Approval(change=Change(**values.pop("change")), **values)
        if proof.change.user_id != user_id or proof.change.request_id != request_id:
            raise Denied()
        return _Entry(proof, State(row[1]))

    def _verify(self, reference):
        if self._authority is None:
            raise Denied()
        try:
            return self._authority.verified(reference)
        except Exception:
            raise Unavailable() from None

    def approve(self, user_id: str, change: Change, approval_id: str) -> State:
        """이미 발급된 동의를 확인해 고정한다. 실행 권한 자체를 발급하지 않는다."""
        if (type(change) is not Change or not _ref(user_id) or user_id != change.user_id or not _ref(approval_id)
                or self._bank is None or self._bank.institution != change.institution):
            raise Denied()
        proof = self._verify(approval_id)
        if (type(proof) is not Approval or proof.approval_id != approval_id
                or type(proof.change) is not Change or proof.change != change
                or proof.scope != "standing_order.amount.replace" or not _positive(proof.issued_at)
                or not _positive(proof.expires_at)):
            raise Denied()
        cutoff = min(change.deadline, proof.expires_at)
        bank_key = (change.institution, change.account, change.order)
        try:
            with self._transaction() as db:
                self._expire(db)
                if not proof.issued_at <= self._now() < cutoff:
                    raise Denied()
                if db.execute("SELECT 1 FROM withdrawn WHERE user_id=? AND institution=? AND grant_id=?",
                              (user_id, change.institution, change.grant_id)).fetchone():
                    raise Denied()
                if db.execute("""SELECT 1 FROM amendments WHERE institution=? AND account=? AND standing_order=?
                               AND revision=? AND state='applied'""", (*bank_key, change.revision)).fetchone():
                    raise Denied()
                db.execute("""INSERT INTO amendments
                    (request_id,approval_id,user_id,institution,grant_id,account,standing_order,revision,proof,cutoff,state)
                    VALUES(?,?,?,?,?,?,?,?,?,?,'approved')""",
                    (change.request_id, approval_id, user_id, change.institution, change.grant_id, change.account,
                     change.order, change.revision, json.dumps(asdict(proof)), cutoff))
        except sqlite3.IntegrityError:
            raise Denied() from None
        return State.APPROVED

    def revoke(self, user_id: str, institution: str, grant_id: str):
        """정정 권한의 현지 철회. 이미 넘어갔을 수 있는 건은 취소로 오인하지 않는다."""
        key = (user_id, institution, grant_id)
        if not all(map(_ref, key)):
            raise Denied()
        with self._transaction() as db:
            db.execute("INSERT OR IGNORE INTO withdrawn VALUES(?,?,?)", key)
            db.execute("""UPDATE amendments SET state='revoked' WHERE user_id=? AND institution=?
                          AND grant_id=? AND state='approved'""", key)

    def _read(self, user_id, request_id):
        with self._transaction() as db:
            self._expire(db)
            return self._load(db, user_id, request_id)

    def status(self, user_id: str, request_id: str) -> State:
        """보관된 상태만 반환한다. 외부 조회나 전송은 하지 않는다."""
        return self._read(user_id, request_id).state

    def execute(self, user_id: str, request_id: str) -> State:
        entry = self._read(user_id, request_id)
        if entry.state is not State.APPROVED:
            return entry.state
        bank = self._bank
        if bank is None or bank.institution != entry.proof.change.institution:
            raise Denied()
        verified = self._verify(entry.proof.approval_id)
        with self._transaction() as db:
            self._expire(db)
            current = self._load(db, user_id, request_id)
            if current.state is not State.APPROVED:
                return current.state
            if (type(verified) is not Approval or type(verified.change) is not Change or verified != current.proof
                    or not _positive(verified.issued_at) or not _positive(verified.expires_at)
                    or verified.issued_at > self._now()):
                db.execute("UPDATE amendments SET state='revoked' WHERE request_id=?", (request_id,))
                return State.REVOKED
            # 여기서 먼저 사용 처리한다. 커밋과 전송 사이에 죽어도 재전송은 금지한다.
            db.execute("UPDATE amendments SET state='uncertain' WHERE request_id=?", (request_id,))
        # 외부 어댑터도 접수 시점에 마감과 권한을 다시 확인해야 한다.
        if self._now() >= min(entry.proof.expires_at, entry.proof.change.deadline):
            return State.UNCERTAIN
        return self._receive(entry.proof, lambda: bank.amend(entry.proof))

    def reconcile(self, user_id: str, request_id: str) -> State:
        entry = self._read(user_id, request_id)
        if entry.state is not State.UNCERTAIN:
            return entry.state
        bank = self._bank
        change = entry.proof.change
        if bank is None or bank.institution != change.institution or self._authority is None:
            raise Denied()
        try:
            allowed = self._authority.may_query(change)
        except Exception:
            raise Unavailable() from None
        if allowed is not True:
            raise Denied()
        return self._receive(entry.proof, lambda: bank.lookup(change))

    def _receive(self, proof, call):
        try:
            receipt = call()
            result = _decision(receipt, proof)
        except Exception:
            result = None
        change = proof.change
        with self._transaction() as db:
            entry = self._load(db, change.user_id, change.request_id)
            if result is None or entry.state is not State.UNCERTAIN or entry.proof != proof:
                return entry.state
            db.execute("UPDATE amendments SET state=?, receipt=?, new_revision=? WHERE request_id=?",
                       (result.value, receipt.reference, receipt.new_revision, change.request_id))
            return result
