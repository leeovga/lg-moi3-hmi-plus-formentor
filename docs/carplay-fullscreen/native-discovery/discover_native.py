#!/usr/bin/env python3
"""Local-only symbol inventory for an authorized, matched MOI3 reference.
Reads Java constant pools, not executable classes. No runtime, no vehicle I/O,
no install, and never enables a feature. Treat results as search leads only.
"""
import argparse
import hashlib
import io
import json
from pathlib import Path
import re
import stat
import struct
import sys
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'usb19'))
from audit_usb19 import Archive, BASE, PREFIX, MAIN, validate_reference, need, AuditError, canonical, is_hash, REQUIRED_MODULES

MAX_FILE = 256 * 1024 * 1024
MAX_CLASS = 8 * 1024 * 1024
MAX_JAR_ENTRIES = 150_000
MAX_JAR_BYTES = 512 * 1024 * 1024
MAX_ROWS = 120
STOCK = {
    'main': MAIN,
    'viewhandler': '/vw/hmi/Resources/skin2/viewhandler.jar',
    'receiver': '/lge/app_rw/lib64/libreceiver-lib.so',
    'dsi': '/lge/hmi/jar/MIBHMI-DSI.jar',
    'osgi': '/vw/hmi/lib/osgi.jar',
}
# Exact identifiers only. No raw constant strings, resource text, dumps or data.
SYMBOL = re.compile(r'[A-Za-z0-9_$/<>.;\[()\]!-]{1,400}\Z')
CP = re.compile(r'carplay|full.?link|smartphone.?integration|smartlink|app.?connect|phone.?projection', re.I)
AREA = re.compile(r'view.?area|safe.?area|canvas|viewport|screen.?area|display.?area|display.?rect|surface|geometry|resolution|dimension|bounds', re.I)
CHANGE = re.compile(r'^(?:set|change|update|resize|switch|request|select|apply|configure|transition|notify|register)', re.I)
BAR = re.compile(r'menubar|sidebar|statusbar|tabbar|controlcenter', re.I)
EXIT = re.compile(r'always.?available|return.?to|exit|dismiss|restore|leave', re.I)
TOUCH = re.compile(r'touch|input.?map|hit.?test', re.I)
SENSOR = re.compile(r'proximity|approximated', re.I)

class ClassReader:
    def __init__(self, data):
        self.data = memoryview(data)
        self.offset = 0
    def grab(self, n):
        need(n>=0 and self.offset+n<=len(self.data), 'truncated class')
        v = self.data[self.offset:self.offset+n]
        self.offset += n
        return v
    def u1(self): return self.grab(1)[0]
    def u2(self): return struct.unpack('>H',self.grab(2))[0]
    def u4(self): return struct.unpack('>I',self.grab(4))[0]

def parse_class(data):
    r=ClassReader(data)
    need(r.u4()==0xcafebabe,'invalid class magic')
    r.u2(); major=r.u2()
    need(45<=major<=70,'unrecognized class version')
    count=r.u2(); need(count>1,'empty constant pool')
    pool=[None]*count
    i=1
    while i<count:
        tag=r.u1()
        if tag==1:
            # Class symbols in this scan are ASCII; discard other modified UTF-8
            # strings without decoding/transmitting them.
            b=bytes(r.grab(r.u2())); v=b.decode('ascii') if b.isascii() else ''
        elif tag in (3,4): v=bytes(r.grab(4))
        elif tag in (5,6):
            v=bytes(r.grab(8)); need(i+1<count,'bad wide constant'); pool[i]=(tag,v); i+=2; continue
        elif tag in (7,8,16,19,20): v=r.u2()
        elif tag in (9,10,11,12,17,18): v=(r.u2(),r.u2())
        elif tag==15: v=(r.u1(),r.u2())
        else: raise AuditError('unrecognized constant pool tag')
        pool[i]=(tag,v);i+=1
    def item(idx, expected):
        need(0<idx<count and pool[idx] is not None and pool[idx][0]==expected,'invalid constant pool link')
        return pool[idx][1]
    def string(idx): return item(idx,1)
    def cls(idx): return string(item(idx,7))
    r.u2(); name=cls(r.u2()); r.u2()
    need(SYMBOL.fullmatch(name) is not None,'non-ASCII class name')
    r.grab(2*r.u2()) # interfaces
    def skip_attrs():
        for _ in range(r.u2()):r.u2();r.grab(r.u4())
    # Declared fields and methods, and typed refs. Only method symbols, no code.
    for _ in range(r.u2()):r.grab(6);skip_attrs()
    declarations=[]
    for _ in range(r.u2()):
        r.u2();n=string(r.u2());d=string(r.u2());skip_attrs()
        if SYMBOL.fullmatch(n) and SYMBOL.fullmatch(d): declarations.append((name,n,'declared',d))
    skip_attrs(); need(r.offset==len(r.data),'trailing class bytes')
    refs=[]
    for i,entry in enumerate(pool):
        if entry is None:continue
        if entry[0]==7:
            owner=cls(i)
            if SYMBOL.fullmatch(owner) and not owner.startswith('['):
                refs.append((owner,'<class>','class-ref',''))
            continue
        if entry[0] not in (9,10,11): continue
        c,nt=entry[1]; owner=cls(c); n,d=map(string,item(nt,12))
        if all(SYMBOL.fullmatch(s) for s in (owner,n,d)):
            refs.append((owner,n,'field-ref' if entry[0]==9 else 'method-ref',d))
    return name,declarations+refs

def classify(source,owner,name,kind):
    """Use owner/member semantics, not raw strings or globally co-occurring terms."""
    projection=bool(CP.search(owner) or CP.search(name))
    categories=[]
    if kind=='class-ref':
        if projection:categories.append('projection-class-lead')
        if BAR.search(owner):categories.append('native-bar-class-lead')
        if AREA.search(owner) and CP.search(source):categories.append('projection-area-context')
        return categories
    if not projection and 'projection' in (owner+' '+name).lower() and not re.search(r'graphics|matrix|transform|mesh|shader|moi3/performance', source+' '+owner+' '+name,re.I):
        categories.append('generic-projection-lead')
    if not projection and CP.search(source) and AREA.search(owner+' '+name):
        categories.append('projection-area-context')
    if projection and AREA.search(name):
        categories.append('projection-area-operation' if CHANGE.search(name) and kind in ('declared','method-ref') else 'projection-area-reference')
    if projection and EXIT.search(name): categories.append('projection-exit-reference')
    if projection and TOUCH.search(name): categories.append('projection-touch-reference')
    if projection and not categories: categories.append('projection-identity-reference')
    if BAR.search(owner) and (CP.search(source) or CP.search(name)):
        categories.append('projection-bar-context')
    if BAR.search(owner) and (AREA.search(name) or CHANGE.search(name)):
        categories.append('native-bar-reference')
    if SENSOR.search(name) and (kind=='field-ref' or kind=='declared' or kind=='method-ref'):
        categories.append('sensor-reference')
    return categories

def scan_jar(data):
    counts={}; hits=set(); classes=0; invalid=0
    with zipfile.ZipFile(io.BytesIO(data)) as jar:
        infos=jar.infolist()
        need(len(infos)<=MAX_JAR_ENTRIES and sum(x.file_size for x in infos)<=MAX_JAR_BYTES,'JAR limit exceeded')
        seen=set()
        for item in infos:
            n=item.filename.rstrip('/')
            need(canonical(n) and n not in seen and not stat.S_ISLNK(item.external_attr>>16) and not item.flag_bits&1,'unsafe JAR member')
            seen.add(n)
            if item.is_dir() or not n.endswith('.class'):continue
            need(item.file_size<=MAX_CLASS,'class size limit')
            try:
                source,symbols=parse_class(jar.read(item))
                need(n==source+'.class','class path/name mismatch')
                classes+=1
            except (AuditError,ValueError,TypeError,struct.error):
                invalid+=1;continue
            for owner,name,kind,descriptor in symbols:
                for category in classify(source,owner,name,kind):
                    # No string constants, method bodies, descriptors or private file paths in output.
                    hits.add((category,source,owner,name,kind))
    for row in hits:counts[row[0]]=counts.get(row[0],0)+1
    return {'classes_parsed':classes,'classes_unparsed':invalid,'counts':dict(sorted(counts.items())),
            'rows':[dict(zip(('category','class','owner','member','kind'),r)) for r in sorted(hits)[:MAX_ROWS]],
            'rows_truncated':len(hits)>MAX_ROWS}

def hash_regular(path,root):
    # Local reference mirror only. Reject symlinks in path or escaping its root.
    p=root
    for part in path.relative_to(root).parts:
        p=p/part
        need(not p.is_symlink(),'symlink in reference path')
    need(path.is_file() and path.stat().st_size<=MAX_FILE,'invalid reference file')
    with path.open('rb') as f:
        data=f.read(MAX_FILE+1)
    need(len(data)<=MAX_FILE,'reference file exceeds limit')
    return hashlib.sha256(data).hexdigest(),data

def inventory(archive_path,root=None,extra_digest=None):
    extra_digest=extra_digest or {}
    need(set(extra_digest)<= {'dsi','osgi'} and all(is_hash(v) for v in extra_digest.values()),'invalid external digest')
    need(Path(archive_path).stat().st_size<=128*1024*1024,'reference ZIP limit')
    with zipfile.ZipFile(archive_path) as z:
        a=Archive(z);reference=validate_reference(a)
        p=a.json(PREFIX+'package.json')
        expected=p['stock']
        overlay={}
        for n in sorted([BASE+'loader.jar']+[BASE+'modules/'+m+'.jar' for m in REQUIRED_MODULES]):
            overlay[n.rsplit('/',1)[1]]=scan_jar(a.read(n))
    if root is not None:
        need(root.is_dir() and not root.is_symlink(),'stock root must be a local directory')
        root=root.resolve()
    stock={}
    for label,relative in STOCK.items():
        digest=expected.get(relative) if label not in ('dsi','osgi') else extra_digest.get(label)
        need(digest is None or is_hash(digest),'invalid stock digest')
        row={'hash_reference':'USB19_MANIFEST' if label not in ('dsi','osgi') and digest else ('OPERATOR_SUPPLIED' if digest else 'NONE'),
             'status':'MISSING','symbols':None}
        stock[label]=row
        if root is None:continue
        file=root/relative.lstrip('/')
        if not file.exists() and not file.is_symlink():continue
        if not digest: row['status']='NO_TRUSTED_DIGEST';continue
        try:
            actual,data=hash_regular(file,root)
            if actual!=digest:row['status']='HASH_MISMATCH';continue
            row['status']='HASH_MATCH'
            if label!='receiver':
                row['symbols']=scan_jar(data)
                if row['symbols']['classes_unparsed'] or not row['symbols']['classes_parsed']:
                    row['status']='HASH_MATCH_INCOMPLETE_SCAN'
            else:row['status']='HASH_MATCH' if data.startswith(b'\x7fELF') else 'INVALID_ELF'
        except (OSError,ValueError,TypeError,zipfile.BadZipFile,RuntimeError):row['status']='INVALID_REFERENCE'
    return {'reference':reference,'overlay':overlay,'stock':stock,
            'static_scan_only':True,'native_resize_verified':False,'native_return_verified':False,
            'vehicle_test_allowed':False,'state':'NATIVE_INTERFACE_NOT_VERIFIED'}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('usb19',type=Path)
    p.add_argument('--stock-root',type=Path,help='local, authorized stock mirror; do not upload it')
    p.add_argument('--dsi-sha256',help='digest from an independently trusted reference, not self-computed from an unknown file')
    p.add_argument('--osgi-sha256',help='digest from an independently trusted reference')
    args=p.parse_args()
    extra={k:v for k,v in [('dsi',args.dsi_sha256),('osgi',args.osgi_sha256)] if v is not None}
    try:
        report=inventory(args.usb19,args.stock_root,extra)
    except (OSError,ValueError,TypeError,KeyError,AttributeError,zipfile.BadZipFile,RuntimeError) as e:
        print(json.dumps({'state':'REJECTED','vehicle_test_allowed':False,'error':str(e)},indent=2));return 2
    print(json.dumps(report,indent=2));return 0
if __name__=='__main__':raise SystemExit(main())
