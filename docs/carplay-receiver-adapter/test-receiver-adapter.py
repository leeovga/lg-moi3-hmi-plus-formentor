#!/usr/bin/env python3
"""Offline adapter tests against the exact V2 menu contract and durable worker."""
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE=Path(__file__).resolve().parent
SRC=Path("Tools/hmi-local/overlay/performance/src/moi3/performance")
PATCHES=[HERE.parent/"carplay-menu-binding"/"native-menu-binding.patch",
         HERE.parent/"carplay-recovery-integration"/"native-recovery-menu.patch"]
CONTRACT=[SRC/"carplaycontract"/x for x in ("SessionContract.java","MenuSessionBridge.java")]
V2=HERE.parent/"carplay-recovery-integration"
def run(*a,**kw):subprocess.run([str(x) for x in a],check=True,**kw)
def main():
    with tempfile.TemporaryDirectory(prefix="carplay-receiver-adapter-") as directory:
        root=Path(directory);classes=root/"classes";classes.mkdir();fixtures=root/"fixtures";fixtures.mkdir()
        sources=root/"sources";sources.mkdir()
        run("git","init","-q",cwd=sources)
        includes=["--include="+str(p) for p in CONTRACT]
        for patch in PATCHES:
            run("git","apply","--check",*includes,patch,cwd=sources)
            run("git","apply",*includes,patch,cwd=sources)
        compiler=[shutil.which("javac")] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
        files=[*(sources/p for p in CONTRACT),*(V2/name for name in ("RecoveryJournal.java","DurableSessionGate.java","AsyncSessionMailbox.java","OfflineSessionRuntime.java")),
               *(HERE/name for name in ("ReceiverContract.java","OfflineReceiverAdapter.java","FixtureReceiver.java","VideoEvidenceTracker.java","ReceiverAdapterTest.java"))]
        command=[*compiler,"--release","8","-encoding","UTF-8","-d",classes,*files]
        result=subprocess.run([str(x) for x in command],capture_output=True,text=True)
        if result.returncode:
            if "release version 8 not supported" not in result.stderr:raise SystemExit(result.stderr)
            print("Java 8 signatures unavailable; -source 8 -target 8 only.",flush=True)
            run(*compiler,"-source","8","-target","8","-encoding","UTF-8","-d",classes,*files)
        for cls in classes.rglob("*.class"):assert cls.read_bytes()[6:8]==b"\x00\x34",cls
        cc=shutil.which("cc") or shutil.which("gcc")
        if not cc:raise SystemExit("C compiler is required for public parser fixture")
        binary=root/"parser-fixture";trace=root/"parser-events.txt"
        run(cc,"-std=c11","-Wall","-Wextra","-Werror","-pedantic",HERE/"stream-evidence-fixture.c","-o",binary)
        with trace.open("wb") as stream:run(binary,stdout=stream)
        run("java","-cp",classes,"moi3.performance.carplaycontract.ReceiverAdapterTest",fixtures,trace)
        print("No runtime patch applied, no receiver binaries or vehicle I/O.",flush=True)
if __name__=="__main__":main()
