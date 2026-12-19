#!/usr/bin/env python3
"""Build and run the offline Java contract in a temporary directory."""
from pathlib import Path
import shutil
import subprocess
import tempfile

here = Path(__file__).resolve().parent
files = ["SessionContract.java", "MenuSessionBridge.java", "SimulatedManager.java", "SessionBridgeTest.java"]
compiler = [shutil.which("javac")] if shutil.which("javac") else ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main"]
with tempfile.TemporaryDirectory(prefix="carplay-session-contract-") as tmp:
    # Prefer the Java 8 API baseline when the JDK has the platform signatures.
    command = [*compiler, "--release", "8", "-encoding", "UTF-8", "-d", tmp, *(str(here / name) for name in files)]
    result = subprocess.run(command, capture_output=True, text=True)
    if result.returncode:
        if "release version 8 not supported" not in result.stderr:
            raise SystemExit(result.stderr)
        print("Java 8 platform signatures unavailable; using -source 8 -target 8 (not full API verification).", flush=True)
        subprocess.run([*compiler, "-source", "8", "-target", "8", "-encoding", "UTF-8", "-d", tmp,
                        *(str(here / name) for name in files)], check=True)
    for cls in Path(tmp).rglob("*.class"):
        assert cls.read_bytes()[6:8] == b"\x00\x34", cls
    subprocess.run(["java", "-cp", tmp, "moi3.performance.carplaycontract.SessionBridgeTest"], check=True)
