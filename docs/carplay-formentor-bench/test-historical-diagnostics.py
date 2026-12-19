#!/usr/bin/env python3
"""Exercise the actual Python parser and prior Java V2 contract, offline."""
from pathlib import Path
import shutil
import subprocess
import tempfile
from diagnostic_review import STATES, review, bridge_line

HERE=Path(__file__).resolve().parent
SRC=Path("Tools/hmi-local/overlay/performance/src/moi3/performance/carplaycontract")
V2=HERE.parent/"carplay-recovery-integration"
ADAPTER=HERE.parent/"carplay-receiver-adapter"
NATIVE=HERE.parent/"carplay-native-1989"
PATCHES=[HERE.parent/"carplay-menu-binding"/"native-menu-binding.patch",V2/"native-recovery-menu.patch"]
def run(*a,**kw):subprocess.run([str(x) for x in a],check=True,**kw)
def main():
    with tempfile.TemporaryDirectory(prefix="formentor-historical-") as directory:
        root=Path(directory);classes=root/"classes";classes.mkdir();fixtures=root/"fixtures";fixtures.mkdir()
        sources=root/"sources";sources.mkdir()
        run("git","init","-q",cwd=sources)
        includes=["--include="+str(SRC/x) for x in ("SessionContract.java","MenuSessionBridge.java")]
        for patch in PATCHES:
            run("git","apply","--check",*includes,patch,cwd=sources)
            run("git","apply",*includes,patch,cwd=sources)
        java=[*(sources/SRC/x for x in ("SessionContract.java","MenuSessionBridge.java")),
            *(V2/x for x in ("RecoveryJournal.java","DurableSessionGate.java","AsyncSessionMailbox.java")),
            *(ADAPTER/x for x in ("ReceiverContract.java","OfflineReceiverAdapter.java")),
            NATIVE/"Native1989Compatibility.java",HERE/"HistoricalDiagnosticProvider.java",HERE/"HistoricalDiagnosticTest.java"]
        compiler=[shutil.which("javac")] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
        command=[*compiler,"--release","8","-encoding","UTF-8","-d",classes,*java]
        result=subprocess.run([str(x) for x in command],capture_output=True,text=True)
        if result.returncode:
            if "release version 8 not supported" not in result.stderr:raise SystemExit(result.stderr)
            print("Java 8 signatures unavailable; -source 8 -target 8 only.",flush=True)
            run(*compiler,"-source","8","-target","8","-encoding","UTF-8","-d",classes,*java)
        for cls in classes.rglob("*.class"):
            if cls.read_bytes()[6:8]!=b"\x00\x34":raise SystemExit("classfile target differs")
        statuses=[None,b"invalid"]+[("state="+s+"\ndetail=synthetic\n").encode() for s in sorted(STATES)]
        guards=[None,b"invalid",b"cluster_routed=0",b"cluster_routed=1"]
        for state in ("waiting_stream","live","live_idle","other"):
            for route in (""," cluster_routed=0"," cluster_routed=1"):
                guards.append(("state="+state+route).encode())
        bridge=fixtures/"bridge.txt"
        bridge.write_text("".join(bridge_line(review(s,g))+"\n" for s in statuses for g in guards),encoding="ascii")
        run("java","-cp",classes,"moi3.performance.carplaycontract.HistoricalDiagnosticTest",bridge,fixtures)
        print("Read-only synthetic diagnostics, no receiver or vehicle effect.",flush=True)
if __name__=="__main__":main()
