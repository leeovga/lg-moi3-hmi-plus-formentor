#!/usr/bin/env python3
"""Compile with deliberately minimal test-only supplier signature stand-ins.
Never package them or mistake them for authentic Java/ARM provider classes.
"""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

root=Path(__file__).resolve().parent
fixtures={
"de/vw/mib/datapool/ModelDatapoolObserver.java":
"package de.vw.mib.datapool; public interface ModelDatapoolObserver { void datapoolValueChanged(int id); }",
"de/vw/mib/datapool/GlobalAslDatapool.java":
"""package de.vw.mib.datapool; public interface GlobalAslDatapool {
boolean getBoolean(int id, boolean fallback);
void registerObserver(int id, ModelDatapoolObserver observer, boolean flag);
void unregisterObserver(int id, ModelDatapoolObserver observer);
}""",
"de/vw/mib/hmi/internal/CommonHmiServices.java":
"""package de.vw.mib.hmi.internal; public interface CommonHmiServices {
de.vw.mib.datapool.GlobalAslDatapool getGlobalAslDatapool();
}""",
"generated/de/vw/mib/asl/internal/system/ASLSystemPropertyManager.java":
"package generated.de.vw.mib.asl.internal.system; public final class ASLSystemPropertyManager { public static final int APPROXIMATED=1647; }",
}
with tempfile.TemporaryDirectory(prefix="moi3-probe-test-") as tmp:
    base=Path(tmp);out=base/"classes";out.mkdir()
    sources=[root/"GlobalProximityProbe.java",root/"Moi3ProximitySource.java",root/"GlobalProximityProbeTest.java",root/"HostProximitySession.java",root/"HostProximitySessionTest.java",root.parent/"controller"/"FullscreenController.java",root/"ProjectionStreamEvidence.java",root/"ProjectionStreamEvidenceTest.java",root/"CompositionEvidence.java",root/"CompositionEvidenceTest.java",root/"CorrelatedEvidence.java",root/"CorrelatedEvidenceTest.java"]
    for path,body in fixtures.items():
        p=base/"fixture-signatures"/path;p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text(body,encoding="utf-8");sources.append(p)
    javac=shutil.which("javac")
    compiler=[javac] if javac else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
    args=["-d",str(out)]+list(map(str,sources))
    r=subprocess.run(compiler+["--release","8"]+args,text=True,capture_output=True)
    if r.returncode:
        if not any(x in r.stderr for x in ("invalid flag: --release","release version 8 not supported")):
            raise SystemExit(r.stderr)
        subprocess.run(compiler+["-source","8","-target","8"]+args,check=True)
    classes=list(out.rglob("*.class"))
    if not classes or any(x.read_bytes()[6:8]!=b"\x00\x34" for x in classes):
        raise SystemExit("Expected Java 8 bytecode")
    print("Verified",len(classes),"test-only classes at major version 52",flush=True)
    subprocess.run(["java","-cp",str(out),"moi3.fullscreen.diagnostic.GlobalProximityProbeTest"],check=True)
    subprocess.run(["java","-cp",str(out),"moi3.fullscreen.diagnostic.HostProximitySessionTest"],check=True)
    subprocess.run(["java","-cp",str(out),"moi3.fullscreen.fixture.ProjectionStreamEvidenceTest"],check=True)
    subprocess.run(["java","-cp",str(out),"moi3.fullscreen.fixture.CompositionEvidenceTest"],check=True)
    subprocess.run(["java","-cp",str(out),"moi3.fullscreen.fixture.CorrelatedEvidenceTest"],check=True)

# Preflight regression tests use explicitly synthetic supplier JARs, never stock.
subprocess.run([sys.executable,"-B",str(root/"test_verify_provider.py")],check=True)

# Catalog regression tests check declarations only; no runtime binding.
subprocess.run([sys.executable,"-B",str(root/"test_catalog_proximity.py")],check=True)

# Projection declarations and stream comparison remain offline-only.
subprocess.run([sys.executable,"-B",str(root/"test_catalog_projection.py")],check=True)

# Candidate surface inventory; no native composition changes.
subprocess.run([sys.executable,"-B",str(root/"test_catalog_composition.py")],check=True)
