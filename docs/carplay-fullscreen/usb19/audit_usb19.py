#!/usr/bin/env python3
"""Read-only USB19 reference audit. Never executes supplied code or writes a vehicle."""
import argparse
import hashlib
import json
import re
import shutil
import stat
import subprocess
import tempfile
import zipfile
from pathlib import Path, PurePosixPath

RELEASE = "20261204-usb19"
HMI = "H42.325.153"
PREFIX = "HMI+/"
BASE = PREFIX + "system/hmi/"
MAIN = "/vw/hmi/jar/MIBHMI-STD-H42.325.153-bin.jar"
REQUIRED_MODULES = frozenset(
    "hmi-i18n performance tyres temperatures sport-dials offroad-dials energy vehicle "
    "tile-runtime tile-extender datamonitor sportmonitor offroadmonitor ambient-rgb "
    "expert-settings lifecycle-sound".split()
)
MAX_MEMBER = 25 * 1024 * 1024
MAX_TOTAL = 128 * 1024 * 1024
MAX_ENTRIES = 1600
HEX = re.compile(r"[a-f0-9]{64}\Z")
DEPENDENCIES = (MAIN.rsplit("/", 1)[-1], "MIBHMI-DSI.jar", "osgi.jar",
                "viewhandler.jar", "libreceiver-lib.so")

class AuditError(ValueError):
    pass

def need(ok, message):
    if not ok:
        raise AuditError(message)

def sha(data):
    return hashlib.sha256(data).hexdigest()

def is_hash(v):
    return isinstance(v, str) and HEX.fullmatch(v) is not None

def canonical(n):
    return (isinstance(n, str) and n and not n.startswith("/") and "\\" not in n
            and all(s not in ("", ".", "..") for s in n.split("/")))

def metadata(n):
    # AppleDouble and Finder-only files are not release payloads.
    return n.startswith("__MACOSX/") or any(p.startswith("._") or p == ".DS_Store"
                                           for p in n.split("/"))

class Archive:
    """Bounded, in-memory member reads. No extractall or external installer."""
    def __init__(self, z):
        self.z = z
        self.members = {}
        entries = z.infolist()
        need(len(entries) <= MAX_ENTRIES, "archive entry limit")
        need(sum(i.file_size for i in entries) <= MAX_TOTAL, "archive total size limit")
        for i in entries:
            n = i.filename.rstrip("/")
            need(canonical(n), "unsafe archive pathname")
            if metadata(n):
                continue
            need(not stat.S_ISLNK(i.external_attr >> 16), "symbolic link in archive")
            if i.is_dir():
                continue
            need(i.file_size <= MAX_MEMBER, "member size limit")
            need(n not in self.members, "duplicate payload member")
            need(not i.flag_bits & 1, "encrypted member")
            self.members[n] = i

    def read(self, n):
        need(n in self.members, "required member missing: " + n)
        return self.z.read(self.members[n])

    def json(self, n):
        def unique(pairs):
            obj = {}
            for k, v in pairs:
                need(k not in obj, "duplicate JSON key")
                obj[k] = v
            return obj
        return json.loads(self.read(n).decode("utf-8"), object_pairs_hook=unique)

def properties(data):
    out = {}
    for line in data.decode("utf-8").splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        need("=" in line, "malformed module properties")
        k, v = line.split("=", 1)
        need(k not in out, "duplicate module property")
        out[k] = v
    return out

def validate_reference(a):
    p, m = a.json(PREFIX+"package.json"), a.json(BASE+"manifest.json")
    need(isinstance(p, dict) and isinstance(m, dict), "manifest shape")
    need(p.get("release") == RELEASE and m.get("release") == RELEASE, "not USB19")
    need(p.get("firmware") == HMI and p.get("supported_firmware") == [HMI], "HMI mismatch")
    need(m.get("java_class_version") == 52, "Java target mismatch")
    expected = m.get("main_jar_sha256")
    need(is_hash(expected) and p.get("stock", {}).get(MAIN) == expected, "stock main hash disagreement")
    files = p.get("files")
    need(isinstance(files, dict) and len(files) == 40, "USB19 payload inventory size")
    for n, digest in files.items():
        need(canonical(n) and not metadata(n) and is_hash(digest), "invalid payload inventory")
        need(sha(a.read(PREFIX+n)) == digest, "payload hash mismatch: "+n)
    for n in ("system/hmi/manifest.json", "system/hmi/modules.properties", "system/hmi/loader.jar"):
        need(n in files, "uncovered core payload: "+n)
    need(sha(a.read(BASE+"loader.jar")) == m.get("loader_sha256"), "loader hash disagreement")
    mods = m.get("modules")
    need(isinstance(mods, list) and len(mods) == 16, "module inventory size")
    ids = [x.get("id") for x in mods]
    need(set(ids) == REQUIRED_MODULES and len(set(ids)) == len(ids), "module identity mismatch")
    need(p.get("module_ids") == ids, "package module order mismatch")
    props = properties(a.read(BASE+"modules.properties"))
    need(props.get("modules") == ",".join(ids) and props.get("format") == "1", "module properties order mismatch")
    for entry in mods:
        module = entry["id"]
        jar = "modules/"+module+".jar"
        need(entry.get("jar")==jar and props.get(module+".jar")==jar, "JAR path mismatch")
        digest = entry.get("sha256")
        need(is_hash(digest) and props.get(module+".sha256")==digest
             and files.get("system/hmi/"+jar)==digest, "module manifest hash disagreement")
    actual_jars = {n for n in a.members if n.startswith(BASE+"modules/") and n.endswith(".jar")}
    need(actual_jars == {BASE+"modules/"+x+".jar" for x in ids}, "unexpected/missing module")
    return {"release": RELEASE, "hmi": HMI, "payload_matches": len(files), "modules_matches": len(ids),
            "author_authenticity_verified": False, "actual_vehicle_runtime_verified": False}

def javap_cmd():
    path = shutil.which("javap")
    if path:
        return [path]
    java = shutil.which("java")
    return [java, "-m", "jdk.jdeps/com.sun.tools.javap.Main"] if java else None

def disassemble(a, module, class_name, directory, command):
    # Only the three explicitly selected JARs are copied to a temporary dir;
    # javap reads their bytecode without loading or running their classes.
    path = Path(directory)/(module+".jar")
    if not path.exists():
        path.write_bytes(a.read(BASE+"modules/"+module+".jar"))
    result = subprocess.run(command+["-c","-p","-classpath",str(path),class_name],
                            capture_output=True, text=True, timeout=15, check=False)
    need(result.returncode == 0, "javap failed on reference class")
    return result.stdout

def method(text, name):
    lines = text.splitlines()
    for i, line in enumerate(lines):
        if line.startswith("  ") and not line.startswith("   ") and re.search(r"\b"+re.escape(name)+r"\(", line):
            end = i+1
            while end < len(lines) and (not lines[end].strip() or lines[end].startswith("   ")):
                end += 1
            return "\n".join(lines[i:end])
    return ""

def inspect_symbols(config, sensor, full_link, sidebar):
    def reads_dimension(name, key, default):
        block = method(config, name)
        return (all(s in block for s in ("getCurrentSkinId:", "readFromInfoFile:", "Integer.parseInt:"))
                and re.search(r"String "+re.escape(key)+r"\s*$",block,re.M) is not None
                and re.search(r"String "+re.escape(default)+r"\s*$",block,re.M) is not None)
    config_width = reads_dimension("getLayoutCarplayCanvasDimensionWidth",
                                  "Layout.Carplay.Canvas_Dimension.width","800")
    config_height = reads_dimension("getLayoutCarplayCanvasDimensionHeight",
                                   "Layout.Carplay.Canvas_Dimension.height","480")
    info = method(config,"readFromInfoFile")
    sensor_read = method(sensor, "updateProximityVisibility")
    raw = re.search(r"sipush\s+1647\s*\n\s*\d+: iconst_0\s*\n[^\n]*GlobalAslDatapool.getBoolean:\(IZ\)Z",
                    sensor_read) is not None
    subscribed = bool(re.search(r"sipush\s+1647[\s\S]{0,300}GlobalAslDatapool.registerObserver:", sensor))
    unsubscribed = bool(re.search(r"sipush\s+1647[\s\S]{0,300}GlobalAslDatapool.unregisterObserver:", sensor))
    return {
        "proximity_1647_read_with_false_default": raw,
        "proximity_1647_observer_lifecycle": subscribed and unsubscribed,
        "full_link_generic_reference": "SmartphoneIntegrationBaseService.isFullLinkActive:()Z" in full_link,
        "carplay_config_width_getter": config_width,
        "carplay_config_height_getter": config_height,
        "skin_info_file_and_cache": all(s in info for s in ("String info.txt","currentSkinProperties","Properties.getProperty:")),
        "car_desktop_tabbar_not_full_link_owner": all(s in sidebar for s in ("String TABBAR_MAIN","String .ScreenArea_CarDesktopTabbar.")),
    }

def audit(path):
    need(Path(path).stat().st_size <= MAX_TOTAL, "archive file size limit")
    with zipfile.ZipFile(path) as z:
        a = Archive(z)
        summary = validate_reference(a)
        cmd = javap_cmd()
        need(cmd is not None, "JDK javap unavailable")
        with tempfile.TemporaryDirectory(prefix="usb19-read-only-") as work:
            config = disassemble(a,"tile-runtime","de.vw.mib.configuration.internal.ConfigurationManagerImpl",work,cmd)
            sensor = disassemble(a,"tile-runtime","moi3.performance.NativePerformanceGate$Handler",work,cmd)
            full = disassemble(a,"tile-extender","de.vw.mib.appadapter.seat_multimediatile.services.general.GeneralService",work,cmd)
            sidebar = disassemble(a,"datamonitor","moi3.datamonitor.CarStatusEntry",work,cmd)
            symbols = inspect_symbols(config,sensor,full,sidebar)
        names = {PurePosixPath(n).name for n in a.members}
        log_members = [(n,i.file_size) for n,i in a.members.items() if n.startswith(PREFIX+"logs/") and not n.endswith(".zip")]
        return {"reference":summary, "static_symbols":symbols,
                "reference_checks_pass":all(symbols.values()),
                "stock_dependency_names_present":{n:n in names for n in DEPENDENCIES},
                "diagnostic_file_counts":{"empty":sum(s==0 for _,s in log_members),"nonempty":sum(s>0 for _,s in log_members)},
                "native_resize_verified":False, "native_return_verified":False,
                "vehicle_test_allowed":False, "state":"READ_ONLY_NATIVE_INTEGRATION_BLOCKED"}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive",help="local USB19 reference ZIP (not an installer)")
    args=parser.parse_args()
    try:
        report=audit(args.archive)
    except (OSError,ValueError,TypeError,KeyError,AttributeError,zipfile.BadZipFile,RuntimeError,subprocess.TimeoutExpired) as e:
        print(json.dumps({"state":"REJECTED","vehicle_test_allowed":False,"error":str(e)},indent=2))
        return 2
    print(json.dumps(report,indent=2))
    return 0 if report["reference_checks_pass"] else 1

if __name__=="__main__":
    raise SystemExit(main())
