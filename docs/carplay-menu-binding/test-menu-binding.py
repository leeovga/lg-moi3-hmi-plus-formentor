#!/usr/bin/env python3
"""Apply both menu candidates to a temporary copy and exercise real Java row binding."""
import argparse
from pathlib import Path
import runpy
import re
import shutil
import subprocess
import tempfile

HERE=Path(__file__).resolve().parent
PREVIOUS=HERE.parent/"carplay-menu-adaptation"
CONTRACT=HERE.parent/"carplay-session-contract"
SRC=Path("Tools/hmi-local/overlay/performance/src/moi3/performance")
I18N=Path("Tools/hmi-local/overlay/performance/resources/moi3/tile-runtime/i18n")
JAVA=["TileSettingsPanel.java","ClusterSettingsNavigation.java","HmiPlusSettings.java","ClusterMapSettings.java",
      "MapSourceSettings.java","CarplayTrialSettings.java"]
# Same syntax-only parser as the previous phase. No vendor linkage.
PARSER=runpy.run_path(str(PREVIOUS/"test-native-menu.py"))["PARSER"]
STUB='''package moi3.performance;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.MessageFormat;
import java.util.*;
final class TileText {
    private static Properties messages;
    static void setLocale(String locale){
        messages=new Properties();
        try(Reader in=Files.newBufferedReader(Paths.get(System.getProperty("test.i18n"),locale+".properties"),StandardCharsets.UTF_8)){
            messages.load(in);
        }catch(IOException e){throw new AssertionError(e);}
    }
    static String text(String key){
        if(messages==null)setLocale("en");
        String value=messages.getProperty(key);
        if(value==null)throw new AssertionError("Missing translation "+key);
        return value;
    }
    static String format(String key,Object... values){return MessageFormat.format(text(key),values);}
}'''
def run(*args,**kw):
    subprocess.run([str(x) for x in args],check=True,**kw)
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root",type=Path,default=HERE.parents[1],
                        help="repository source matching first patch")
    source=parser.parse_args().source_root.resolve()
    with tempfile.TemporaryDirectory(prefix="carplay-menu-binding-") as directory:
        root=Path(directory)
        for path in [*(SRC/n for n in JAVA),I18N/"en.properties",I18N/"es.properties"]:
            dst=root/path;dst.parent.mkdir(parents=True,exist_ok=True)
            shutil.copyfile(source/path,dst)
        run("git","init","-q",cwd=root)
        for patch in (PREVIOUS/"native-menu.patch",HERE/"native-menu-binding.patch"):
            run("git","apply","--check",patch,cwd=root)
            run("git","apply",patch,cwd=root)
        print("Both patches apply cleanly to the temporary copy.",flush=True)
        for name in ("MapSourceSettings.java","CarplayTrialSettings.java"):
            assert (root/SRC/name).read_bytes()==(source/SRC/name).read_bytes(),name
        for locale in ("en","es"):
            old=(source/I18N/(locale+".properties")).read_bytes()
            new=(root/I18N/(locale+".properties")).read_bytes()
            assert new.startswith(old),locale
        panel=(root/SRC/"TileSettingsPanel.java").read_text()
        facade=(root/SRC/"CarplayMenuSettings.java").read_text()
        presenter=(root/SRC/"CarplayMenuPresenter.java").read_text()
        bridge=(root/SRC/"carplaycontract/MenuSessionBridge.java").read_text()
        cluster=(root/SRC/"ClusterMapSettings.java").read_text()
        assert "CarplayTrialSettings" not in panel+facade+presenter+cluster
        for pattern in (
            "if(state.active&&state.carplayPage())CarplayMenuSettings.refresh();",
            "if(carplayPage()&&next!=page)CarplayMenuSettings.leave();",
            "if(state.carplayPage())CarplayMenuSettings.leave();",
            "if(row.is_availableInVariant()!=available)",
            "CarplayMenuPresenter.RowProjection projection=CarplayMenuSettings.project(kind);",
            "CarplayMenuSettings.action(kind,carplayRenderedRevision);",
            "if(!state.live||!state.active||!state.visibleOnPage(kind)||!CarplayMenuSettings.enabled(kind))return;",
            "if(CarplayMenuSettings.owns(kind))return; // No dropdown"):
            assert pattern in panel,pattern
        assert "new MenuSessionBridge(new UnavailablePort()" in facade
        assert "throw new IllegalStateException(\"No authorized receiver port\")" in facade
        assert "SimulatedManager" not in facade+presenter+bridge
        assert "bridge.requestStop()" not in presenter and "requestStop()" not in bridge
        assert (root/SRC/"carplaycontract/SessionContract.java").read_bytes()==(CONTRACT/"SessionContract.java").read_bytes()
        for forbidden in ("java.io", "java.nio", "java.net", "ProcessBuilder", "Thread", "System.", "MapSourceSettings"):
            assert forbidden not in facade+presenter+bridge,forbidden
        print("Static checks: inert port, lifecycle, revision gate, UI action routing and unchanged original contracts.",flush=True)
        stub=root/"TileText.java";stub.write_text(STUB)
        syntax=root/"SyntaxCheck.java";syntax.write_text(PARSER)
        classes=root/"classes";classes.mkdir()
        compiler=[shutil.which("javac")] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
        run(*compiler,"-d",classes,syntax)
        changed=["CarplayMenuSettings.java","CarplayMenuPresenter.java","ClusterMapSettings.java","ClusterSettingsNavigation.java",
                 "HmiPlusSettings.java","TileSettingsPanel.java","carplaycontract/SessionContract.java","carplaycontract/MenuSessionBridge.java"]
        run("java","-cp",classes,"SyntaxCheck",*(root/SRC/x for x in changed))
        pure=["CarplayMenuSettings.java","CarplayMenuPresenter.java","ClusterMapSettings.java","MapSourceSettings.java",
              "carplaycontract/SessionContract.java","carplaycontract/MenuSessionBridge.java"]
        # The new bridge deliberately has no direct stop convenience API.
        # Rerun the previous scenarios against it using explicit ask+confirm.
        previous=(CONTRACT/"SessionBridgeTest.java").read_text()
        previous,count=re.subn(r"(\b(?:\w+\.)?\w+)\.requestStop\(\)",r"confirmedStop(\1)",previous)
        assert count==7, "review altered previous regression source"
        previous=previous.replace("public final class SessionBridgeTest {",
            "public final class SessionBridgeTest {\n    private static boolean confirmedStop(MenuSessionBridge ui){return ui.askStop()&&ui.confirmStop();}")
        regression=root/"SessionBridgeTest.java";regression.write_text(previous)
        files=[stub,*(root/SRC/x for x in pure),CONTRACT/"SimulatedManager.java",regression,
               HERE/"TestPort.java",HERE/"CarplayMenuBindingTest.java"]
        command=[*compiler,"--release","8","-encoding","UTF-8","-d",classes,*files]
        result=subprocess.run([str(x) for x in command],capture_output=True,text=True)
        if result.returncode:
            if "release version 8 not supported" not in result.stderr: raise SystemExit(result.stderr)
            print("Java 8 signatures unavailable; -source 8 -target 8 only.",flush=True)
            run(*compiler,"-source","8","-target","8","-encoding","UTF-8","-d",classes,*files)
        for cls in (classes/"moi3").rglob("*.class"):
            assert cls.read_bytes()[6:8]==b"\x00\x34",cls
        run("java","-Dtest.i18n="+str(root/I18N),"-cp",classes,"moi3.performance.CarplayMenuBindingTest")
        run("java","-cp",classes,"moi3.performance.carplaycontract.SessionBridgeTest")
        print("No changes to the checkout or vehicle.")
if __name__=="__main__":
    main()
