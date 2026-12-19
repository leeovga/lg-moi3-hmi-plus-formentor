#!/usr/bin/env python3
"""Verify incremental menu patch + isolated worker/journal V2; no vehicle I/O."""
import argparse
from pathlib import Path
import runpy
import shutil
import subprocess
import tempfile

HERE=Path(__file__).resolve().parent
OLD=runpy.run_path(str(HERE.parent/"carplay-menu-binding"/"test-menu-binding.py"))
SRC=OLD["SRC"]; I18N=OLD["I18N"]
PATCHES=[HERE.parent/"carplay-menu-adaptation"/"native-menu.patch",
         HERE.parent/"carplay-menu-binding"/"native-menu-binding.patch",
         HERE/"native-recovery-menu.patch"]
FIXTURES=["RecoveryJournal.java","DurableSessionGate.java","AsyncSessionMailbox.java","OfflineSessionRuntime.java",
          "SimulatedManagerV2.java","RecoveryIntegrationTest.java","MenuRecoveryRowsTest.java"]
def run(*a,**kw):subprocess.run([str(x) for x in a],check=True,**kw)
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root",type=Path,default=HERE.parents[1])
    source=parser.parse_args().source_root.resolve()
    with tempfile.TemporaryDirectory(prefix="carplay-recovery-integration-") as directory:
        root=Path(directory)
        for path in [*(SRC/n for n in OLD["JAVA"]),I18N/"en.properties",I18N/"es.properties"]:
            dst=root/path;dst.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(source/path,dst)
        run("git","init","-q",cwd=root)
        for patch in PATCHES:
            run("git","apply","--check",patch,cwd=root);run("git","apply",patch,cwd=root)
        print("Three incremental patches apply cleanly to the temporary copy.",flush=True)
        for n in ("MapSourceSettings.java","CarplayTrialSettings.java"):
            assert (root/SRC/n).read_bytes()==(source/SRC/n).read_bytes(),n
        for locale in ("en","es"):
            assert (root/I18N/(locale+".properties")).read_bytes().startswith((source/I18N/(locale+".properties")).read_bytes())
        facade=(root/SRC/"CarplayMenuSettings.java").read_text()
        assert "new MenuSessionBridge(new UnavailablePort()" in facade
        for term in ("OfflineSessionRuntime","AsyncSessionMailbox","RecoveryJournal","SimulatedManager"):
            assert term not in facade
        for marker in ("java.io","java.nio","java.net","ProcessBuilder","Thread","System."):
            assert marker not in facade+(root/SRC/"CarplayMenuPresenter.java").read_text()+(root/SRC/"carplaycontract/MenuSessionBridge.java").read_text()
        stub=root/"TileText.java";stub.write_text(OLD["STUB"])
        syntax=root/"SyntaxCheck.java";syntax.write_text(OLD["PARSER"])
        compiler=[shutil.which("javac")] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
        classes=root/"classes";classes.mkdir();fixtures=root/"fixtures";fixtures.mkdir()
        run(*compiler,"-d",classes,syntax)
        changed=["CarplayMenuSettings.java","CarplayMenuPresenter.java","ClusterMapSettings.java","ClusterSettingsNavigation.java",
                 "HmiPlusSettings.java","TileSettingsPanel.java","carplaycontract/SessionContract.java","carplaycontract/MenuSessionBridge.java"]
        run("java","-cp",classes,"SyntaxCheck",*(root/SRC/x for x in changed))
        pure=["CarplayMenuSettings.java","CarplayMenuPresenter.java","carplaycontract/SessionContract.java","carplaycontract/MenuSessionBridge.java"]
        regression=root/"regression";regression.mkdir()
        for name in ("AsyncRecoveryTest.java","CrashProbe.java"):
            shutil.copyfile(HERE.parent/"carplay-async-recovery"/name,regression/name)
        run("git","init","-q",cwd=regression)
        patch=HERE/"async-v2-regression.patch"
        run("git","apply","--check",patch,cwd=regression);run("git","apply",patch,cwd=regression)
        files=[stub,*(root/SRC/x for x in pure),*(HERE/x for x in FIXTURES),regression/"AsyncRecoveryTest.java",regression/"CrashProbe.java"]
        command=[*compiler,"--release","8","-encoding","UTF-8","-d",classes,*files]
        result=subprocess.run([str(x) for x in command],capture_output=True,text=True)
        if result.returncode:
            if "release version 8 not supported" not in result.stderr:raise SystemExit(result.stderr)
            print("Java 8 signatures unavailable; -source 8 -target 8 only.",flush=True)
            run(*compiler,"-source","8","-target","8","-encoding","UTF-8","-d",classes,*files)
        for package in (classes/"moi3").rglob("*.class"):assert package.read_bytes()[6:8]==b"\x00\x34",package
        run("java","-cp",classes,"moi3.performance.carplaycontract.RecoveryIntegrationTest",fixtures)
        run("java","-cp",classes,"-Dtest.i18n="+str(root/I18N),"moi3.performance.MenuRecoveryRowsTest",fixtures)
        for transport in ("WIRED","WIRELESS"):
            regression_fixtures=fixtures/transport;regression_fixtures.mkdir()
            result=subprocess.run(["java","-cp",str(classes),"moi3.performance.carplaycontract.CrashProbe",str(regression_fixtures/"abrupt"),transport])
            assert result.returncode==73,f"unexpected crash fixture code: {result.returncode}"
            print("V2 async regression, "+transport,flush=True)
            run("java","-cp",classes,"moi3.performance.carplaycontract.AsyncRecoveryTest",regression_fixtures,transport)
        print("Native facade remains inert; fixtures and worker are outside runtime tree.",flush=True)
if __name__=="__main__":main()
