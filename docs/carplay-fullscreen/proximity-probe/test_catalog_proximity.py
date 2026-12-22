#!/usr/bin/env python3
"""Synthetic catalog regressions: no vendor files or runtime required."""
import io
import unittest
import zipfile
from catalog_proximity import EXPECTED, CATALOG, parse_catalog, read_catalog, AuditError

def rows():
    return [[str(i), *key, typ, "fixture", "0", "0"]
            for i, (key, (_, typ)) in enumerate(EXPECTED.items())]

def data(items):
    return ("# data-monitor-catalog-v1\n" + "\n".join("\t".join(r) for r in items) + "\n").encode()

class CatalogTest(unittest.TestCase):
    def test_exact_declarations_never_authorize(self):
        r = parse_catalog(data(rows()))
        self.assertEqual(r["matched_declarations"], 6)
        self.assertFalse(r["vehicle_test_allowed"])
        self.assertFalse(r["runtime_binding_verified"])
        self.assertTrue(all(not d["upstream_logger_group_admission"] for d in r["declarations"].values()))
    def test_vehicle_flag_order_and_rsi_exclusion(self):
        r = rows()
        for row in r: row[8] = "1"
        out = parse_catalog(data(r))
        self.assertEqual(sum(d["upstream_logger_group_admission"] for d in out["declarations"].values()), 2)
        self.assertTrue(all(not d["provider"] for d in out["declarations"].values()))
    def test_duplicate_decl(self):
        r = rows()
        r.append(["different id", *r[0][1:]])
        with self.assertRaises(AuditError): parse_catalog(data(r))
    def test_duplicate_id(self):
        r = rows(); r[1][0] = r[0][0]
        with self.assertRaises(AuditError): parse_catalog(data(r))
    def test_missing_and_off_domain(self):
        r = rows(); r[0][2] = "unrelated"
        with self.assertRaises(AuditError): parse_catalog(data(r))
    def test_type_drift(self):
        r = rows(); r[0][6] = "boolean"
        with self.assertRaises(AuditError): parse_catalog(data(r))
    def test_bad_flag(self):
        r = rows(); r[0][9] = "unknown"
        with self.assertRaises(AuditError): parse_catalog(data(r))
    def test_truncated(self):
        with self.assertRaises(AuditError): parse_catalog(data(rows()[:-1]))
    def test_nested_zip(self):
        b = io.BytesIO()
        with zipfile.ZipFile(b, "w") as z: z.writestr(CATALOG, data(rows()))
        self.assertEqual(parse_catalog(read_catalog(b.getvalue()))["matched_declarations"], 6)
    def test_unsafe_jar(self):
        b = io.BytesIO()
        with zipfile.ZipFile(b, "w") as z:
            z.writestr(CATALOG, data(rows())); z.writestr("../outside", b"x")
        with self.assertRaises(AuditError): read_catalog(b.getvalue())

if __name__ == "__main__":
    unittest.main()
