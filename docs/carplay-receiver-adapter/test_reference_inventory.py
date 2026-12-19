"""Synthetic ZIP metadata tests; no actual reference archive or native assets."""
import hashlib
from pathlib import Path
import stat
import tempfile
import unittest
import warnings
import zipfile
from reference_inventory import REQUIRED, inspect_reference, pending

class ReferenceInventoryTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.path=Path(self.tmp.name)/"fixture.zip"
    def tearDown(self):
        self.tmp.cleanup()
    def digest(self):
        return hashlib.sha256(self.path.read_bytes()).hexdigest()
    def create(self,names):
        with zipfile.ZipFile(self.path,"w") as archive:
            for name in names:archive.writestr(name,b"fixture-only, never executed")
    def inspect(self):
        result=inspect_reference(self.path,self.digest(),authorized=True)
        self.assertFalse(result["native_enabled"])
        self.assertTrue(result["pending_evidence"])
        return result
    def test_default_pending(self):
        self.assertEqual(pending()["state"],"AWAITING_AUTHORIZED_REFERENCE")
        self.assertFalse(pending()["native_enabled"])
    def test_no_authorization_does_not_inspect(self):
        self.create(REQUIRED.values())
        self.assertEqual(inspect_reference(self.path,self.digest())["state"],"AWAITING_AUTHORIZED_REFERENCE")
    def test_complete_names_not_native_enable(self):
        self.create(REQUIRED.values())
        result=self.inspect()
        self.assertEqual(result["state"],"REFERENCE_MATCH_REVIEW_REQUIRED")
        self.assertEqual(set(result["slots"].values()),{"NAME_FOUND"})
    def test_wrong_hash(self):
        self.create(REQUIRED.values())
        result=inspect_reference(self.path,"0"*64,authorized=True)
        self.assertEqual(result["state"],"REFERENCE_HASH_MISMATCH")
        self.assertEqual(set(result["slots"].values()),{"NOT_INSPECTED"})
    def test_missing_slot(self):
        self.create([n for n in REQUIRED.values() if n!="cp_activation.py"])
        r=self.inspect()
        self.assertEqual(r["state"],"REFERENCE_MATCH_INCOMPLETE_INVENTORY")
        self.assertEqual(r["slots"]["receiver_activation"],"NOT_FOUND")
    def test_ambiguous_names(self):
        self.create([*REQUIRED.values(),"other/cp_activation.py"])
        r=self.inspect()
        self.assertEqual(r["slots"]["receiver_activation"],"AMBIGUOUS")
        self.assertEqual(r["state"],"REFERENCE_MATCH_INCOMPLETE_INVENTORY")
    def test_duplicate_and_case_collision(self):
        for names in (["cp_activation.py","CP_ACTIVATION.PY"],["same","same"]):
            with warnings.catch_warnings():
                warnings.simplefilter("ignore",UserWarning)
                self.create(names)
            self.assertEqual(self.inspect()["state"],"REFERENCE_UNREADABLE_OR_UNSUPPORTED")
    def test_bad_paths(self):
        for name in ("../escape","/absolute","C:/drive","a/../b","a\\b","a//b","a/./b"):
            self.create([name])
            self.assertEqual(self.inspect()["state"],"REFERENCE_UNREADABLE_OR_UNSUPPORTED")
    def test_symlink_entry(self):
        with zipfile.ZipFile(self.path,"w") as archive:
            link=zipfile.ZipInfo("cp_elf.py")
            link.create_system=3;link.external_attr=(stat.S_IFLNK|0o777)<<16
            archive.writestr(link,b"elsewhere")
        self.assertEqual(self.inspect()["state"],"REFERENCE_UNREADABLE_OR_UNSUPPORTED")
    def test_bad_zip_even_if_hash_matches(self):
        self.path.write_bytes(b"fixture not zip")
        self.assertEqual(self.inspect()["state"],"REFERENCE_UNREADABLE_OR_UNSUPPORTED")
    def test_missing_file(self):
        self.assertEqual(inspect_reference(self.path,"0"*64,authorized=True)["state"],"REFERENCE_UNREADABLE_OR_UNSUPPORTED")

if __name__=="__main__":unittest.main()
