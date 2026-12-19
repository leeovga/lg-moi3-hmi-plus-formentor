#!/usr/bin/env python3
"""Read-only, local review of separately authorized 1989 inputs.
No download, archive extraction, imports of supplier code, ELF execution,
emulation, IPC, or automatic native admission. Input declarations are NOT proof
of permission, authenticity, archive membership or installed inventory.
"""
import argparse
import hashlib
import json
import os
import re
import stat
import struct
from pathlib import Path

TARGET = "MOI3-LG-SE-1989"
# Source-evidenced declarations; compared as text, never opened as paths.
PROFILE_RELEASE = "/data/moi3/aid/display_tests/releases/1059-AID-SD3"
RECEIVER_DECLARATIONS = {"cp_elf.py", "cp_activation.py"}
INSTALLED_DECLARATIONS = {"cluster/carplay/runtime/carplay-receiver-profile.json",
                          "cluster/carplay/receiver/cp_elf.py", "cluster/carplay/receiver/cp_activation.py"}
JSON_LIMIT = 1024**2
BINARY_LIMIT = 512*1024**2
ROLES = ("manifest", "profile", "installed", "main_jar", "stock_receiver", "jvm_java", "jvm_library")
PENDING = (
    "authorization_and_licenses_independently_reviewed",
    "usb67_provenance_and_exact_archive_member_binding",
    "installed_firmware_fingerprints_and_complete_receiver_inventory",
    "dsi_osgi_and_supplier_java_api_linkage",
    "receiver_and_helper_dynamic_dependencies_and_abi",
    "arm_runtime_discovery_and_linkage",
    "authenticated_owner_gate_surface_transport_and_presentation_evidence",
    "bounded_calls_and_causal_restoration_with_other_providers_unchanged",
)
def report():
    return {"target": TARGET, "native_enabled": False, "state": "AWAITING_AUTHORIZED_INPUTS",
            "checks": {}, "pending": list(PENDING)}
def sha(v):
    return isinstance(v,str) and re.fullmatch(r"[a-f0-9]{64}",v) is not None
def digest_map(v):
    # No path from supplied metadata is treated as an input path.
    return isinstance(v,dict) and bool(v) and all(isinstance(k,str) and k and sha(h) for k,h in v.items())
def local_read(path, *, document=False):
    """Single read-only fd, bounded length, digest + optional JSON/header.
    Final-component symlinks/nonregular files rejected. Caller selects explicit
    local paths; parent directories are not a trust boundary. Change detection
    is best-effort, not an immutable snapshot or a general hostile-file scanner.
    """
    cap=JSON_LIMIT if document else BINARY_LIMIT
    path=Path(path)
    if path.is_symlink():raise ValueError("symbolic link")
    flags=os.O_RDONLY|getattr(os,"O_NOFOLLOW",0)|getattr(os,"O_NONBLOCK",0)
    with os.fdopen(os.open(path,flags),"rb") as stream:
        before=os.fstat(stream.fileno())
        if not stat.S_ISREG(before.st_mode) or not 0<before.st_size<=cap:raise ValueError("unsupported local input")
        digest=hashlib.sha256();total=0;data=bytearray()
        for block in iter(lambda:stream.read(65536),b""):
            total+=len(block)
            if total>cap:raise ValueError("size bound")
            digest.update(block)
            if document:data.extend(block)
            elif len(data)<64:data.extend(block[:64-len(data)])
        after=os.fstat(stream.fileno())
        if total!=before.st_size or (before.st_size,before.st_mtime_ns,before.st_ctime_ns)!=(after.st_size,after.st_mtime_ns,after.st_ctime_ns):
            raise ValueError("input changed")
    return digest.hexdigest(),bytes(data)

def unique_object(pairs):
    result={}
    for key,value in pairs:
        if key in result:raise ValueError("duplicate JSON key")
        result[key]=value
    return result
def reject_constant(_):raise ValueError("nonfinite JSON value")
def decode_document(raw):
    value=json.loads(raw.decode("utf-8"), object_pairs_hook=unique_object,parse_constant=reject_constant)
    if not isinstance(value,dict):raise ValueError("expected JSON object")
    return value

def elf_header(raw):
    """ELF identification/header only. Not a linker or a full ELF validator."""
    if len(raw)<16 or raw[:4]!=b"\x7fELF" or raw[4] not in (1,2) or raw[5] not in (1,2) or raw[6]!=1:
        raise ValueError("invalid ELF identification")
    bits=32 if raw[4]==1 else 64
    order="<" if raw[5]==1 else ">"
    count=52 if bits==32 else 64
    if len(raw)<count:raise ValueError("truncated ELF header")
    kind,machine,version=struct.unpack_from(order+"HHI",raw,16)
    flags=struct.unpack_from(order+"I",raw,36 if bits==32 else 48)[0]
    ehsize=struct.unpack_from(order+"H",raw,40 if bits==32 else 52)[0]
    if version!=1 or ehsize!=count or kind not in (2,3):raise ValueError("invalid executable/library header")
    arch="ARM" if bits==32 and machine==40 else "AARCH64" if bits==64 and machine==183 else "OTHER"
    return {"bits":bits,"endian":"little" if raw[5]==1 else "big","machine":machine,
            "architecture":arch,"type":kind,"flags":flags}
def expect_aarch64(value, *, library=False):
    return value["architecture"]=="AARCH64" and value["endian"]=="little" and (not library or value["type"]==3)

def review(paths, *, authorized=False):
    result=report()
    if not authorized:return result
    checks=result["checks"]
    if set(paths)-set(ROLES):
        result["state"]="INPUT_INVALID";return result
    docs={};hashes={};headers={}
    invalid=False
    for role in ROLES:
        if role not in paths or paths[role] is None:
            checks[role]="MISSING";continue
        try:
            digest,raw=local_read(paths[role],document=role in ("manifest","profile","installed"))
            if role in ("manifest","profile","installed"):docs[role]=decode_document(raw)
            elif role in ("stock_receiver","jvm_java","jvm_library"):headers[role]=elf_header(raw)
            hashes[role]=digest;checks[role]="READ_ONLY"
        except (OSError,ValueError,TypeError,OverflowError,RecursionError):
            checks[role]="UNREADABLE_OR_INVALID";invalid=True
    m,p,i=(docs.get(x) for x in ("manifest","profile","installed"))
    def assertion(key,value):
        checks[key]="NOT_CHECKED" if value is None else "MATCH" if value else "MISMATCH"
    assertion("supplier_main_jar_sha256",None if m is None or "main_jar" not in hashes else
              sha(m.get("main_jar_sha256")) and m["main_jar_sha256"]==hashes["main_jar"])
    assertion("profile_target",None if p is None else p.get("target")==TARGET)
    assertion("profile_release_declaration",None if p is None else p.get("release")==PROFILE_RELEASE)
    assertion("stock_receiver_sha256",None if p is None or "stock_receiver" not in hashes else
              sha(p.get("stock_carplay_sha256")) and p["stock_carplay_sha256"]==hashes["stock_receiver"])
    assertion("profile_firmware_digest_declarations",None if p is None else digest_map(p.get("firmware")))
    assertion("profile_receiver_digest_declarations",None if p is None else digest_map(p.get("files")) and
              RECEIVER_DECLARATIONS.issubset(p["files"]))
    compatibility=i.get("compatibility") if i is not None else None
    assertion("installed_1989_declaration",None if i is None else isinstance(compatibility,dict) and
              compatibility.get("native_variant")=="1989" and compatibility.get("native_enabled") is True)
    manifest_files=i.get("files") if i is not None else None
    assertion("installed_receiver_inventory_declared",None if i is None else isinstance(manifest_files,dict) and
              INSTALLED_DECLARATIONS.issubset(manifest_files))
    for role in ("jvm_java","jvm_library"):
        assertion(role+"_aarch64_header",None if role not in headers else expect_aarch64(headers[role],library=role=="jvm_library"))
    # Published AArch64 verification concerns the JVM. Do not equate receiver
    # ELF header with JVM ABI, nor assert an exact receiver ABI until reviewed.
    checks["receiver_header_architecture"]=headers.get("stock_receiver",{}).get("architecture","NOT_CHECKED")
    checks["receiver_exact_abi"]="REVIEW_REQUIRED"
    if checks["receiver_header_architecture"]=="OTHER":checks["receiver_header_review"]="UNRESOLVED"
    # No raw file contents, local paths, digests from proprietary inputs or
    # metadata values in output. Only safe diagnostic classifications.
    if invalid or "MISMATCH" in checks.values():
        result["state"]="MISMATCH_OR_INVALID"
    elif "MISSING" in checks.values() or "NOT_CHECKED" in checks.values():
        result["state"]="INCOMPLETE_INPUTS"
    elif "UNRESOLVED" in checks.values():
        result["state"]="RECEIVER_ARCHITECTURE_UNRESOLVED"
    else:
        result["state"]="STATIC_REVIEW_REQUIRED"
    return result

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    for role in ROLES:parser.add_argument("--"+role.replace("_","-"),type=Path)
    parser.add_argument("--authorized-copy",action="store_true",help="declare independently authorized local inputs; not proof")
    a=parser.parse_args();paths={role:getattr(a,role) for role in ROLES if getattr(a,role) is not None}
    if paths and not a.authorized_copy:parser.error("explicit local inputs require independent permission and --authorized-copy")
    result=review(paths,authorized=a.authorized_copy and bool(paths))
    print(json.dumps(result,indent=2,sort_keys=True))
    return 2 if result["state"] in ("MISMATCH_OR_INVALID","INPUT_INVALID","INCOMPLETE_INPUTS","RECEIVER_ARCHITECTURE_UNRESOLVED") else 0
if __name__=="__main__":raise SystemExit(main())
