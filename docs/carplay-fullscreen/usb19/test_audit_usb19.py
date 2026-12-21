"""Synthetic archives only; no native execution or proprietary fixtures."""
import io
import json
import stat
import unittest
import warnings
import zipfile
import audit_usb19 as a

def sample():
    ids = sorted(a.REQUIRED_MODULES)
    package = {}
    manifest = {"release":a.RELEASE,"java_class_version":52,"main_jar_sha256":"a"*64,"modules":[]}
    props = ["format=1","modules="+",".join(ids)]
    for name in ids:
        jar = "modules/"+name+".jar"
        path = "system/hmi/"+jar
        package[path] = ("synthetic-"+name).encode()
        digest = a.sha(package[path])
        manifest["modules"].append({"id":name,"jar":jar,"sha256":digest})
        props.extend([name+".jar="+jar,name+".sha256="+digest])
    package["system/hmi/loader.jar"] = b"synthetic loader"
    manifest["loader_sha256"]=a.sha(package["system/hmi/loader.jar"])
    package["system/hmi/manifest.json"] = json.dumps(manifest).encode()
    package["system/hmi/modules.properties"] = "\n".join(props).encode()
    for i in range(40-len(package)):
        package["misc/file"+str(i)]=str(i).encode()
    p={"release":a.RELEASE,"firmware":a.HMI,"supported_firmware":[a.HMI],
       "module_ids":ids,"stock":{a.MAIN:"a"*64},
       "files":{k:a.sha(v) for k,v in package.items()}}
    result={a.PREFIX+k:v for k,v in package.items()}
    result[a.PREFIX+"package.json"]=json.dumps(p).encode()
    return result

def make_zip(entries):
    buf=io.BytesIO()
    with zipfile.ZipFile(buf,"w") as z:
        with warnings.catch_warnings():
            warnings.simplefilter("ignore",UserWarning)
            for name,data in (entries.items() if isinstance(entries,dict) else entries):
                z.writestr(name,data)
    buf.seek(0)
    return zipfile.ZipFile(buf)

def edited(entries,name,fn):
    d=json.loads(entries[name]);fn(d);entries[name]=json.dumps(d).encode()

def revise_hash(entries,name):
    edited(entries,a.PREFIX+"package.json",
           lambda p:p["files"].update({name.removeprefix(a.PREFIX):a.sha(entries[name])}))

class AuditTest(unittest.TestCase):
    def validate(self, entries):
        with make_zip(entries) as z:
            return a.validate_reference(a.Archive(z))

    def test_matched_reference_still_no_runtime_proof(self):
        r=self.validate(sample())
        self.assertEqual((40,16),(r["payload_matches"],r["modules_matches"]))
        self.assertFalse(r["author_authenticity_verified"])
        self.assertFalse(r["actual_vehicle_runtime_verified"])
    def test_mac_metadata_ignored(self):
        s=sample();s["__MACOSX/._HMI+"]=b"metadata";s["HMI+/._package.json"]=b"metadata"
        self.assertEqual(40,self.validate(s)["payload_matches"])
    def test_missing_payload(self):
        s=sample();del s[a.BASE+"loader.jar"]
        with self.assertRaisesRegex(a.AuditError,"required member missing"):self.validate(s)
    def test_corrupted_payload(self):
        s=sample();s[a.BASE+"loader.jar"]+=b"tamper"
        with self.assertRaisesRegex(a.AuditError,"payload hash mismatch"):self.validate(s)
    def test_no_extra_module(self):
        s=sample();s[a.BASE+"modules/foreign.jar"]=b"unknown"
        with self.assertRaisesRegex(a.AuditError,"unexpected/missing module"):self.validate(s)
    def test_duplicate_payload(self):
        s=sample();pairs=list(s.items())+[(a.PREFIX+"package.json",b"again")]
        with self.assertRaisesRegex(a.AuditError,"duplicate payload"):self.validate(pairs)
    def test_path_traversal(self):
        s=sample();s["HMI+/../bad"]=b"bad"
        with self.assertRaisesRegex(a.AuditError,"unsafe archive"):self.validate(s)
    def test_path_backslash(self):
        s=sample();s["HMI+\\bad"]=b"bad"
        with self.assertRaisesRegex(a.AuditError,"unsafe archive"):self.validate(s)
    def test_absolute(self):
        s=sample();s["/bad"]=b"bad"
        with self.assertRaisesRegex(a.AuditError,"unsafe archive"):self.validate(s)
    def test_symlink(self):
        sym=zipfile.ZipInfo("HMI+/bad");sym.create_system=3;sym.external_attr=(stat.S_IFLNK|0o777)<<16
        with self.assertRaisesRegex(a.AuditError,"symbolic link"):self.validate(list(sample().items())+[(sym,b"elsewhere")])
    def test_release_mismatch(self):
        s=sample();edited(s,a.PREFIX+"package.json",lambda p:p.update(release="other"))
        with self.assertRaisesRegex(a.AuditError,"not USB19"):self.validate(s)
    def test_hmi_mismatch(self):
        s=sample();edited(s,a.PREFIX+"package.json",lambda p:p.update(firmware="other"))
        with self.assertRaisesRegex(a.AuditError,"HMI mismatch"):self.validate(s)
    def test_main_hash_disagreement(self):
        s=sample();edited(s,a.PREFIX+"package.json",lambda p:p["stock"].update({a.MAIN:"b"*64}))
        with self.assertRaisesRegex(a.AuditError,"stock main hash disagreement"):self.validate(s)
    def test_module_order_mismatch(self):
        s=sample();edited(s,a.PREFIX+"package.json",lambda p:p["module_ids"].reverse())
        with self.assertRaisesRegex(a.AuditError,"module order mismatch"):self.validate(s)
    def test_java_target_mismatch(self):
        s=sample();edited(s,a.BASE+"manifest.json",lambda p:p.update(java_class_version=61))
        revise_hash(s,a.BASE+"manifest.json")
        with self.assertRaisesRegex(a.AuditError,"Java target mismatch"):self.validate(s)
    def test_duplicate_module_info(self):
        s=sample();n=a.BASE+"modules.properties";s[n]+=b"\nformat=1"
        revise_hash(s,n)
        with self.assertRaisesRegex(a.AuditError,"duplicate module property"):self.validate(s)
    def test_duplicate_json_key(self):
        s=sample();n=a.PREFIX+"package.json";s[n]=s[n].replace(b'{"release":',b'{"release":"duplicate","release":',1)
        with self.assertRaisesRegex(a.AuditError,"duplicate JSON key"):self.validate(s)
    def test_static_inspection_unknown_when_no_symbols(self):
        self.assertFalse(any(a.inspect_symbols("","","","").values()))
    def test_static_dimension_not_found_by_loose_substring(self):
        s="  public int getLayoutCarplayCanvasDimensionWidth();\n    getCurrentSkinId:\n    String Layout.Carplay.Canvas_Dimension.width\n    String 8000\n    readFromInfoFile:\n    Integer.parseInt:\n"
        self.assertFalse(a.inspect_symbols(s,"","","")["carplay_config_width_getter"])
    def test_full_link_reference_is_generic_only(self):
        r=a.inspect_symbols("","","SmartphoneIntegrationBaseService.isFullLinkActive:()Z","")
        self.assertTrue(r["full_link_generic_reference"])
        self.assertNotIn("carplay_active",r)
    def test_no_false_sensor_proof_without_default_and_method(self):
        self.assertFalse(a.inspect_symbols("","sipush 1647\n17: iconst_0\n18: invokeinterface GlobalAslDatapool.getBoolean:(IZ)Z","","")["proximity_1647_read_with_false_default"])

if __name__=="__main__":
    unittest.main(verbosity=2)
