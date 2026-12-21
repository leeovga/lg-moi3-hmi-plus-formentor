#!/usr/bin/env python3
"""Compile and run the offline adapter alongside phase 2 policy; no native classes."""
import pathlib
import shutil
import subprocess
import tempfile

root=pathlib.Path(__file__).resolve().parent
sources=[root.parent/"controller"/"FullscreenController.java",root/"Usb19ReadOnlyAdapter.java",root/"Usb19ReadOnlyAdapterTest.java"]
with tempfile.TemporaryDirectory(prefix="usb19-adapter-") as out:
    javac=shutil.which("javac")
    compiler=[javac] if javac else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
    args=["-d",out]+[str(s) for s in sources]
    result=subprocess.run(compiler+["--release","8"]+args,text=True,capture_output=True)
    if result.returncode:
        if not any(msg in result.stderr for msg in ("invalid flag: --release","release version 8 not supported")):
            raise SystemExit(result.stderr)
        subprocess.run(compiler+["-source","8","-target","8"]+args,check=True)
    classes=list(pathlib.Path(out).rglob("*.class"))
    if not classes or any(x.read_bytes()[6:8]!=b"\x00\x34" for x in classes):
        raise SystemExit("Expected Java 8 bytecode")
    subprocess.run(["java","-cp",out,"moi3.fullscreen.fixture.Usb19ReadOnlyAdapterTest"],check=True)
