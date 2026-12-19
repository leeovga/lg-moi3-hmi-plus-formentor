#!/usr/bin/env python3
"""Compile the existing V2 contract and isolated compatibility diagnostics."""
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE=Path(__file__).resolve().parent
SRC=Path("Tools/hmi-local/overlay/performance/src/moi3/performance/carplaycontract")
V2=HERE.parent/"carplay-recovery-integration"
ADAPTER=HERE.parent/"carplay-receiver-adapter"
PATCHES=[HERE.parent/"carplay-menu-binding"/"native-menu-binding.patch",V2/"native-recovery-menu.patch"]
def run(*a,**kw):subprocess.run([str(x) for x in a],check=True,**kw)
def main():
    with tempfile.TemporaryDirectory(prefix="native-1989-fixture-") as directory:
        root=Path(directory);classes=root/"classes";classes.mkdir();fixtures=root/"fixtures";fixtures.mkdir()
        sources=root/"sources";sources.mkdir()
        run("git","init","-q",cwd=sources)
        includes=["--include="+str(SRC/x) for x in ("SessionContract.java","MenuSessionBridge.java")]
        for patch in PATCHES:
            run("git","apply","--check",*includes,patch,cwd=sources)
            run("git","apply",*includes,patch,cwd=sources)
        files=[*(sources/SRC/x for x in ("SessionContract.java","MenuSessionBridge.java")),
            *(V2/x for x in ("RecoveryJournal.java","DurableSessionGate.java","AsyncSessionMailbox.java")),
            *(ADAPTER/x for x in ("ReceiverContract.java","OfflineReceiverAdapter.java")),
            HERE/"Native1989Compatibility.java",HERE/"Native1989CompatibilityTest.java"]
        compiler=[shutil.which("javac")] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
        command=[*compiler,"--release","8","-encoding","UTF-8","-d",classes,*files]
        result=subprocess.run([str(x) for x in command],capture_output=True,text=True)
        if result.returncode:
            if "release version 8 not supported" not in result.stderr:raise SystemExit(result.stderr)
            print("Java 8 signatures unavailable; -source 8 -target 8 only.",flush=True)
            run(*compiler,"-source","8","-target","8","-encoding","UTF-8","-d",classes,*files)
        for cls in classes.rglob("*.class"):
            if cls.read_bytes()[6:8]!=b"\x00\x34":raise SystemExit("classfile target differs")
        run("java","-cp",classes,"moi3.performance.carplaycontract.Native1989CompatibilityTest",fixtures)
        print("No firmware I/O, no native linkage or effect dispatch.",flush=True)
if __name__=="__main__":main()
