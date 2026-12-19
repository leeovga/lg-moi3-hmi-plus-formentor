#!/usr/bin/env python3
"""Check an isolated native-menu candidate; no vehicle, no supplier JARs."""
import argparse
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE=Path(__file__).resolve().parent
SRC=Path("Tools/hmi-local/overlay/performance/src/moi3/performance")
I18N=Path("Tools/hmi-local/overlay/performance/resources/moi3/tile-runtime/i18n")
JAVA=["TileSettingsPanel.java","ClusterSettingsNavigation.java","HmiPlusSettings.java","ClusterMapSettings.java","MapSourceSettings.java","CarplayTrialSettings.java"]
STUB='''package moi3.performance;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
final class TileText {
    private static Properties messages;
    static void setLocale(String locale)throws IOException{
        messages=new Properties();
        try(Reader in=Files.newBufferedReader(Paths.get(System.getProperty("test.i18n"),locale+".properties"),StandardCharsets.UTF_8)){
            messages.load(in);
        }
    }
    static String text(String key){
        if(messages==null)try{setLocale("en");}catch(IOException e){throw new AssertionError(e);}
        String value=messages.getProperty(key);
        if(value==null)throw new AssertionError("Missing translation "+key);
        return value;
    }
    static String format(String key,Object... values){return String.format(text(key),values);}
}'''
PARSER='''import java.util.*;
import javax.tools.*;
import com.sun.source.util.JavacTask;
public final class SyntaxCheck {
    public static void main(String[] args)throws Exception{
        JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics=new DiagnosticCollector<>();
        try(StandardJavaFileManager files=compiler.getStandardFileManager(diagnostics,null,null)){
            JavacTask task=(JavacTask)compiler.getTask(null,files,diagnostics,
                Arrays.asList("-proc:none","-source","8","-target","8"),null,files.getJavaFileObjectsFromStrings(Arrays.asList(args)));
            task.parse();
            for(Diagnostic<?> d:diagnostics.getDiagnostics()){
                if(d.getKind()==Diagnostic.Kind.ERROR)throw new AssertionError(d);
            }
        }
        System.out.println("Java 8 syntax parsed: "+args.length+" files (no vendor linkage)");
    }
}'''
def run(*args,**kw):
    subprocess.run([str(x) for x in args],check=True,**kw)
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root",type=Path,default=HERE.parents[1],
                        help="repository checkout matching the patch baseline")
    source=parser.parse_args().source_root.resolve()
    with tempfile.TemporaryDirectory(prefix="carplay-menu-check-") as directory:
        root=Path(directory)
        for path in [*(SRC/n for n in JAVA),I18N/"en.properties",I18N/"es.properties"]:
            dst=root/path;dst.parent.mkdir(parents=True,exist_ok=True)
            shutil.copyfile(source/path,dst)
        run("git","init","-q",cwd=root)
        run("git","apply","--check",HERE/"native-menu.patch",cwd=root)
        run("git","apply",HERE/"native-menu.patch",cwd=root)
        print("Patch applies cleanly to the supplied source files.",flush=True)
        for name in ("MapSourceSettings.java","CarplayTrialSettings.java"):
            assert (root/SRC/name).read_bytes()==(source/SRC/name).read_bytes(),name
        for locale in ("en","es"):
            old=(source/I18N/(locale+".properties")).read_bytes()
            new=(root/I18N/(locale+".properties")).read_bytes()
            assert new.startswith(old),locale
        panel=(root/SRC/"TileSettingsPanel.java").read_text()
        cluster=(root/SRC/"ClusterMapSettings.java").read_text()
        menu=(root/SRC/"CarplayMenuSettings.java").read_text()
        assert "CarplayTrialSettings" not in cluster+panel+menu
        for pattern in (
            "CarplayMenuSettings.assertDisjoint(kinds)",
            "if(CarplayMenuSettings.owns(kind))return; // No dropdown",
            "if(!state.live||!state.active||!state.visibleOnPage(kind)||!CarplayMenuSettings.enabled(kind))return;",
            "if(page==ClusterSettingsNavigation.CARPLAY_DIAGNOSTICS)showPage(ClusterSettingsNavigation.CARPLAY);",
            "else if(page==ClusterSettingsNavigation.CARPLAY)showPage(ClusterSettingsNavigation.CLUSTER);",
            "CarplayMenuSettings.information(kind)",
            "CarplayMenuSettings.config(kind)",
            "CarplayMenuSettings.diagnostic(kind)",
            "state.carplayRevision!=CarplayMenuSettings.revision()"):
            assert pattern in panel,pattern
        assert "CARPLAY=30,CARPLAY_DIAGNOSTICS=31" in (root/SRC/"ClusterSettingsNavigation.java").read_text()
        assert "CarplayMenuSettings.title(false)" in (root/SRC/"HmiPlusSettings.java").read_text()
        assert "CarplayMenuSettings.title(true)" in (root/SRC/"HmiPlusSettings.java").read_text()
        for forbidden in ("java.io", "java.nio", "java.net", "ProcessBuilder", "Thread", "System.", "MapSourceSettings"):
            assert forbidden not in menu,forbidden
        print("Static checks: navigation, isolation, translations and unchanged original contracts.",flush=True)
        stub=root/"TileText.java";stub.write_text(STUB)
        syntax=root/"SyntaxCheck.java";syntax.write_text(PARSER)
        classes=root/"classes";classes.mkdir()
        sandbox=root/"fixtures";sandbox.mkdir()
        compiler=[shutil.which("javac")] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
        run(*compiler,"-d",classes,syntax)
        changed=["CarplayMenuSettings.java","ClusterMapSettings.java","ClusterSettingsNavigation.java","HmiPlusSettings.java","TileSettingsPanel.java"]
        run("java","-cp",classes,"SyntaxCheck",*(root/SRC/x for x in changed))
        run(*compiler,"-source","8","-target","8","-encoding","UTF-8","-d",classes,stub,
            *(root/SRC/x for x in ["CarplayMenuSettings.java","ClusterMapSettings.java","MapSourceSettings.java"]),
            HERE/"CarplayMenuSettingsTest.java")
        assert (classes/"moi3/performance/CarplayMenuSettings.class").read_bytes()[6:8]==b"\x00\x34"
        run("java","-Dtest.i18n="+str(root/I18N),"-cp",classes,"moi3.performance.CarplayMenuSettingsTest",sandbox)
        print("No changes to the source checkout or vehicle.")
if __name__=="__main__":
    main()
