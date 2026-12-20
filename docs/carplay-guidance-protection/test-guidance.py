#!/usr/bin/env python3
"""Apply protection in a temporary directory, run old and new offline tests."""
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE=Path(__file__).resolve().parent
ADAPTER=HERE.parent/"carplay-receiver-adapter"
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
        adapter=sources/"docs"/ADAPTER.name
        adapter.mkdir(parents=True)
        for name in ("ReceiverContract.java","OfflineReceiverAdapter.java","FixtureReceiver.java","ReceiverAdapterTest.java"):
            shutil.copyfile(ADAPTER/name,adapter/name)
        run("git","apply","--check",HERE/"guidance-protection.patch",cwd=sources)
        run("git","apply",HERE/"guidance-protection.patch",cwd=sources)
        for patch in PATCHES:
            run("git","apply","--check",*includes,patch,cwd=sources)
            run("git","apply",*includes,patch,cwd=sources)
        compiler=[shutil.which("javac")] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
        files=[*(sources/p for p in CONTRACT),*(V2/name for name in ("RecoveryJournal.java","DurableSessionGate.java","AsyncSessionMailbox.java","OfflineSessionRuntime.java")),
               *(adapter/name for name in ("ReceiverContract.java","OfflineReceiverAdapter.java","FixtureReceiver.java","ReceiverAdapterTest.java")),ADAPTER/"VideoEvidenceTracker.java",HERE/"GuidanceProtection.java",HERE/"GuidanceProtectionTest.java"]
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
        run(cc,"-std=c11","-Wall","-Wextra","-Werror","-pedantic",ADAPTER/"stream-evidence-fixture.c","-o",binary)
        with trace.open("wb") as stream:run(binary,stdout=stream)
        run("java","-cp",classes,"moi3.performance.carplaycontract.ReceiverAdapterTest",fixtures,trace)
        run("java","-cp",classes,"moi3.performance.carplaycontract.GuidanceProtectionTest",fixtures)
        print("No runtime patch applied, no receiver binaries or vehicle I/O.",flush=True)
if __name__=="__main__":main()
