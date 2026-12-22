#!/usr/bin/env python3
"""Synthetic regressions for exact RSI display/surface inventory."""
import unittest
from catalog_composition import EXPECTED, PREFIX, parse_composition, scan_composition
from audit_usb19 import AuditError
from test_discover_native import class_bytes, zip_bytes, utf

def rows():
    return [[str(i),*k,t,"fixture","0","0"] for i,(k,(_,t)) in enumerate(EXPECTED.items())]
def data(r):
    return ("# data-monitor-catalog-v1\n"+"\n".join("\t".join(x) for x in r)+"\n").encode()

class CompositionCatalogTest(unittest.TestCase):
    def test_exact_candidates_only(self):
        r=parse_composition(data(rows()))
        self.assertEqual(r["matched_declarations"],22)
        self.assertEqual(r["logger_group_admission_count"],0)
        self.assertFalse(r["surface_mapping_verified"]);self.assertFalse(r["priority_verified"]);self.assertFalse(r["vehicle_test_allowed"])
    def test_rsi_never_admitted_by_ordinary_sweep(self):
        r=rows()
        for row in r:row[8]="1"
        self.assertEqual(parse_composition(data(r))["logger_group_admission_count"],0)
    def test_wrong_namespace(self):
        r=rows();r[0][3]="fixture.GeneratedDisplay"
        with self.assertRaises(AuditError):parse_composition(data(r))
    def test_type_drift(self):
        r=rows();r[0][6]="boolean"
        with self.assertRaises(AuditError):parse_composition(data(r))
    def test_duplicate(self):
        r=rows();r.append(["other-id",*r[0][1:]])
        with self.assertRaises(AuditError):parse_composition(data(r))
    def test_incomplete(self):
        with self.assertRaises(AuditError):parse_composition(data(rows()[:-1]))
    def test_erased_typed_consumer(self):
        raw=class_bytes(name="fixture/Consumer",owner=(PREFIX+"GeneratedDisplay").replace(".","/"),member="getCurrentVisibleSurfaces")
        raw=raw.replace(utf("()V"),utf("()Ljava/util/List;"),1)
        r=scan_composition(zip_bytes({"fixture/Consumer.class":raw}))
        self.assertEqual(r["candidate_member_refs"],1);self.assertEqual(r["candidate_type_refs"],1)
    def test_no_invented_supplier_return_descriptor(self):
        raw=class_bytes(name="fixture/Consumer",owner=(PREFIX+"GeneratedRenderingSurface").replace(".","/"),member="getDisplay")
        raw=raw.replace(utf("()V"),utf("()Lfixture/Display;"),1)
        r=scan_composition(zip_bytes({"fixture/Consumer.class":raw}))
        self.assertEqual(r["candidate_member_refs"],0);self.assertEqual(r["candidate_name_only_refs"],1)
    def test_strings_are_not_definitions(self):
        r=scan_composition(zip_bytes({"fixture.txt":"getCurrentVisibleSurfaces"}))
        self.assertEqual(r["candidate_definitions"],0);self.assertEqual(r["candidate_member_refs"],0)
    def test_corrupt_class(self):
        with self.assertRaises(AuditError):scan_composition(zip_bytes({"Bad.class":b"bad"}))

if __name__=="__main__":unittest.main()
