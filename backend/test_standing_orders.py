"""합성 참조와 파일 하나만 사용한다. 네트워크, 키, 은행 계정은 필요 없다."""

from concurrent.futures import ThreadPoolExecutor
from dataclasses import replace
from pathlib import Path
import sqlite3
import subprocess
import sys
import tempfile
from threading import Barrier, Event
import unittest

from backend.standing_orders import (
    Approval, Change, Decision, Denied, Receipt, StandingOrders, State, Unavailable,
)


CHANGE = Change("request_A", "user_A", "bank_A", "grant_A", "acct_A", "order_A", "v1",
                500_000, 700_000, 1700)
PROOF = Approval("proof_A", CHANGE, "standing_order.amount.replace", 1000, 1600)
DONE = Receipt(CHANGE, "proof_A", Decision.APPLIED, "receipt_A", 700_000, "v2")
REFUSED = Receipt(CHANGE, "proof_A", Decision.REJECTED, "refusal_A")


class FakeAuthority:
    def __init__(self):
        self.proof = PROOF
        self.read = False

    def verified(self, approval_id):
        if isinstance(self.proof, Exception):
            raise self.proof
        return self.proof

    def may_query(self, change):
        return change == CHANGE and self.read


class FakeBank:
    institution = "bank_A"

    def __init__(self):
        self.sent = []
        self.lookups = []
        self.reply = None
        self.result = None

    def amend(self, proof):
        self.sent.append(proof)
        if isinstance(self.reply, Exception):
            raise self.reply
        return self.reply

    def lookup(self, change):
        self.lookups.append(change)
        if isinstance(self.result, Exception):
            raise self.result
        return self.result


class OrderTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name) / "amendments.sqlite"
        StandingOrders.initialize(self.path)
        self.auth, self.bank = FakeAuthority(), FakeBank()
        self.now = 1200
        self.service = self.reopen()
        self.key = (CHANGE.user_id, CHANGE.request_id)

    def reopen(self):
        return StandingOrders(self.path, authority=self.auth, bank=self.bank, clock=lambda: self.now)

    def approve(self):
        return self.service.approve(CHANGE.user_id, CHANGE, PROOF.approval_id)

    def test_disabled_without_both_integrations_and_explicit_approval(self):
        for options in ({}, {"bank": self.bank}, {"authority": self.auth}):
            with self.assertRaises(Denied):
                StandingOrders(self.path, clock=lambda: self.now, **options).approve("user_A", CHANGE, "proof_A")
        with self.assertRaises(Denied):
            self.service.execute(*self.key)
        self.auth.proof = None
        with self.assertRaises(Denied):
            self.approve()
        self.assertEqual([], self.bank.sent)

    def test_every_bound_field_and_scope_is_checked(self):
        fields = {
            "request_id": "request_B", "user_id": "user_B", "institution": "bank_B", "grant_id": "grant_B",
            "account": "acct_B", "order": "order_B", "revision": "v0", "old_krw": 1, "new_krw": 1, "deadline": 1800,
        }
        for key, value in fields.items():
            with self.subTest(key), self.assertRaises(Denied):
                self.service.approve("user_A", replace(CHANGE, **{key: value}), "proof_A")
        for invalid in (replace(PROOF, scope="standing_order.read"), replace(PROOF, approval_id="proof_B"),
                        replace(PROOF, issued_at=1201), replace(PROOF, expires_at=1200)):
            self.auth.proof = invalid
            with self.assertRaises(Denied):
                self.approve()
        for invalid in (0, -1, True, 1.0, "700000", 500_000, 2**63):
            with self.assertRaises(ValueError):
                replace(CHANGE, new_krw=invalid)
        for invalid in ("", "12345678901234", "two words", "value\n", "a" * 97):
            with self.assertRaises(ValueError):
                replace(CHANGE, account=invalid)
        self.assertEqual([], self.bank.sent)

    def test_approval_does_not_send_and_cross_user_is_denied(self):
        self.assertIs(self.approve(), State.APPROVED)
        self.assertEqual([], self.bank.sent)
        for operation in (self.service.execute, self.service.status, self.service.reconcile):
            with self.assertRaises(Denied):
                operation("user_B", CHANGE.request_id)
        self.assertEqual([], self.bank.sent)
        self.assertEqual([], self.bank.lookups)
        self.assertIs(self.reopen().status(*self.key), State.APPROVED)

    def test_success_once_and_old_revision_cannot_be_reopened(self):
        self.approve()
        self.bank.reply = DONE
        self.assertIs(self.service.execute(*self.key), State.APPLIED)
        self.assertIs(self.reopen().execute(*self.key), State.APPLIED)
        self.assertIs(self.reopen().reconcile(*self.key), State.APPLIED)
        self.assertEqual([], self.bank.lookups)
        self.assertEqual([PROOF], self.bank.sent)
        for change, reference in ((replace(CHANGE, request_id="request_B"), "proof_B"),
                                  (replace(CHANGE, request_id="request_C", revision="v2"), "proof_A"),
                                  (replace(CHANGE, revision="v2"), "proof_C")):
            self.auth.proof = replace(PROOF, change=change, approval_id=reference)
            with self.assertRaises(Denied):
                self.reopen().approve("user_A", change, reference)
        next_change = replace(CHANGE, request_id="request_D", revision="v2", old_krw=700_000, new_krw=600_000)
        self.auth.proof = replace(PROOF, change=next_change, approval_id="proof_D")
        self.assertIs(self.reopen().approve("user_A", next_change, "proof_D"), State.APPROVED)

    def test_expiry_boundary_persists_across_restart(self):
        self.approve()
        self.now = PROOF.expires_at
        self.assertIs(self.service.execute(*self.key), State.EXPIRED)
        self.now = 1200
        self.assertIs(self.reopen().execute(*self.key), State.EXPIRED)
        self.assertEqual([], self.bank.sent)

    def test_request_deadline_precedes_a_longer_grant(self):
        self.auth.proof = replace(PROOF, expires_at=2000)
        self.approve()
        self.now = CHANGE.deadline
        self.assertIs(self.service.execute(*self.key), State.EXPIRED)
        self.assertEqual([], self.bank.sent)

    def test_local_revocation_blocks_new_approvals_for_the_same_grant(self):
        self.approve()
        self.service.revoke("user_A", "bank_A", "grant_A")
        self.assertIs(self.reopen().execute(*self.key), State.REVOKED)
        other = replace(CHANGE, request_id="request_B")
        self.auth.proof = replace(PROOF, change=other, approval_id="proof_B")
        with self.assertRaises(Denied):
            self.reopen().approve("user_A", other, "proof_B")
        self.assertEqual([], self.bank.sent)

    def test_authority_outage_is_not_approval_and_changed_terms_stop_dispatch(self):
        self.approve()
        self.auth.proof = TimeoutError()
        with self.assertRaises(Unavailable):
            self.service.execute(*self.key)
        self.assertIs(self.reopen().status(*self.key), State.APPROVED)
        self.auth.proof = replace(PROOF, change=replace(CHANGE, new_krw=900_000))
        self.assertIs(self.service.execute(*self.key), State.REVOKED)
        self.assertEqual([], self.bank.sent)

    def test_revoke_during_verification_wins(self):
        self.approve()

        def withdraw(_):
            self.reopen().revoke("user_A", "bank_A", "grant_A")
            return PROOF

        self.auth.verified = withdraw
        self.assertIs(self.service.execute(*self.key), State.REVOKED)
        self.assertEqual([], self.bank.sent)

    def test_rejection_is_terminal_and_no_second_amendment_is_sent(self):
        self.approve()
        self.bank.reply = REFUSED
        self.assertIs(self.service.execute(*self.key), State.REJECTED)
        self.bank.reply = DONE
        self.assertIs(self.reopen().execute(*self.key), State.REJECTED)
        self.assertEqual([PROOF], self.bank.sent)

    def test_lost_response_and_revocation_require_separate_status_authority(self):
        self.approve()
        self.bank.reply = TimeoutError()
        self.assertIs(self.service.execute(*self.key), State.UNCERTAIN)
        self.service.revoke("user_A", "bank_A", "grant_A")
        self.now = 1800
        later = self.reopen()
        self.assertIs(later.execute(*self.key), State.UNCERTAIN)
        with self.assertRaises(Denied):
            later.reconcile(*self.key)
        self.assertEqual([], self.bank.lookups)
        self.auth.read = True
        for reply in (TimeoutError(), None):
            self.bank.result = reply
            self.assertIs(later.reconcile(*self.key), State.UNCERTAIN)
        self.bank.result = DONE
        self.assertIs(later.reconcile(*self.key), State.APPLIED)
        self.assertIs(self.reopen().status(*self.key), State.APPLIED)
        self.assertEqual([CHANGE] * 3, self.bank.lookups)
        self.assertEqual([PROOF], self.bank.sent)

    def test_malformed_or_foreign_receipts_are_never_final(self):
        self.approve()
        self.bank.reply = {"success": True}
        self.assertIs(self.service.execute(*self.key), State.UNCERTAIN)
        self.auth.read = True
        for incorrect in (True, "applied", object(), replace(DONE, decision="applied"),
                          replace(DONE, approval_id="proof_B"), replace(DONE, reference=""),
                          replace(DONE, change=replace(CHANGE, request_id="request_B")),
                          replace(DONE, change=replace(CHANGE, account="acct_B")),
                          replace(DONE, applied_krw=500_000), replace(DONE, applied_krw=700_000.0),
                          replace(DONE, new_revision="v1"), replace(DONE, new_revision=None),
                          replace(DONE, decision=Decision.REJECTED)):
            self.bank.result = incorrect
            self.assertIs(self.reopen().reconcile(*self.key), State.UNCERTAIN)
        self.bank.result = REFUSED
        self.assertIs(self.reopen().reconcile(*self.key), State.REJECTED)
        self.assertEqual([PROOF], self.bank.sent)

    def test_parallel_dispatch_and_new_request_cannot_duplicate_an_unresolved_change(self):
        self.approve()
        started, finish = Event(), Event()

        def block(proof):
            self.bank.sent.append(proof)
            started.set()
            finish.wait(5)
            return DONE

        self.bank.amend = block
        with ThreadPoolExecutor(max_workers=1) as pool:
            waiting = pool.submit(self.service.execute, *self.key)
            try:
                self.assertTrue(started.wait(5))
                self.assertIs(self.reopen().execute(*self.key), State.UNCERTAIN)
                other = replace(CHANGE, request_id="request_B")
                self.auth.proof = replace(PROOF, change=other, approval_id="proof_B")
                with self.assertRaises(Denied):
                    self.reopen().approve("user_A", other, "proof_B")
            finally:
                finish.set()
            self.assertIs(waiting.result(), State.APPLIED)
        self.assertEqual([PROOF], self.bank.sent)

    def test_process_exit_while_sending_preserves_uncertainty(self):
        self.approve()
        child = """
import os, sys
from backend.test_standing_orders import FakeAuthority, FakeBank, StandingOrders
bank = FakeBank()
bank.amend = lambda proof: os._exit(18)
StandingOrders(sys.argv[1], authority=FakeAuthority(), bank=bank, clock=lambda: 1200).execute("user_A", "request_A")
"""
        result = subprocess.run([sys.executable, "-B", "-c", child, str(self.path)],
                                cwd=Path(__file__).resolve().parents[1], timeout=10, check=False)
        self.assertEqual(18, result.returncode)
        self.assertIs(self.reopen().execute(*self.key), State.UNCERTAIN)
        self.assertEqual([], self.bank.sent)
        self.auth.read, self.bank.result = True, DONE
        self.assertIs(self.reopen().reconcile(*self.key), State.APPLIED)

    def test_lost_database_is_not_silently_reinitialized(self):
        self.approve()
        with self.assertRaises(FileExistsError):
            StandingOrders.initialize(self.path)
        self.path.rename(self.path.with_suffix(".moved"))
        with self.assertRaises(sqlite3.OperationalError):
            self.reopen().execute(*self.key)
        self.assertFalse(self.path.exists())
        self.assertEqual([], self.bank.sent)

    def test_two_workers_can_verify_but_only_one_can_claim(self):
        self.approve()
        ready = Barrier(2)

        def verify(_):
            ready.wait(timeout=5)
            return PROOF

        self.auth.verified = verify
        self.bank.reply = DONE
        with ThreadPoolExecutor(max_workers=2) as workers:
            calls = [workers.submit(self.reopen().execute, *self.key) for _ in range(2)]
            results = [task.result(timeout=10) for task in calls]
        self.assertIn(State.APPLIED, results)
        self.assertEqual([PROOF], self.bank.sent)
        self.assertIs(self.reopen().status(*self.key), State.APPLIED)

    def test_authority_becoming_invalid_or_a_different_bank_cannot_send(self):
        self.approve()
        self.bank.institution = "bank_B"
        with self.assertRaises(Denied):
            self.service.execute(*self.key)
        self.bank.institution = CHANGE.institution
        self.auth.proof = None
        self.assertIs(self.reopen().execute(*self.key), State.REVOKED)
        self.assertEqual([], self.bank.sent)

    def test_approval_expiring_while_being_rechecked_is_not_sent(self):
        self.approve()

        def verify(_):
            self.now = PROOF.expires_at
            return PROOF

        self.auth.verified = verify
        self.assertIs(self.service.execute(*self.key), State.EXPIRED)
        self.assertEqual([], self.bank.sent)

    def test_missing_or_wrong_read_permission_never_calls_lookup(self):
        self.approve()
        self.assertIs(self.service.execute(*self.key), State.UNCERTAIN)
        for invalid in (None, 1, "true"):
            self.auth.read = invalid
            with self.assertRaises(Denied):
                self.service.reconcile(*self.key)
        self.auth.read = True
        with self.assertRaises(Denied):
            self.service.reconcile("user_B", CHANGE.request_id)
        self.assertEqual([], self.bank.lookups)
        self.assertIs(self.service.status(*self.key), State.UNCERTAIN)
