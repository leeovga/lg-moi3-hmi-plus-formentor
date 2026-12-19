"""Synthetic local fixtures only. No proprietary inputs or ELF execution."""
import hashlib
import json
import os
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
import static_review as r

def elf(bits=64,machine=183,endianness=1,kind=3,flags=0):
    size=64 if bits==64 else 52
    value=bytearray(size);value[:7]=b"\x7fELF"+bytes((2 if bits==64 else 1,endianness,1))
    order="<" if endianness==1 else ">"
    struct.pack_into(order+"HHI",value,16,kind,machine,1)
    struct.pack_into(order+"I",value,48 if bits==64 else 36,flags)
    struct.pack_into(order+"H",value,52 if bits==64 else 40,size)
    return bytes(value)
class StaticReviewTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root=Path(self.temp.name)
        self.paths={role:self.root/role for role in r.ROLES}
        self.paths["main_jar"].write_bytes(b"synthetic jar bytes (not a real JAR)")
        self.paths["stock_receiver"].write_bytes(elf(32,40))
        for role in ("jvm_java","jvm_library"):self.paths[role].write_bytes(elf())
        self.manifest={"main_jar_sha256":self.hash("main_jar")}
        self.profile={"target":r.TARGET,"release":r.PROFILE_RELEASE,"stock_carplay_sha256":self.hash("stock_receiver"),
                      "firmware":{"test":"a"*64},"files":dict.fromkeys(r.RECEIVER_DECLARATIONS,"b"*64)}
        self.installed={"compatibility":{"native_variant":"1989","native_enabled":True},
                        "files":dict.fromkeys(r.INSTALLED_DECLARATIONS,"c"*64)}
        self.write_docs()
    def hash(self,role):return hashlib.sha256(self.paths[role].read_bytes()).hexdigest()
    def write_docs(self):
        for role in ("manifest","profile","installed"):
            self.paths[role].write_text(json.dumps(getattr(self,role)))
    def examine(self,state):
        v=r.review(self.paths,authorized=True)
        self.assertEqual(v["state"],state)
        self.assertIs(v["native_enabled"],False)
        self.assertTrue(v["pending"])
        return v["checks"]
    def test_pending_without_permission_does_not_read(self):
        with patch.object(r,"local_read",side_effect=AssertionError("read")):
            v=r.review(self.paths)
            self.assertEqual(v["state"],"AWAITING_AUTHORIZED_INPUTS")
            self.assertFalse(v["native_enabled"])
    def test_full_matching_static_review_still_blocked(self):
        v=self.examine("STATIC_REVIEW_REQUIRED")
        self.assertEqual(v["receiver_header_architecture"],"ARM")
        self.assertEqual(v["receiver_exact_abi"],"REVIEW_REQUIRED")
        self.assertEqual(v["jvm_library_aarch64_header"],"MATCH")
    def test_missing_every_role(self):
        for role in r.ROLES:
            with self.subTest(role=role):
                paths=dict(self.paths);paths.pop(role)
                v=r.review(paths,authorized=True)
                self.assertEqual(v["state"],"INCOMPLETE_INPUTS")
                self.assertFalse(v["native_enabled"])
    def test_unknown_roles(self):
        v=r.review(dict(self.paths,unexpected=self.root),authorized=True)
        self.assertEqual(v["state"],"INPUT_INVALID")
        self.assertFalse(v["native_enabled"])
    def test_main_hash_mismatch(self):
        self.paths["main_jar"].write_bytes(b"changed")
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["supplier_main_jar_sha256"],"MISMATCH")
    def test_profile_target_mismatch(self):
        self.profile["target"]="MOI3-LG-SE-1988";self.write_docs()
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["profile_target"],"MISMATCH")
    def test_profile_release_mismatch(self):
        self.profile["release"]="other";self.write_docs()
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["profile_release_declaration"],"MISMATCH")
    def test_missing_one_helper_declaration(self):
        self.profile["files"].pop("cp_elf.py");self.write_docs()
        self.examine("MISMATCH_OR_INVALID")
    def test_missing_one_installed_declaration(self):
        self.installed["files"].pop("cluster/carplay/runtime/carplay-receiver-profile.json");self.write_docs()
        self.examine("MISMATCH_OR_INVALID")
    def test_stock_hash_mismatch(self):
        self.paths["stock_receiver"].write_bytes(elf())
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["stock_receiver_sha256"],"MISMATCH")
    def test_bad_firmware_declarations(self):
        self.profile["firmware"]={"test":"bad"};self.write_docs()
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["profile_firmware_digest_declarations"],"MISMATCH")
    def test_empty_receiver_declarations(self):
        self.profile["files"]={};self.write_docs()
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["profile_receiver_digest_declarations"],"MISMATCH")
    def test_wrong_installed_variant(self):
        self.installed["compatibility"]["native_variant"]="1988";self.write_docs()
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["installed_1989_declaration"],"MISMATCH")
    def test_installed_native_flag_not_boolean(self):
        self.installed["compatibility"]["native_enabled"]="true";self.write_docs()
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["installed_1989_declaration"],"MISMATCH")
    def test_no_receiver_inventory(self):
        self.installed["files"]={"cluster/carplay/":"a"*64};self.write_docs()
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["installed_receiver_inventory_declared"],"MISMATCH")
    def test_duplicate_json_keys(self):
        self.paths["profile"].write_text('{"target":"a","target":"b"}')
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["profile"],"UNREADABLE_OR_INVALID")
    def test_non_object_and_nonfinite_metadata(self):
        for data in ("[]",'{"invalid":NaN}',"not json"):
            with self.subTest(data=data):
                self.paths["manifest"].write_text(data)
                self.assertEqual(self.examine("MISMATCH_OR_INVALID")["manifest"],"UNREADABLE_OR_INVALID")
    def test_invalid_unicode(self):
        self.paths["manifest"].write_bytes(b"\xff")
        self.examine("MISMATCH_OR_INVALID")
    def test_oversize_document(self):
        self.paths["profile"].write_bytes(b"{}"+b" "*(r.JSON_LIMIT))
        self.examine("MISMATCH_OR_INVALID")
    def test_file_bound(self):
        with patch.object(r,"BINARY_LIMIT",32):
            self.examine("MISMATCH_OR_INVALID")
    def test_symlink(self):
        self.paths["main_jar"].unlink();self.paths["main_jar"].symlink_to(self.paths["stock_receiver"])
        self.examine("MISMATCH_OR_INVALID")
    @unittest.skipUnless(hasattr(os,"mkfifo"),"POSIX only")
    def test_fifo_rejected_without_waiting(self):
        path=self.paths["stock_receiver"];path.unlink();os.mkfifo(path)
        self.examine("MISMATCH_OR_INVALID")
    def test_directory_rejected(self):
        path=self.paths["main_jar"];path.unlink();path.mkdir()
        self.examine("MISMATCH_OR_INVALID")
    def test_jvm_host_machine_mismatch(self):
        self.paths["jvm_java"].write_bytes(elf(machine=62))
        self.assertEqual(self.examine("MISMATCH_OR_INVALID")["jvm_java_aarch64_header"],"MISMATCH")
    def test_jvm_arm32_mismatch(self):
        self.paths["jvm_java"].write_bytes(elf(32,40))
        self.examine("MISMATCH_OR_INVALID")
    def test_jvm_wrong_endian(self):
        self.paths["jvm_java"].write_bytes(elf(endianness=2))
        self.examine("MISMATCH_OR_INVALID")
    def test_library_wrong_type(self):
        self.paths["jvm_library"].write_bytes(elf(kind=2))
        self.examine("MISMATCH_OR_INVALID")
    def test_bad_elf_headers(self):
        valid=elf()
        for data in (b"not an ELF",valid[:20],valid[:52]+b"\0\0"+valid[54:],valid[:6]+b"\0"+valid[7:],elf(kind=1)):
            with self.subTest(data=data):
                self.paths["jvm_java"].write_bytes(data)
                self.examine("MISMATCH_OR_INVALID")
    def test_receiver_aarch64_is_observation_not_proof(self):
        self.paths["stock_receiver"].write_bytes(elf())
        self.profile["stock_carplay_sha256"]=self.hash("stock_receiver");self.write_docs()
        self.assertEqual(self.examine("STATIC_REVIEW_REQUIRED")["receiver_header_architecture"],"AARCH64")
    def test_receiver_unknown_arch_not_assumed_jvm(self):
        self.paths["stock_receiver"].write_bytes(elf(machine=62))
        self.profile["stock_carplay_sha256"]=self.hash("stock_receiver");self.write_docs()
        self.assertEqual(self.examine("RECEIVER_ARCHITECTURE_UNRESOLVED")["receiver_header_architecture"],"OTHER")
    def test_no_path_or_digest_in_diagnostic(self):
        data=json.dumps(r.review(self.paths,authorized=True))
        self.assertNotIn(str(self.root),data);self.assertNotIn(self.hash("main_jar"),data)
if __name__=="__main__":unittest.main()
