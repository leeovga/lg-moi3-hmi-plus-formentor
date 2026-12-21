#!/usr/bin/env python3
"""Reviewer parser regressions, separate from actual Formentor export results."""
import tempfile
import unittest
from pathlib import Path
import zipfile
from review_exports import compare_report, review_export, AuditError

H="a"*64
EXPECTED={"a":H}
REPORT=f"CANDIDATE a.jar id=a\nACCEPTED a sha256={H}\n".encode()

class ReviewTests(unittest.TestCase):
    def compare(self,data):
        return compare_report(data,EXPECTED)
    def export(self,entries):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/"input.zip"
            with zipfile.ZipFile(p,"w") as z:
                for k,v in entries.items(): z.writestr(k,v)
            r=review_export(p,EXPECTED)
            self.assertFalse(r["runtime_verified"])
            self.assertFalse(r["carplay_resize_verified"])
            self.assertFalse(r["vehicle_test_allowed"])
            return r
    def test_exact(self):
        self.assertEqual(self.compare(REPORT)["state"],"REFERENCE_MATCH")
    def test_hash_mismatch(self):
        self.assertEqual(self.compare(REPORT.replace(H.encode(),b"b"*64))["state"],"REVIEW_REQUIRED")
    def test_rejection(self):
        self.assertEqual(self.compare(REPORT+b"REJECTED another: fail\n")["state"],"REVIEW_REQUIRED")
    def test_missing_accepted(self):
        self.assertEqual(self.compare(b"CANDIDATE a.jar id=a\n")["state"],"REVIEW_REQUIRED")
    def test_duplicate(self):
        with self.assertRaises(AuditError): self.compare(REPORT+REPORT)
    def test_acceptance_without_candidate(self):
        with self.assertRaises(AuditError): self.compare(REPORT.splitlines()[1])
    def test_unknown_text(self):
        with self.assertRaises(AuditError): self.compare(REPORT+b"CarPlay is live\n")
    def test_empty(self):
        r=self.export({"20261221-190000/discovery-report.txt":b""})
        self.assertEqual(r["state"],"NO_DISCOVERY_EVIDENCE")
        self.assertEqual(r["diagnostic_files"]["discovery-report.txt"],"EMPTY")
    def test_temp(self):
        self.assertEqual(self.export({"20261221-190000/.hmiplus-abc123":REPORT})["state"],"REFERENCE_MATCH")
    def test_ambiguous(self):
        self.assertEqual(self.export({"20261221-190000/.hmiplus-abc123":REPORT,
                                      "20261221-190000/discovery-report.txt":REPORT})["state"],"REJECTED")
    def test_unknown_temp(self):
        self.assertEqual(self.export({"20261221-190000/.hmiplus-abc123":b"unrelated log"})["state"],
                         "NO_DISCOVERY_EVIDENCE")
    def test_bad_path(self):
        self.assertEqual(self.export({"20261221-190000/../discovery-report.txt":REPORT})["state"],"REJECTED")
    def test_no_claim_from_supplied_status(self):
        r=self.export({"20261221-190000/status.properties":b"state=live\n"})
        self.assertEqual(r["state"],"NO_DISCOVERY_EVIDENCE")
    def test_oversize(self):
        self.assertEqual(self.export({"20261221-190000/discovery-report.txt":b"x"*65537})["state"],"REJECTED")
if __name__=="__main__": unittest.main(verbosity=2)
