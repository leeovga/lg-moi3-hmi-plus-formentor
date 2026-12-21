#!/usr/bin/env python3
"""Read only local copies of USB19 diagnostics. Never establishes runtime state."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import zipfile

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"usb19"))
from audit_usb19 import Archive, validate_reference, BASE, need, AuditError
MAX_DIAG=2*1024*1024
MAX_REPORT=64*1024
ID=r"[a-z][a-z0-9-]{0,47}"
CANDIDATE=re.compile(rf"CANDIDATE ({ID})\.jar id=({ID})")
ACCEPTED=re.compile(rf"ACCEPTED ({ID}) sha256=([a-f0-9]{{64}})")
ROOT=re.compile(r"\d{8}-\d{6}")
TEMP=re.compile(r"\.hmiplus-[A-Za-z0-9]{1,32}")
KNOWN=("installed.json","status.properties","discovery-report.txt","boot-runtime.log",
       "guard.status","transport.status","hmiplus-boot.log","result.txt")

def reference(path):
    need(path.is_file() and not path.is_symlink() and path.stat().st_size<=128*1024*1024,
         "unsupported reference")
    with zipfile.ZipFile(path) as z:
        a=Archive(z)
        info=validate_reference(a)
        return info["release"],{m["id"]:m["sha256"] for m in a.json(BASE+"manifest.json")["modules"]}

def compare_report(data,expected):
    need(0<len(data)<=MAX_REPORT,"report size")
    text=data.decode("ascii")
    need(all(32<=ord(c)<=126 or c in "\n\r" for c in text),"report encoding")
    text=text.replace("\r\n","\n")
    need("\r" not in text,"bad line ending")
    candidates=set(); accepted={}; rejections=0; stage="candidates"
    for line in text.splitlines():
        c=CANDIDATE.fullmatch(line)
        a=ACCEPTED.fullmatch(line)
        if c:
            need(stage=="candidates" and c[1]==c[2] and c[2] not in candidates,"ambiguous candidate")
            candidates.add(c[2])
        elif a:
            stage="accepted"
            need(a[1] in candidates and a[1] not in accepted,"ambiguous acceptance")
            accepted[a[1]]=a[2]
        elif line.startswith("REJECTED ") and len(line)>9:
            rejections+=1
        else:
            raise AuditError("unknown discovery line")
    matches=sum(accepted.get(m)==digest for m,digest in expected.items())
    exact=(not rejections and set(expected)==set(accepted)==candidates and matches==len(expected))
    return {"state":"REFERENCE_MATCH" if exact else "REVIEW_REQUIRED",
            "expected_modules":len(expected),"candidate_count":len(candidates),
            "accepted_count":len(accepted),"matching_hashes":matches,
            "rejection_count":rejections}

def review_export(path,expected):
    result={"diagnostic_files":{name:"MISSING" for name in KNOWN},
            "discovery":None,"state":"NO_DISCOVERY_EVIDENCE",
            "runtime_verified":False,"carplay_resize_verified":False,
            "vehicle_test_allowed":False}
    try:
        need(path.is_file() and not path.is_symlink() and path.stat().st_size<=MAX_DIAG,"archive size/type")
        with zipfile.ZipFile(path) as z:
            need(sum(i.file_size for i in z.infolist())<=MAX_DIAG,"expanded size")
            a=Archive(z)
            roots={n.split("/")[0] for n in a.members}
            need(len(roots)==1 and ROOT.fullmatch(next(iter(roots))) is not None,"export root")
            root=next(iter(roots)); report=[]
            for n,i in a.members.items():
                filename=n[len(root)+1:]
                need(n.startswith(root+"/") and "/" not in filename,"unexpected export structure")
                if filename in KNOWN:
                    result["diagnostic_files"][filename]="NONEMPTY" if i.file_size else "EMPTY"
                if i.file_size and (filename=="discovery-report.txt" or TEMP.fullmatch(filename)):
                    need(i.file_size<=MAX_REPORT,"report size")
                    data=a.read(n)
                    if filename=="discovery-report.txt" or data.startswith((b"CANDIDATE ",b"REJECTED ")):
                        report.append(data)
            need(len(report)<=1,"ambiguous reports")
            if report:
                result["discovery"]=compare_report(report[0],expected)
                result["state"]=result["discovery"]["state"]
    except (OSError,ValueError,TypeError,RuntimeError,zipfile.BadZipFile):
        result["state"]="REJECTED"
        result["discovery"]=None
    return result

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("reference",type=Path,help="local USB19 package copy")
    p.add_argument("exports",nargs="+",type=Path,help="local diagnostic ZIP copies")
    args=p.parse_args()
    try:
        version,expected=reference(args.reference)
        r={"reference":version,"source":"LOCAL_UNAUTHENTICATED_COPIES",
           "exports":[review_export(f,expected) for f in args.exports],
           "prestart_discovery_only":True,"vehicle_test_allowed":False}
        print(json.dumps(r,indent=2))
        return 2 if any(x["state"] in ("REJECTED","REVIEW_REQUIRED") for x in r["exports"]) else 0
    except (OSError,ValueError,RuntimeError,KeyError,TypeError,zipfile.BadZipFile):
        print(json.dumps({"state":"REFERENCE_REJECTED","vehicle_test_allowed":False}))
        return 2
if __name__=="__main__": raise SystemExit(main())
