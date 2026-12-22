#!/usr/bin/env python3
"""Synthetic catalog regressions. No vehicle files or provider code required."""
import io
import unittest
import zipfile
from catalog_projection import EXPECTED, parse_projection, scan_overlay
from audit_usb19 import AuditError
from test_discover_native import class_bytes, zip_bytes, utf

def rows():
    return [[str(i),*key,typ,"fixture","0","1" if key[0]=="ASL client API" else "0"]
            for i,(key,(_,typ)) in enumerate(EXPECTED.items())]
def data(items):
    return ("# data-monitor-catalog-v1\n"+"\n".join("\t".join(r) for r in items)+"\n").encode()

class ProjectionCatalogTest(unittest.TestCase):
    def test_exact_candidates_only(self):
        r=parse_projection(data(rows()))
        self.assertEqual(r["matched_declarations"],26)
        self.assertEqual(r["logger_group_admission_count"],0)
        self.assertFalse(r["native_resize_verified"]);self.assertFalse(r["vehicle_test_allowed"])
    def test_same_member_wrong_owner(self):
        r=rows();r[0][3]="fixture.WrongListener"
        with self.assertRaises(AuditError):parse_projection(data(r))
    def test_drift(self):
        r=rows();r[0][6]="int width"
        with self.assertRaises(AuditError):parse_projection(data(r))
    def test_duplicate(self):
        r=rows();r.append(["different-id",*r[0][1:]])
        with self.assertRaises(AuditError):parse_projection(data(r))
    def test_wrong_flags(self):
        r=rows();r[0][8]="unknown"
        with self.assertRaises(AuditError):parse_projection(data(r))
    def test_incomplete(self):
        with self.assertRaises(AuditError):parse_projection(data(rows()[:-1]))
    def test_empty_jar_no_consumer_claim(self):
        b=io.BytesIO()
        with zipfile.ZipFile(b,"w") as z:z.writestr("fixture.txt","getIsCarPlayProjectionVisible")
        r=scan_overlay(b.getvalue())
        self.assertEqual(r["classes"],0);self.assertEqual(r["candidate_member_refs"],0)
    def test_exact_typed_consumer(self):
        raw=class_bytes(name="fixture/Consumer",owner="org/dsi/ifc/carplay/DSICarplayListener",
                        member="updateStreamParameters")
        raw=raw.replace(utf("()V"),utf("(IIIIIII)V"),1)
        r=scan_overlay(zip_bytes({"fixture/Consumer.class":raw}))
        self.assertEqual(r["candidate_member_refs"],1)
        self.assertEqual(r["candidate_name_only_refs"],0)
        self.assertEqual(r["candidate_type_refs"],1)
    def test_mismatched_ref_not_exact(self):
        raw=class_bytes(name="fixture/Consumer",owner="org/dsi/ifc/carplay/DSICarplayListener",
                        member="updateStreamParameters")
        r=scan_overlay(zip_bytes({"fixture/Consumer.class":raw}))
        self.assertEqual(r["candidate_member_refs"],0)
        self.assertEqual(r["candidate_name_only_refs"],1)
    def test_unsafe_jar(self):
        b=io.BytesIO()
        with zipfile.ZipFile(b,"w") as z:z.writestr("../outside","bad")
        with self.assertRaises(AuditError):scan_overlay(b.getvalue())
    def test_corrupt_class_reject(self):
        b=io.BytesIO()
        with zipfile.ZipFile(b,"w") as z:z.writestr("Fake.class","bad")
        with self.assertRaises(AuditError):scan_overlay(b.getvalue())

if __name__=="__main__":unittest.main()
