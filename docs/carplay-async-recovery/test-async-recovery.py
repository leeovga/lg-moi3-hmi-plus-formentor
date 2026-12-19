#!/usr/bin/env python3
"""Compile and run the offline async/recovery contract in disposable directories."""
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE=Path(__file__).resolve().parent
CONTRACT=HERE.parent/"carplay-session-contract"
BINDING=HERE.parent/"carplay-menu-binding"
MENU=HERE.parent/"carplay-menu-adaptation"
SRC=Path("Tools/hmi-local/overlay/performance/src/moi3/performance")
FILES=["RecoveryJournal.java","DurableSessionGate.java","AsyncSessionMailbox.java","AsyncRecoveryTest.java","CrashProbe.java"]

def run(*args,**kw):
    subprocess.run([str(x) for x in args],check=True,**kw)

# The contract DTO is published standalone. The bridge in the integrated
# patch extends START confirmation to STOP. Extract that exact added file
# from the patch using git apply in a temporary minimal tree, not the checkout.
def extract_bridge(root):
    path=SRC/"carplaycontract/MenuSessionBridge.java"
    run("git","init","-q",cwd=root)
    run("git","apply","--include="+str(path),BINDING/"native-menu-binding.patch",cwd=root)
    return root/path

def main():
    compiler=[shutil.which("javac")] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
    with tempfile.TemporaryDirectory(prefix="carplay-async-recovery-") as tmp:
        tmp=Path(tmp);classes=tmp/"classes";classes.mkdir();fixtures=tmp/"fixtures";fixtures.mkdir()
        sources=tmp/"sources";sources.mkdir()
        bridge=extract_bridge(sources)
        files=[*(HERE/n for n in FILES),CONTRACT/"SessionContract.java",CONTRACT/"SimulatedManager.java",bridge]
        command=[*compiler,"--release","8","-encoding","UTF-8","-d",classes,*files]
        result=subprocess.run([str(x) for x in command],capture_output=True,text=True)
        if result.returncode:
            if "release version 8 not supported" not in result.stderr: raise SystemExit(result.stderr)
            print("Java 8 signatures unavailable; -source 8 -target 8 only.",flush=True)
            run(*compiler,"-source","8","-target","8","-encoding","UTF-8","-d",classes,*files)
        for cls in classes.rglob("*.class"):assert cls.read_bytes()[6:8]==b"\x00\x34",cls
        result=subprocess.run(["java","-cp",str(classes),"moi3.performance.carplaycontract.CrashProbe",str(fixtures/"abrupt")])
        assert result.returncode==73,f"unexpected crash fixture exit {result.returncode}"
        print("Synthetic child JVM halted after journaled dispatch.",flush=True)
        run("java","-cp",classes,"moi3.performance.carplaycontract.AsyncRecoveryTest",fixtures)
        print("All files confined to disposable test directories; no vehicle or runtime change.")
if __name__=="__main__":
    main()
