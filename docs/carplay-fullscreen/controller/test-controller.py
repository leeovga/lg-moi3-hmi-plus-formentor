#!/usr/bin/env python3
"""Offline Java 8-compatible fixture tests; no installation or native code."""
import pathlib
import shutil
import subprocess
import tempfile

root = pathlib.Path(__file__).resolve().parent
sources = [str(root / name) for name in ("FullscreenController.java", "FullscreenControllerTest.java")]
with tempfile.TemporaryDirectory(prefix="moi3-fullscreen-test-") as out:
    javac = shutil.which("javac")
    compiler = [javac] if javac else ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main"]
    cmd = compiler + ["--release", "8", "-d", out] + sources
    result = subprocess.run(cmd, capture_output=True, text=True)
    if result.returncode:
        # JDK 8 does not recognize --release. Do not mask actual compiler errors.
        if not any(msg in result.stderr for msg in ("invalid flag: --release", "release version 8 not supported")):
            raise SystemExit(result.stderr)
        subprocess.run(compiler + ["-source", "8", "-target", "8", "-d", out] + sources, check=True)
    for artifact in pathlib.Path(out).rglob("*.class"):
        assert artifact.read_bytes()[6:8] == b"\x00\x34", f"Not Java 8 bytecode: {artifact}"
    subprocess.run(["java", "-cp", out, "moi3.fullscreen.fixture.FullscreenControllerTest"], check=True)
