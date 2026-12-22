#!/usr/bin/env python3
"""Read-only, exact projection declarations and overlay consumer inventory."""
import argparse
import io
import json
from pathlib import Path
import stat
import struct
import zipfile

from catalog_proximity import (read_catalog, MAX_CATALOG, MAX_ROWS, MODULE_SHA256,
                               MAX_JAR_ENTRIES, MAX_JAR_TOTAL)
from verify_provider import (Archive, BASE, USB19_MAIN_SHA256, validate_reference,
                             canonical, need)
from audit_usb19 import sha, MAX_TOTAL, REQUIRED_MODULES
from discover_native import parse_class, MAX_CLASS

ASL = "de.vw.mib.asl.clientapi.smartphoneintegration.baseservice.SmartphoneIntegrationBaseApi"
STREAM_SIGNATURE = ("int codecWidth, int codecHeight, int canvasWidth, int canvasHeight, "
                    "int canvasOffsetX, int canvasOffsetY, int validFlag")
NAMESPACES = {"carplay": "DSICarplayListener", "carplay2": "DSICarplay2Listener"}
FIELDS = ("videoResolutionX", "videoResolutionY", "windowResolutionX", "windowResolutionY",
          "windowOffsetX", "windowOffsetY", "touchpadXResolution", "touchpadYResolution",
          "windowTouchScreenCoordinates")
ASL_TYPES = {
    "getIsCarPlayProjectionVisible": "boolean", "isIsCarPlayProjectionVisibleValid": "boolean",
    "getIsAndroidAutoProjectionVisible": "boolean", "isIsAndroidAutoProjectionVisibleValid": "boolean",
    "getConnectionMethod": "int", "isConnectionMethodValid": "boolean",
}
EXPECTED = {}
for domain, listener in NAMESPACES.items():
    prefix = "org.dsi.ifc."+domain+"."
    EXPECTED[("DSI", domain, prefix+listener, "updates", "updateStreamParameters")] = (
        domain+"_stream", STREAM_SIGNATURE)
    for field in FIELDS:
        EXPECTED[("DSI", domain, prefix+"ServiceConfiguration", "fields", field)] = (
            domain+"_"+field, "boolean" if field=="windowTouchScreenCoordinates" else "int")
for name, typ in ASL_TYPES.items():
    EXPECTED[("ASL client API", "smartphoneintegration", ASL, "getters", name)] = ("asl_"+name, typ)

OWNERS = {key[2].replace(".", "/") for key in EXPECTED}
MEMBERS = {}
for key, (_, typ) in EXPECTED.items():
    expected = "(IIIIIII)V" if key[3]=="updates" else ("Z" if typ=="boolean" else "I")
    if key[3]=="getters": expected="()"+expected
    MEMBERS[(key[2].replace(".", "/"), key[4])] = (
        "field-ref" if key[3]=="fields" else "method-ref", expected)
# ASL attribute interfaces are not proven by a catalog declaration. Count
# typed references to the exact base API and its nested types separately;
# do not infer a subscription API or any implementation from their names.
ASL_OWNER = ASL.replace(".", "/")

def parse_projection(data, expected=EXPECTED):
    need(len(data)<=MAX_CATALOG, "catalog size")
    lines=data.decode("utf-8").splitlines()
    need(lines and lines[0]=="# data-monitor-catalog-v1" and len(lines)-1<=MAX_ROWS, "catalog header or limit")
    ids=set(); found={}; admitted=0
    for line in lines[1:]:
        p=line.split("\t")
        need(len(p)==10 and p[0] and p[0] not in ids, "invalid declaration")
        ids.add(p[0]); need(p[8] in ("0","1") and p[9] in ("0","1"),"invalid flags")
        key=tuple(p[1:6])
        if key not in expected: continue
        label, typ=expected[key]
        need(typ==p[6] and label not in found,"signature drift or duplicate")
        found[label]={"vehicle":p[8]=="1","provider":p[9]=="1"}
        admitted+=int(p[8]=="1" and key[0] in ("DSI","ASL client API"))
    need(len(found)==len(expected),"incomplete catalog declarations")
    return {"catalog_rows":len(ids),"matched_declarations":len(found),"declarations":found,
            "logger_group_admission_count":admitted,
            "evidence":"STATIC_DECLARATIONS_ONLY","vehicle_test_allowed":False,
            "native_resize_verified":False,"actual_geometry_verified":False}

def scan_overlay(data, owners=OWNERS, members=MEMBERS, nested_owner=ASL_OWNER):
    count=0; type_refs=0; member_refs=0; name_only=0; asl_nested_refs=0; defined=0
    with zipfile.ZipFile(io.BytesIO(data)) as jar:
        infos=jar.infolist()
        need(len(infos)<=MAX_JAR_ENTRIES and sum(i.file_size for i in infos)<=MAX_JAR_TOTAL,"JAR limits")
        seen=set()
        for i in infos:
            n=i.filename.rstrip("/")
            need(canonical(n) and n not in seen and not stat.S_ISLNK(i.external_attr>>16)
                 and not i.flag_bits&1,"invalid JAR member")
            seen.add(n)
            if not n.endswith(".class") or i.is_dir(): continue
            need(i.file_size<=MAX_CLASS,"class limit")
            src,symbols=parse_class(jar.read(i))
            need(n==src+".class","class path mismatch")
            count+=1
            if src in owners or (nested_owner is not None and src.startswith(nested_owner+"$")): defined+=1
            for owner,name,kind,descriptor in set(symbols):
                if kind=="class-ref" and owner in owners: type_refs+=1
                if kind in ("method-ref","field-ref") and (owner,name) in members:
                    if members[(owner,name)]==(kind,descriptor): member_refs+=1
                    else: name_only+=1
                if kind in ("class-ref","method-ref","field-ref") and nested_owner is not None and owner.startswith(nested_owner+"$"): asl_nested_refs+=1
    return {"classes":count,"candidate_type_refs":type_refs,"candidate_member_refs":member_refs,
            "candidate_name_only_refs":name_only,"asl_nested_refs":asl_nested_refs,"candidate_definitions":defined}

def audit_with(path, parser, scanner):
    need(Path(path).stat().st_size<=MAX_TOTAL,"reference ZIP limit")
    with zipfile.ZipFile(path) as z:
        a=Archive(z); summary=validate_reference(a)
        need(a.json(BASE+"manifest.json")["main_jar_sha256"]==USB19_MAIN_SHA256,"reference main differs")
        jar=a.read(BASE+"modules/datamonitor.jar")
        need(sha(jar)==MODULE_SHA256,"reference module differs")
        report=parser(read_catalog(jar))
        scans=[scanner(a.read(BASE+"modules/"+m+".jar")) for m in sorted(REQUIRED_MODULES)]
        report["overlays_scanned"]=len(scans)
        report["overlay_scan"]={key:sum(s[key] for s in scans) for key in scans[0]}
        report["reference"]=summary
        report["runtime_binding_verified"]=False
        return report

def audit(path):
    return audit_with(path, parse_projection, scan_overlay)

def main(audit_func=audit):
    parser=argparse.ArgumentParser(description=__doc__); parser.add_argument("usb19",type=Path)
    try: result=audit_func(parser.parse_args().usb19)
    except (OSError,ValueError,TypeError,KeyError,AttributeError,IndexError,struct.error,RuntimeError,zipfile.BadZipFile):
        print(json.dumps({"evidence":"REFERENCE_REJECTED","vehicle_test_allowed":False})); return 2
    print(json.dumps(result,indent=2,sort_keys=True));return 0

if __name__=="__main__": raise SystemExit(main())
