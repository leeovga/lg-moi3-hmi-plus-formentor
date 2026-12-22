#!/usr/bin/env python3
"""Read-only inventory of candidate display/surface declarations in USB19."""
from catalog_projection import parse_projection, scan_overlay, audit_with, main

PREFIX = "generated.de.vw.mib.appadapter.nav2.lib.rsi.resource.displaymanagement."
TYPES = {
    "GeneratedDisplay": {
        "getCurrentVisibleSurfaces": "List<RenderingSurface>",
        "getRenderingSurfaces": "List<RenderingSurface>",
        "getWidth": "Integer",
        "getHeight": "Integer",
        "getControlClient": "String",
    },
    "GeneratedRenderingSurface": {
        "getWidth": "Integer",
        "getHeight": "Integer",
        "getTopLeftX": "Integer",
        "getTopLeftY": "Integer",
        "getDisplay": "Display",
        "getInternalIdentifier": "String",
    },
}
EXPECTED = {}
for owner, getters in TYPES.items():
    for name, typ in getters.items():
        key=("RSI","resource/displaymanagement",PREFIX+owner,"getters",name)
        label=owner+"_"+name
        EXPECTED[key]=(label,typ)
        EXPECTED[key[:-1]+(name+"Opt",)]=(label+"Opt","Optional<"+typ+">")

# Inspect exact owner/member names and only erased descriptors justified by
# primitive wrappers, strings, Java List or Optional. The supplier-specific
# Display return type is deliberately not guessed.
OWNERS={key[2].replace(".","/") for key in EXPECTED}
MEMBERS={}
for key, (_,typ) in EXPECTED.items():
    ret = ("Ljava/util/Optional;" if typ.startswith("Optional<") else
           "Ljava/util/List;" if typ.startswith("List<") else
           "Ljava/lang/Integer;" if typ=="Integer" else
           "Ljava/lang/String;" if typ=="String" else None)
    MEMBERS[(key[2].replace(".","/"),key[4])]=("method-ref","()"+ret) if ret else None

def parse_composition(data):
    report=parse_projection(data,EXPECTED)
    report["surface_mapping_verified"]=False
    report["priority_verified"]=False
    return report

def scan_composition(data):
    report=scan_overlay(data,OWNERS,MEMBERS,None)
    report.pop("asl_nested_refs")
    return report

def audit(path):
    return audit_with(path,parse_composition,scan_composition)

if __name__=="__main__":
    raise SystemExit(main(audit))
