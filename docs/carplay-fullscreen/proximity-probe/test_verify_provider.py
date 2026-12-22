"""Synthetic-only tests for the provider preflight, never stock HMI execution."""
import ast
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import warnings
import zipfile
import verify_provider as v
from test_discover_native import reference
from audit_usb19 import sha, AuditError, BASE, PREFIX, MAIN


def zip_bytes(pairs):
    out=io.BytesIO()
    with zipfile.ZipFile(out,'w') as archive:
        with warnings.catch_warnings():
            warnings.simplefilter('ignore',UserWarning)
            for name,data in pairs:archive.writestr(name,data)
    return out.getvalue()


def synthetic_supplier(property_value=1647, remove_getter=False):
    # Read the deliberately synthetic test signatures, without running the script.
    tree=ast.parse((v.ROOT/'test-probe.py').read_text(encoding='utf-8'))
    fixtures=next(ast.literal_eval(n.value) for n in tree.body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='fixtures' for t in n.targets))
    with tempfile.TemporaryDirectory() as name:
        root=Path(name);out=root/'out';out.mkdir();sources=[]
        for path,body in fixtures.items():
            if 'ASLSystemPropertyManager' in path:body=body.replace('=1647','='+str(property_value))
            if remove_getter and 'GlobalAslDatapool.java' in path:body=body.replace('boolean getBoolean(int id, boolean fallback);','')
            f=root/path;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(body,encoding='utf-8');sources.append(str(f))
        args=['-proc:none','-d',str(out)]+sources
        p=subprocess.run(v.javac_command()+['--release','8']+args,capture_output=True,text=True,env=v.compiler_env(),timeout=60)
        if p.returncode and ('invalid flag: --release' in p.stderr or 'release version 8 not supported' in p.stderr):
            p=subprocess.run(v.javac_command()+['-source','8','-target','8']+args,capture_output=True,text=True,env=v.compiler_env(),timeout=60)
        if p.returncode:raise AssertionError(p.stderr)
        return zip_bytes([(x.relative_to(out).as_posix(),x.read_bytes()) for x in out.rglob('*.class')])


def reference_with_main(jar):
    blob,_=reference()
    with zipfile.ZipFile(io.BytesIO(blob)) as archive:entries={n:archive.read(n) for n in archive.namelist()}
    manifest=json.loads(entries[BASE+'manifest.json']);manifest['main_jar_sha256']=sha(jar)
    entries[BASE+'manifest.json']=json.dumps(manifest).encode()
    package=json.loads(entries[PREFIX+'package.json']);package['stock'][MAIN]=sha(jar)
    package['files']['system/hmi/manifest.json']=sha(entries[BASE+'manifest.json'])
    entries[PREFIX+'package.json']=json.dumps(package).encode()
    return zip_bytes(entries.items())


class ProviderTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):cls.good=synthetic_supplier()
    def test_exact_types_present_in_synthetic_jar(self):
        r=v.inspect_jar(self.good)
        self.assertEqual(set(r['required_definitions']),v.EXPECTED_CLASSES)
        self.assertEqual(0,r['classes_unparsed']);self.assertFalse(r['service_registration_verified'])
    def test_compiler_checks_exact_consumer_refs(self):
        r=v.compile_sources([self.good]);self.assertEqual('COMPILED_ABI_MATCH',r['status']);self.assertTrue(r['property_constant_verified']);self.assertEqual(52,r['java_class_major'])
    def test_wrong_property_constant_rejected(self):
        self.assertEqual('COMPILE_FAILED',v.compile_sources([synthetic_supplier(1648)])['status'])
    def test_missing_getter_rejected(self):
        self.assertEqual('COMPILE_FAILED',v.compile_sources([synthetic_supplier(remove_getter=True)])['status'])
    def test_unsafe_jar_rejected(self):
        for pairs in [[('../escape',b'x')],[('a',b'x'),('a',b'y')],[('META-INF/MANIFEST.MF',b'Manifest-Version: 1.0\nClass-Path: ../other.jar\n')],[('META-INF/MANIFEST.MF',b'Manifest-Version: 1.0\nMulti-Release: true\n')]]:
            with self.subTest(pairs=len(pairs)),self.assertRaises(AuditError):v.inspect_jar(zip_bytes(pairs))
    def test_wrong_pinned_reference_rejected(self):
        b,_=reference()
        with tempfile.TemporaryDirectory() as name:
            p=Path(name)/'synthetic.zip';p.write_bytes(b)
            with self.assertRaises(AuditError):v.verify(p)
    def test_missing_input_blocks_compilation(self):
        b,jar=reference()
        with tempfile.TemporaryDirectory() as name,patch.object(v,'USB19_MAIN_SHA256',sha(jar)),patch.object(v,'compile_sources') as compile_mock:
            root=Path(name);p=root/'synthetic.zip';p.write_bytes(b);r=v.verify(p,root,compile_requested=True)
            compile_mock.assert_not_called();self.assertEqual('BLOCKED_INPUT',r['compile']['status']);self.assertFalse(r['vehicle_test_allowed'])
    def test_hash_mismatch_not_scanned(self):
        b,jar=reference()
        with tempfile.TemporaryDirectory() as name,patch.object(v,'USB19_MAIN_SHA256',sha(jar)),patch.object(v,'inspect_jar') as scan:
            root=Path(name);p=root/'synthetic.zip';p.write_bytes(b);f=root/v.STOCK['main'].lstrip('/');f.parent.mkdir(parents=True);f.write_bytes(b'wrong')
            r=v.verify(p,root,compile_requested=True);scan.assert_not_called();self.assertEqual('HASH_MISMATCH',r['provider']['main']['status'])
    def test_stock_without_exact_types_never_compiles(self):
        b,jar=reference()
        with tempfile.TemporaryDirectory() as name,patch.object(v,'USB19_MAIN_SHA256',sha(jar)),patch.object(v,'compile_sources') as compile_mock:
            root=Path(name);p=root/'synthetic.zip';p.write_bytes(b);f=root/v.STOCK['main'].lstrip('/');f.parent.mkdir(parents=True);f.write_bytes(jar)
            r=v.verify(p,root,compile_requested=True);compile_mock.assert_not_called();self.assertEqual('REQUIRED_TYPES_MISSING',r['provider']['main']['status']);self.assertFalse(r['runtime_binding_verified'])
    def test_untrusted_osgi_ignored(self):
        b,jar=reference()
        with tempfile.TemporaryDirectory() as name,patch.object(v,'USB19_MAIN_SHA256',sha(jar)),patch.object(v,'inspect_jar') as scan:
            root=Path(name);p=root/'synthetic.zip';p.write_bytes(b);f=root/v.STOCK['osgi'].lstrip('/');f.parent.mkdir(parents=True);f.write_bytes(jar)
            r=v.verify(p,root);scan.assert_not_called();self.assertEqual('NO_TRUSTED_DIGEST',r['provider']['osgi']['status'])
    def test_end_to_end_synthetic_verified_compile_still_blocks_runtime(self):
        blob=reference_with_main(self.good)
        with tempfile.TemporaryDirectory() as name,patch.object(v,'USB19_MAIN_SHA256',sha(self.good)):
            root=Path(name);p=root/'synthetic.zip';p.write_bytes(blob);f=root/v.STOCK['main'].lstrip('/');f.parent.mkdir(parents=True);f.write_bytes(self.good)
            r=v.verify(p,root,compile_requested=True)
            self.assertEqual('COMPILED_ABI_MATCH',r['compile']['status']);self.assertFalse(r['runtime_binding_verified']);self.assertFalse(r['vehicle_test_allowed'])
    def test_explicit_extra_missing_or_duplicate_blocks_compile(self):
        blob=reference_with_main(self.good)
        with tempfile.TemporaryDirectory() as name,patch.object(v,'USB19_MAIN_SHA256',sha(self.good)),patch.object(v,'compile_sources') as compile_mock:
            root=Path(name);p=root/'synthetic.zip';p.write_bytes(blob);f=root/v.STOCK['main'].lstrip('/');f.parent.mkdir(parents=True);f.write_bytes(self.good)
            r=v.verify(p,root,{'osgi':sha(self.good)},True);self.assertEqual('BLOCKED_INPUT',r['compile']['status']);compile_mock.assert_not_called()
            f=root/v.STOCK['osgi'].lstrip('/');f.parent.mkdir(parents=True);f.write_bytes(self.good)
            r=v.verify(p,root,{'osgi':sha(self.good)},True);self.assertEqual('DUPLICATE_PROVIDER_TYPES',r['provider']['osgi']['status']);compile_mock.assert_not_called()
    def test_absence_and_symbolic_scan_do_not_grant_runtime(self):
        b,jar=reference()
        with tempfile.TemporaryDirectory() as name,patch.object(v,'USB19_MAIN_SHA256',sha(jar)):
            p=Path(name)/'synthetic.zip';p.write_bytes(b);r=v.verify(p)
            for k in ('runtime_binding_verified','service_lifetime_verified','arm_runtime_verified','vehicle_test_allowed','native_resize_verified'):self.assertFalse(r[k])

if __name__=='__main__':unittest.main(verbosity=2)
