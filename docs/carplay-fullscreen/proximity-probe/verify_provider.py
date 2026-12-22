#!/usr/bin/env python3
"""Offline ABI preflight for an authorized, local stock reference. No runtime or installer."""
import argparse
import io
import json
import os
from pathlib import Path
import shutil
import stat
import struct
import subprocess
import sys
import tempfile
import zipfile

ROOT=Path(__file__).resolve().parent
sys.path[:0]=[str(ROOT.parent/'native-discovery'),str(ROOT.parent/'usb19')]
from discover_native import (parse_class, hash_regular, MAX_JAR_BYTES, MAX_JAR_ENTRIES,
                              MAX_CLASS, STOCK)
from audit_usb19 import Archive, BASE, PREFIX, MAIN, validate_reference, need, AuditError, canonical, is_hash

# The USB19 copy already checked in this development. A matching digest is
# reference consistency, not supplier signature, provenance or permission.
USB19_MAIN_SHA256='af2412ae4674fef3f69868a3a5b0ace6cfe5008a3583d57c0ec02a951afe85db'
COMMON='de/vw/mib/hmi/internal/CommonHmiServices'
POOL='de/vw/mib/datapool/GlobalAslDatapool'
OBSERVER='de/vw/mib/datapool/ModelDatapoolObserver'
PROPERTY='generated/de/vw/mib/asl/internal/system/ASLSystemPropertyManager'
LOCAL='de/vw/mib/datapool/LocalDataSet'
EXPECTED_CLASSES={COMMON,POOL,OBSERVER,PROPERTY}
EXPECTED_REFS={
    (COMMON,'getGlobalAslDatapool','method-ref','()L'+POOL+';'),
    (POOL,'getBoolean','method-ref','(IZ)Z'),
    (POOL,'registerObserver','method-ref','(IL'+OBSERVER+';Z)V'),
    (POOL,'unregisterObserver','method-ref','(IL'+OBSERVER+';)V'),
}
MAX_REPORT=40
SOURCES=('GlobalProximityProbe.java','Moi3ProximitySource.java','HostProximitySession.java')
CHECK_SOURCE='''package moi3.fullscreen.diagnostic;
import static generated.de.vw.mib.asl.internal.system.ASLSystemPropertyManager.APPROXIMATED;
final class ProviderPropertyCheck {
    // Duplicate case if the constant is wrong; non-constant case if not static final.
    static void neverCalled() { switch (0) { case 0: break; case APPROXIMATED == 1647 ? 1 : 0: break; } }
}
'''


def inspect_jar(data):
    """Strict bounded archive screening, then symbol inventory; no classloading."""
    found=set(); candidate_returns=set(); consumers=set(); declarations=set()
    count=0; invalid=0
    with zipfile.ZipFile(io.BytesIO(data)) as jar:
        infos=jar.infolist()
        need(len(infos)<=MAX_JAR_ENTRIES and sum(i.file_size for i in infos)<=MAX_JAR_BYTES,'archive limit')
        seen=set();manifest_seen=False
        for item in infos:
            name=item.filename.rstrip('/')
            need(canonical(name) and name not in seen and not stat.S_ISLNK(item.external_attr>>16) and not item.flag_bits&1,'invalid archive member')
            seen.add(name)
            if item.is_dir():continue
            # No manifest-directed classpath or mixed-version class definitions.
            if name.upper()=='META-INF/MANIFEST.MF':
                need(not manifest_seen,'duplicate manifest');manifest_seen=True
                need(item.file_size<=65536,'manifest limit')
                manifest=jar.read(item).replace(b'\r\n',b'\n').replace(b'\r',b'\n').lower()
                need(not any(line.startswith((b'class-path:',b'multi-release:')) for line in manifest.split(b'\n')),'external/multi-release classpath not allowed')
            if not name.endswith('.class'):continue
            need(item.file_size<=MAX_CLASS and not name.startswith('META-INF/versions/'),'class limit or versioned class')
            try:
                owner, symbols=parse_class(jar.read(item))
                need(name==owner+'.class','class path/name mismatch')
            except (AuditError,ValueError,TypeError,IndexError,struct.error):
                invalid+=1;continue
            count+=1
            if owner in EXPECTED_CLASSES:found.add(owner)
            for decl,name,kind,desc in symbols:
                # Only typed methods, never text/string constants or method bodies.
                if kind=='declared':
                    if decl in EXPECTED_CLASSES:declarations.add((decl,name,desc))
                    if name!='<init>' and any(desc.endswith(')L'+typ+';') for typ in (COMMON,POOL,LOCAL)):
                        candidate_returns.add((owner,name,desc))
                elif kind=='method-ref' and name=='getGlobalAslDatapool' and decl in (COMMON,LOCAL):
                    consumers.add((owner,decl,name))
    return {'classes_parsed':count,'classes_unparsed':invalid,'required_definitions':sorted(found),
            'return_candidates_count':len(candidate_returns),'return_candidates':sorted(candidate_returns)[:MAX_REPORT],
            'consumer_count':len(consumers),'consumers':sorted(consumers)[:MAX_REPORT],
            'required_type_declared_method_count':len(declarations),
            'symbolic_only':True,'service_registration_verified':False}


def compiler_env():
    env=os.environ.copy()
    for key in ('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','JDK_JAVAC_OPTIONS','_JAVA_OPTIONS','CLASSPATH'):
        env.pop(key,None)
    return env


def javac_command():
    found=shutil.which('javac')
    return [found] if found else ['java','-m','jdk.compiler/com.sun.tools.javac.Main']


def compile_sources(jars):
    """Private temporary classfiles, no provider execution or packaged artifact.

    Call only after hash checks and archive screening. No test fixture sources
    or classpath entry from the checkout is used. Unit tests exercise this
    function separately with explicitly synthetic jars.
    """
    with tempfile.TemporaryDirectory(prefix='moi3-provider-abi-') as name:
        tmp=Path(name);out=tmp/'out';out.mkdir();empty=tmp/'empty';empty.mkdir()
        copied=[]
        for num, data in enumerate(jars):
            p=tmp/('input-'+str(num)+'.jar');p.write_bytes(data);copied.append(str(p))
        guard=tmp/'ProviderPropertyCheck.java';guard.write_text(CHECK_SOURCE,encoding='utf-8')
        args=['-encoding','UTF-8','-proc:none','-implicit:none','-sourcepath',str(empty),'-classpath',os.pathsep.join(copied),'-d',str(out)]
        source_files=[]
        for source in SOURCES:
            dest=tmp/source;dest.write_bytes((ROOT/source).read_bytes());source_files.append(dest)
        args+=list(map(str,source_files+[guard]))
        compiler=javac_command()
        try:
            result=subprocess.run(compiler+['--release','8']+args,cwd=tmp,env=compiler_env(),capture_output=True,text=True,timeout=60)
            if result.returncode and ('invalid flag: --release' in result.stderr or 'release version 8 not supported' in result.stderr):
                result=subprocess.run(compiler+['-source','8','-target','8']+args,cwd=tmp,env=compiler_env(),capture_output=True,text=True,timeout=60)
        except (OSError,subprocess.TimeoutExpired):return {'status':'COMPILER_UNAVAILABLE_OR_TIMEOUT'}
        if result.returncode:return {'status':'COMPILE_FAILED','diagnostics':'local compiler returned an error; no provider data exported'}
        files=list(out.rglob('*.class'))
        if not files:return {'status':'NO_CLASSES'}
        for p in files:
            if not p.relative_to(out).as_posix().startswith('moi3/fullscreen/diagnostic/') or p.read_bytes()[6:8]!=b'\x00\x34':
                return {'status':'UNEXPECTED_OUTPUT'}
        try:
            _,symbols=parse_class((out/'moi3/fullscreen/diagnostic/Moi3ProximitySource.class').read_bytes())
        except (OSError,ValueError,AuditError):return {'status':'UNEXPECTED_OUTPUT'}
        if not EXPECTED_REFS.issubset(set(symbols)):return {'status':'ABI_REFERENCE_MISMATCH'}
        return {'status':'COMPILED_ABI_MATCH','java_class_major':52,'diagnostic_class_count':len(files),
                'property_constant_verified':True,'consumer_refs_verified':True}


def verify(usb19,stock_root=None,extra=None,compile_requested=False):
    extra=extra or {}
    need(set(extra)<= {'osgi','dsi'} and all(is_hash(v) for v in extra.values()),'invalid independent digest')
    need(Path(usb19).stat().st_size<=128*1024*1024,'reference ZIP limit')
    with zipfile.ZipFile(usb19) as z:
        a=Archive(z);ref=validate_reference(a)
        main=a.json(BASE+'manifest.json')['main_jar_sha256']
        need(main==USB19_MAIN_SHA256,'reference main digest differs from pinned USB19')
    if stock_root is not None:
        stock_root=Path(stock_root);need(stock_root.is_dir() and not stock_root.is_symlink(),'stock root must be a local directory');stock_root=stock_root.resolve()
    report={'reference':ref,'provider':{},'compile':{'status':'NOT_REQUESTED' if not compile_requested else 'BLOCKED_INPUT'},
            'runtime_binding_verified':False,'service_lifetime_verified':False,'arm_runtime_verified':False,
            'vehicle_test_allowed':False,'native_resize_verified':False,'state':'PROVIDER_PREFLIGHT_ONLY'}
    verified={}
    for label in ('main','osgi','dsi'):
        expected=main if label=='main' else extra.get(label)
        row={'status':'MISSING','hash_basis':'PINNED_USB19' if label=='main' else ('INDEPENDENT_OPERATOR_DIGEST' if expected else 'NONE')}
        report['provider'][label]=row
        if stock_root is None:continue
        file=stock_root/STOCK[label].lstrip('/')
        if not file.exists() and not file.is_symlink():continue
        if not expected:row['status']='NO_TRUSTED_DIGEST';continue
        try:
            actual,data=hash_regular(file,stock_root)
            if actual!=expected:row['status']='HASH_MISMATCH';continue
            symbols=inspect_jar(data)
            row['symbols']=symbols
            if not symbols['classes_parsed'] or symbols['classes_unparsed']:
                row['status']='INCOMPLETE_STATIC_SCAN';continue
            if label!='main' and symbols['required_definitions']:
                row['status']='DUPLICATE_PROVIDER_TYPES';continue
            row['status']='HASH_MATCH_STATIC_SCAN'
            verified[label]=data
        except (OSError,ValueError,TypeError,AuditError,zipfile.BadZipFile,RuntimeError):row['status']='INVALID_REFERENCE'
    # Never compile against overlays or substitute signatures. Main must define
    # all four exact imported types. Extra jars only enter if individually matched.
    row=report['provider']['main']
    if 'main' in verified and set(row['symbols']['required_definitions'])!=EXPECTED_CLASSES:
        row['status']='REQUIRED_TYPES_MISSING'
    if compile_requested and row['status']=='HASH_MATCH_STATIC_SCAN':
        # If extra jars have been explicitly requested by digest, a mismatch or
        # absence is a blocker, not silent fallback.
        if all(label in verified for label in extra):
            report['compile']=compile_sources([verified[k] for k in ('main','osgi','dsi') if k in verified])
    return report


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('usb19',type=Path)
    p.add_argument('--stock-root',type=Path,help='authorized local stock mirror, not an overlay directory')
    p.add_argument('--osgi-sha256',help='independently trusted digest')
    p.add_argument('--dsi-sha256',help='independently trusted digest, only if needed')
    p.add_argument('--compile',action='store_true',help='compile only; no provider code is executed')
    a=p.parse_args();extra={k:v for k,v in [('osgi',a.osgi_sha256),('dsi',a.dsi_sha256)] if v is not None}
    try:report=verify(a.usb19,a.stock_root,extra,a.compile)
    except (OSError,ValueError,TypeError,KeyError,AttributeError,RuntimeError,zipfile.BadZipFile):
        print(json.dumps({'state':'REFERENCE_REJECTED','vehicle_test_allowed':False},indent=2));return 2
    print(json.dumps(report,indent=2))
    if a.compile and report['compile']['status']!='COMPILED_ABI_MATCH':return 2
    return 0
if __name__=='__main__':raise SystemExit(main())
