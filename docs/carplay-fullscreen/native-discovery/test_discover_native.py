"""Synthetic classes and ZIPs, not supplier data or native execution."""
import io
import json
from pathlib import Path
import struct
import tempfile
import unittest
import warnings
import zipfile
import discover_native as d
import audit_usb19 as a
from test_audit_usb19 import sample

u2=lambda v:struct.pack('>H',v)
u4=lambda v:struct.pack('>I',v)
def utf(s):
    s=s.encode('ascii');return b'\x01'+u2(len(s))+s

def class_bytes(name='demo/CarPlayHost',owner='demo/CarPlayHost',member='requestViewArea',declared='getCanvasWidth'):
    # Minimal structurally valid constant pool and class metadata. No code,
    # never loaded/executed; symbolic method-ref is the subject of the test.
    pool=[utf(name),b'\x07'+u2(1),utf('java/lang/Object'),b'\x07'+u2(3),
          utf(owner),b'\x07'+u2(5),utf(member),utf('()V'),b'\x0c'+u2(7)+u2(8),
          b'\x0a'+u2(6)+u2(9),utf(declared),utf('()I'),
          utf('PRIVATE-CONSTANT-NOT-FOR-OUTPUT'),b'\x08'+u2(13)]
    return b'\xca\xfe\xba\xbe'+u2(0)+u2(52)+u2(len(pool)+1)+b''.join(pool)+u2(0x421)+u2(2)+u2(4)+u2(0)+u2(0)+u2(1)+u2(0x401)+u2(11)+u2(12)+u2(0)+u2(0)

def zip_bytes(entries):
    b=io.BytesIO()
    with zipfile.ZipFile(b,'w') as z:
        with warnings.catch_warnings():
            warnings.simplefilter('ignore',UserWarning)
            for k,v in (entries.items() if isinstance(entries,dict) else entries):z.writestr(k,v)
    return b.getvalue()

def reference():
    entries=sample()
    jar=zip_bytes({'demo/CarPlayHost.class':class_bytes()})
    package=json.loads(entries[a.PREFIX+'package.json'])
    manifest=json.loads(entries[a.BASE+'manifest.json'])
    props=['format=1','modules='+','.join(package['module_ids'])]
    for mod in manifest['modules']:
        entries[a.BASE+mod['jar']]=jar;mod['sha256']=a.sha(jar)
        id=mod['id'];props.extend([id+'.jar='+mod['jar'],id+'.sha256='+a.sha(jar)])
    entries[a.BASE+'loader.jar']=jar
    manifest['loader_sha256']=a.sha(jar);manifest['main_jar_sha256']=a.sha(jar)
    entries[a.BASE+'manifest.json']=json.dumps(manifest).encode()
    entries[a.BASE+'modules.properties']='\n'.join(props).encode()
    package['stock'].update({d.STOCK['main']:a.sha(jar),d.STOCK['viewhandler']:a.sha(jar),d.STOCK['receiver']:a.sha(b'\x7fELFtest')})
    package['files']={k:a.sha(entries[a.PREFIX+k]) for k in package['files']}
    entries[a.PREFIX+'package.json']=json.dumps(package).encode()
    return zip_bytes(entries),jar

class DiscoveryTest(unittest.TestCase):
    def test_typed_refs_and_declared_get(self):
        _,rows=d.parse_class(class_bytes())
        self.assertIn(('demo/CarPlayHost','requestViewArea','method-ref','()V'),rows)
        self.assertIn(('demo/CarPlayHost','getCanvasWidth','declared','()I'),rows)
    def test_truncated_class(self):
        with self.assertRaises(a.AuditError):d.parse_class(class_bytes()[:-1])
    def test_wrong_magic(self):
        with self.assertRaises(a.AuditError):d.parse_class(b'\x00'*20)
    def test_trailing_byte(self):
        with self.assertRaises(a.AuditError):d.parse_class(class_bytes()+b'x')
    def test_actual_operation_only_symbolic(self):
        self.assertEqual(['projection-area-operation'],d.classify('demo/CarPlay','demo/CarPlayHost','requestViewArea','method-ref'))
    def test_getter_is_not_operation(self):
        self.assertEqual(['projection-area-reference'],d.classify('demo/CarPlay','demo/CarPlayHost','getViewArea','declared'))
    def test_field_is_not_operation(self):
        self.assertEqual(['projection-area-reference'],d.classify('demo/CarPlay','demo/CarPlayHost','setCanvas','field-ref'))
    def test_generic_full_link_does_not_establish_protocol(self):
        self.assertEqual(['projection-identity-reference'],d.classify('demo/A','demo/SmartphoneIntegrationBaseService','isFullLinkActive','method-ref'))
    def test_graphics_projection_not_carplay(self):
        self.assertEqual([],d.classify('moi3/performance/VectorUI','de/vw/mib/graphics/ColorEffect','setModelViewProjectionMatrix','method-ref'))
    def test_generic_projection_lead_not_operation(self):
        self.assertEqual(['generic-projection-lead'],d.classify('demo/A','demo/ProjectionHost','resizeViewArea','method-ref'))
    def test_host_context_not_operation(self):
        self.assertEqual(['projection-area-context'],d.classify('demo/CarPlay','demo/Widget','setBounds','method-ref'))
    def test_desktop_menubar_not_projection(self):
        self.assertEqual(['native-bar-reference'],d.classify('demo/HomeScreen','demo/MenuBar','setTileList','declared'))
    def test_exit_touch_symbols_separate(self):
        self.assertEqual(['projection-exit-reference'],d.classify('demo/A','demo/CarPlay','requestExit','method-ref'))
        self.assertEqual(['projection-touch-reference'],d.classify('demo/A','demo/CarPlay','updateTouchMap','method-ref'))
    def test_private_string_not_reported(self):
        r=d.scan_jar(zip_bytes({'demo/CarPlayHost.class':class_bytes()}))
        self.assertNotIn('PRIVATE-CONSTANT',json.dumps(r));self.assertEqual(1,r['classes_parsed'])
    def test_path_disagreement_incomplete(self):
        r=d.scan_jar(zip_bytes({'mismatch.class':class_bytes()}));self.assertEqual((0,1),(r['classes_parsed'],r['classes_unparsed']))
    def test_zip_path_and_duplicates_rejected(self):
        for pairs in [[('../a.class',class_bytes())],[('a.class',class_bytes()),('a.class',class_bytes())]]:
            with self.subTest(pairs=len(pairs)),self.assertRaises(a.AuditError):d.scan_jar(zip_bytes(pairs))
    def test_symlink_rejected(self):
        with tempfile.TemporaryDirectory() as work:
            root=Path(work);p=root/'link';p.symlink_to(root/'other')
            with self.assertRaises(a.AuditError):d.hash_regular(p,root)
    def test_missing_stock_and_no_runtime_authorization(self):
        b,_=reference()
        with tempfile.TemporaryDirectory() as work:
            path=Path(work)/'ref.zip';path.write_bytes(b);r=d.inventory(path)
            self.assertEqual(17,len(r['overlay']));self.assertEqual({'MISSING'},{x['status'] for x in r['stock'].values()})
            self.assertFalse(r['native_resize_verified']);self.assertFalse(r['vehicle_test_allowed'])
    def test_matched_stock_still_no_native_permission(self):
        b,jar=reference()
        with tempfile.TemporaryDirectory() as work:
            root=Path(work);p=root/'ref.zip';p.write_bytes(b)
            for label,content in [('main',jar),('viewhandler',jar),('receiver',b'\x7fELFtest'),('dsi',jar),('osgi',jar)]:
                f=root/d.STOCK[label].lstrip('/');f.parent.mkdir(parents=True,exist_ok=True);f.write_bytes(content)
            r=d.inventory(p,root,{'dsi':a.sha(jar),'osgi':a.sha(jar)})
            self.assertEqual({'HASH_MATCH'},{x['status'] for x in r['stock'].values()})
            self.assertFalse(r['native_resize_verified']);self.assertFalse(r['native_return_verified']);self.assertFalse(r['vehicle_test_allowed'])
    def test_mismatch_and_untrusted_digest_not_scanned(self):
        b,jar=reference()
        with tempfile.TemporaryDirectory() as work:
            root=Path(work);p=root/'ref.zip';p.write_bytes(b)
            for label,content in [('main',b'wrong'),('dsi',jar)]:
                f=root/d.STOCK[label].lstrip('/');f.parent.mkdir(parents=True,exist_ok=True);f.write_bytes(content)
            r=d.inventory(p,root);self.assertEqual('HASH_MISMATCH',r['stock']['main']['status']);self.assertIsNone(r['stock']['main']['symbols'])
            self.assertEqual('NO_TRUSTED_DIGEST',r['stock']['dsi']['status']);self.assertIsNone(r['stock']['dsi']['symbols'])
    def test_invalid_external_digest_rejected(self):
        b,_=reference()
        with tempfile.TemporaryDirectory() as work:
            p=Path(work)/'ref.zip';p.write_bytes(b)
            for extra in ({'main':'a'*64},{'dsi':'bad'}):
                with self.assertRaises(a.AuditError):d.inventory(p,None,extra)
    def test_hash_match_invalid_elf_not_success(self):
        b,_=reference()
        with zipfile.ZipFile(io.BytesIO(b)) as z:entries={n:z.read(n) for n in z.namelist()}
        p=json.loads(entries[a.PREFIX+'package.json']);p['stock'][d.STOCK['receiver']]=a.sha(b'wrong format');entries[a.PREFIX+'package.json']=json.dumps(p).encode()
        with tempfile.TemporaryDirectory() as work:
            root=Path(work);path=root/'ref.zip';path.write_bytes(zip_bytes(entries));f=root/d.STOCK['receiver'].lstrip('/');f.parent.mkdir(parents=True);f.write_bytes(b'wrong format')
            self.assertEqual('INVALID_ELF',d.inventory(path,root)['stock']['receiver']['status'])

if __name__=='__main__':unittest.main(verbosity=2)
