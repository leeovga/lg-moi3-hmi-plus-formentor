#!/usr/bin/env python3
"""Read-only, offline USB67 archive name inventory, not native authorization.

The CLI pins the reference checksum published in BUILD.md. It never downloads,
extracts, imports, executes or reads archived member contents; a matching hash
alone is not permission, compatibility, or proof of a functioning receiver.
"""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import stat
import zipfile

REFERENCE_SHA256 = "302f4d4d7a815ba29b1a6eaca036d2cfebe19b53e607d6d9f7481b56b1be77ce"
LIMIT = 16 * 1024**3  # chosen reviewer resource bound, not a firmware limit
MAX_MEMBERS = 100_000
# Names evidenced in public source; packaging structure beyond those names
# is not asserted. Multiple matches are ambiguous and require review.
REQUIRED = {
    "hmi_manifest": "HMI+/system/hmi/manifest.json",
    "installer_engine": "engine.py",
    "receiver_profile": "carplay-receiver-profile.json",
    "receiver_elf_helper": "cp_elf.py",
    "receiver_activation": "cp_activation.py",
    "receiver_control": "carplay-receiver-control.py",
    "trial_supervision": "carplay-vehicle-trial.py",
    "native_cluster_helper": "cluster-live-carplay",
    "native_contract_probe": "cp_native_contracts",
    "native_patch_probe": "cp_patch_probe",
}
PENDING_EVIDENCE = [
    "authorization_and_component_licenses",
    "installed_manifest_and_exact_firmware_fingerprints",
    "supplier_jar_and_arm_linkage",
    "native_owner_lock_and_atomic_revalidation",
    "boot_surface_and_transport_identity",
    "independent_renderer_presentation_and_freshness",
    "causal_recovery_readback_and_other_providers_unchanged",
]
def pending():
    return {"state":"AWAITING_AUTHORIZED_REFERENCE", "expected_reference_sha256":REFERENCE_SHA256,
            "slots":dict.fromkeys(REQUIRED,"NOT_INSPECTED"),"pending_evidence":PENDING_EVIDENCE,
            "native_enabled":False}

def inspect_reference(path, expected=REFERENCE_SHA256, *, authorized=False):
    """expected is injectable by synthetic unit tests, never a CLI option."""
    result=pending()
    if not authorized:
        return result
    if not re.fullmatch(r"[a-f0-9]{64}",expected):
        raise ValueError("invalid expected checksum")
    result["expected_reference_sha256"]=expected
    path=Path(path)
    try:
        # Keep the same opened read-only file for hash and ZIP central directory.
        import os
        flags=os.O_RDONLY | getattr(os,"O_NOFOLLOW",0) | getattr(os,"O_NONBLOCK",0)
        if path.is_symlink():raise ValueError("unsupported archive")
        with os.fdopen(os.open(path,flags),"rb") as stream:
            before=os.fstat(stream.fileno())
            if not stat.S_ISREG(before.st_mode) or before.st_size>LIMIT:
                raise ValueError("unsupported archive")
            digest=hashlib.sha256()
            for chunk in iter(lambda:stream.read(1024*1024),b""):
                digest.update(chunk)
                if stream.tell()>LIMIT:raise ValueError("resource bound")
            if digest.hexdigest()!=expected:
                result["state"]="REFERENCE_HASH_MISMATCH"
                return result
            stream.seek(0)
            matches=dict.fromkeys(REQUIRED,0)
            seen=set()
            with zipfile.ZipFile(stream,"r") as archive:
                infos=archive.infolist()
                if len(infos)>MAX_MEMBERS:raise ValueError("member limit")
                for info in infos:
                    name=info.filename
                    # Central-directory metadata only; no member contents.
                    normalized=name.rstrip("/")
                    parts=normalized.split("/")
                    ftype=stat.S_IFMT(info.external_attr>>16) if info.create_system==3 else 0
                    if (not normalized or "\\" in name or name.startswith("/") or re.match(r"^[A-Za-z]:",name)
                            or any(p in ("",".","..") for p in parts)
                            or any(ord(c)<32 or ord(c)==127 for c in name)
                            or info.orig_filename!=name or ftype not in (0,stat.S_IFREG,stat.S_IFDIR)
                            or bool(info.flag_bits&1)):
                        raise ValueError("unsupported member metadata")
                    key=normalized.casefold()
                    if key in seen:raise ValueError("duplicate or case collision")
                    seen.add(key)
                    if info.is_dir():continue
                    for slot,needle in REQUIRED.items():
                        if ("/" in needle and (normalized==needle or normalized.endswith("/"+needle))
                                or "/" not in needle and PurePosixPath(normalized).name==needle):
                            matches[slot]+=1
            after=os.fstat(stream.fileno())
            if (before.st_size,before.st_mtime_ns)!=(after.st_size,after.st_mtime_ns):
                raise ValueError("archive changed")
            result["slots"]={k:"NAME_FOUND" if n==1 else "AMBIGUOUS" if n>1 else "NOT_FOUND" for k,n in matches.items()}
            result["state"]="REFERENCE_MATCH_REVIEW_REQUIRED" if all(n==1 for n in matches.values()) else "REFERENCE_MATCH_INCOMPLETE_INVENTORY"
            return result
    except (OSError,ValueError,zipfile.BadZipFile,RuntimeError,OverflowError,UnicodeError):
        result["state"]="REFERENCE_UNREADABLE_OR_UNSUPPORTED"
        return result

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference",type=Path,help="local, independently authorized reference ZIP")
    parser.add_argument("--authorized-copy",action="store_true",help="declare you have permission to inspect this copy; not proof of license")
    args=parser.parse_args()
    if args.reference and not args.authorized_copy:
        parser.error("--reference requires --authorized-copy; do not inspect an unauthorized package")
    result=inspect_reference(args.reference,authorized=True) if args.reference else pending()
    print(json.dumps(result,indent=2,sort_keys=True))
    return 0 if result["state"] in ("AWAITING_AUTHORIZED_REFERENCE","REFERENCE_MATCH_REVIEW_REQUIRED") else 2
if __name__=="__main__":
    raise SystemExit(main())
