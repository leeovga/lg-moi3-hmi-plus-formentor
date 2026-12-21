#!/usr/bin/env python3
"""Validate normalized offline display-transition evidence, never operate CarPlay.
The format is our own bench contract, not Apple's protocol or an OEM API.
A passing trace is structurally consistent, not authenticated hardware evidence.
"""
import argparse
from fractions import Fraction
import json
from pathlib import Path
import re

LIMIT=512*1024
TOKEN=re.compile(r'[A-Za-z0-9._-]{1,80}\Z')
HASH=re.compile(r'[a-f0-9]{64}\Z')
# Proposed fixture limits, to be measured/calibrated on a matched bench.
MAX_TRANSITION_MS=5000
MAX_INTERACTION_ERROR=2
MAX_COORD=16384
MIN_FAR_MS=3000
MAX_SENSOR_AGE_MS=500
MAX_BASIS_AGE_MS=500

class InvalidTrace(ValueError):pass

def need(ok,why):
    if not ok:raise InvalidTrace(why)

def fields(obj,names,where):
    need(type(obj) is dict and set(obj)==set(names.split()),where+': invalid fields')
    return obj

def integer(x,lo,hi,where):
    need(type(x) is int and lo<=x<=hi,where+': invalid integer')
    return x

def token(x,where):
    need(type(x) is str and TOKEN.fullmatch(x) is not None,where+': invalid identifier')
    return x

def yes(x,where):need(x is True,where+': evidence not confirmed')

def rect(x,where):
    need(type(x) is list and len(x)==4,where+': invalid rectangle')
    a,b,w,h=(integer(v,0,MAX_COORD,where) for v in x)
    need(w>0 and h>0 and a+w<=MAX_COORD and b+h<=MAX_COORD,where+': invalid bounds')
    return a,b,w,h

def contained(inner,outer):
    x,y,w,h=inner;a,b,c,d=outer
    return a<=x and b<=y and x+w<=a+c and y+h<=b+d

def point_in(point,r):
    x,y=point;a,b,w,h=r
    return a<=x<a+w and b<=y<b+h

def point(p,where):
    need(type(p) is list and len(p)==2,where+': invalid point')
    return tuple(integer(v,0,MAX_COORD-1,where) for v in p)

def grid_points(r):
    """Nine deterministic interior positions distributed over a safe area."""
    x,y,w,h=r
    need(w>=12 and h>=12,'safe area too small for sampling')
    return {(x+(w-1)*a//4,y+(h-1)*b//4) for a in (1,2,3) for b in (1,2,3)}

def profile(p,where,available):
    fields(p,'area_id view safe frame_pixels',where)
    token(p['area_id'],where)
    v=rect(p['view'],where+'.view');s=rect(p['safe'],where+'.safe')
    need(contained(v,available) and contained(s,v),where+': safe/view outside allowed area')
    need(type(p['frame_pixels']) is list and len(p['frame_pixels'])==2,where+': invalid frame size')
    fw,fh=(integer(k,1,MAX_COORD,where) for k in p['frame_pixels'])
    need(fw*v[3]==fh*v[2],where+': non-uniform scaling ratio')
    return v,s,(fw,fh)

def profile_map(root):
    available=rect(root['available'],'available')
    fields(root['profiles'],'normal expanded','profiles')
    normal=root['profiles']['normal'];expanded=root['profiles']['expanded']
    nv,ns,nf=profile(normal,'normal',available);ev,es,ef=profile(expanded,'expanded',available)
    ax,ay,aw,ah=available;nx,ny,nw,nh=nv
    need(ev==available,'expanded area does not fill the approved presentation bounds')
    need(nx>ax and ny==ay and nh==ah and nx+nw==ax+aw,'normal area is not right-aligned beside a left CUPRA bar')
    need(normal['area_id']!=expanded['area_id'] and nf!=ef,'distinct areas and frame geometries required')
    # These are logical coordinates, not the physical panel resolution. The
    # reclaimed strip must have a usable intersection with the expanded safe area.
    bar=(ax,ay,nx-ax,ah)
    left=max(es[0],bar[0]);right=min(es[0]+es[2],bar[0]+bar[2]);top=max(es[1],bar[1]);bottom=min(es[1]+es[3],bar[1]+bar[3])
    need(right>left and bottom>top,'no safe interactive sample in reclaimed strip')
    strip=(left+(right-left-1)//2,top+(bottom-top-1)//2)
    return {'normal':(nv,ns,nf,normal['area_id']),'expanded':(ev,es,ef,expanded['area_id'])},bar,strip

def identity(e,root,where):
    fields(e,'boot session display transport',where)
    need(e==root,where+': changed session/display/transport identity')

def observation(e,root,layouts,bar,strip,expected,command,readback):
    where='readback' if readback else 'baseline'
    fields(e,'kind seq time_ms identity mode area_id command_id frame_source touch_source control_source owner cupra_bar_visible visible_frame coded_frame presented safe_area touch_samples native_bar_sample stationary controls_accessible independent_return apple_controls_intact audio_ok priority_clear',where)
    need(e['kind']==('readback' if readback else 'baseline'),where+': wrong event kind')
    identity(e['identity'],root['identity'],where)
    need(e['mode']==expected and e['command_id']==command,where+': incorrect mode or command')
    view,safe,frame,area=layouts[expected]
    need(e['area_id']==area,where+': unexpected negotiated area')
    for key in ('frame_source','touch_source','control_source','owner'):token(e[key],where+'.'+key)
    need(len({e['frame_source'],e['touch_source'],e['control_source']})==3,where+': observation channels not distinct')
    for key in ('stationary','controls_accessible','independent_return','apple_controls_intact','audio_ok','priority_clear'):yes(e[key],where+'.'+key)
    need(e['cupra_bar_visible'] is (expected=='normal'),where+': OEM bar does not match layout')
    actual=rect(e['presented'],where+'.presented');actual_safe=rect(e['safe_area'],where+'.safe_area')
    need(actual==view and actual_safe==safe,where+': mismatched measured layout/safe area')
    # Codec padding may exist outside the visible picture, never crop a visible
    # picture to fake the new layout. No assumption about a native coded size.
    coded=rect(e['coded_frame'],where+'.coded_frame');visible=rect(e['visible_frame'],where+'.visible_frame')
    need(coded[:2]==(0,0) and contained(visible,coded) and visible[2:]==frame,where+': visible frame does not match declared pixels')
    need(visible[2]*actual[3]==visible[3]*actual[2],where+': stretched frame')
    required=grid_points(safe)
    if expected=='expanded':required.add(strip)
    seen=set()
    need(type(e['touch_samples']) is list and len(e['touch_samples'])==len(required),where+': incomplete touch coverage')
    for t in e['touch_samples']:
        fields(t,'screen projection target',where+'.touch')
        p=point(t['screen'],where);q=point(t['projection'],where)
        need(p in required and p not in seen and point_in(p,safe),where+': wrong/duplicate touch sample')
        seen.add(p)
        need(t['target']=='CARPLAY' and 0<=q[0]<frame[0] and 0<=q[1]<frame[1],where+': wrong touch owner or bounds')
        # Pixel centers, normalized from logical view to visible (not padded)
        # frame coordinates. Compare exactly with rational arithmetic.
        expected_x=Fraction((2*(p[0]-view[0])+1)*frame[0],2*view[2])-Fraction(1,2)
        expected_y=Fraction((2*(p[1]-view[1])+1)*frame[1],2*view[3])-Fraction(1,2)
        need(abs(q[0]-expected_x)<=MAX_INTERACTION_ERROR and abs(q[1]-expected_y)<=MAX_INTERACTION_ERROR,where+': displaced touch')
    need(seen==required,where+': missing touch targets')
    if expected=='normal':
        n=fields(e['native_bar_sample'],'screen target',where+'.native_bar_sample')
        need(n['target']=='CUPRA' and point_in(point(n['screen'],where),bar),where+': native bar touch not verified')
    else:need(e['native_bar_sample'] is None,where+': unexpected native bar sample in reclaimed area')

def request(e,root,previous,idx,expected,used):
    fields(e,'kind seq time_ms identity command_id basis_seq from to trigger owner interaction_idle stationary priority_clear capability_verified independent_return sensor_state sensor_age_ms far_dwell_ms sensor_window','request')
    need(e['kind']=='request','expected a request');identity(e['identity'],root['identity'],'request')
    c=token(e['command_id'],'command');need(c not in used,'duplicate command id');used.add(c)
    need(integer(e['basis_seq'],1,14,'request basis')==previous['seq'] and e['from']==previous['mode'] and e['to']==expected and e['owner']==previous['owner'],'stale request basis/owner/layout')
    need(e['time_ms']-previous['time_ms']<=MAX_BASIS_AGE_MS,'stale observation at request')
    for k in ('interaction_idle','stationary','priority_clear','capability_verified','independent_return'):yes(e[k],'request.'+k)
    trigger=['manual_expand','manual_exit','proximity_far','proximity_near'][idx]
    need(e['trigger']==trigger,'wrong trigger for test step')
    window=e['sensor_window'];need(type(window) is list and len(window)<=64,'invalid sensor sampling window')
    if idx<2:
        need(e['sensor_state']=='UNKNOWN' and e['sensor_age_ms'] is None and integer(e['far_dwell_ms'],0,0,'manual dwell')==0 and not window,'manual cycle must be independent of proximity')
    else:
        target='FAR' if idx==2 else 'NEAR'
        need(e['sensor_state']==target,'no '+target+' evidence')
        age=integer(e['sensor_age_ms'],0,MAX_SENSOR_AGE_MS,'sensor age')
        need(bool(window),'missing sensor samples')
        times=[];sources=set()
        for sample in window:
            fields(sample,'session time_ms state healthy source','sensor sample')
            need(sample['session']==root['identity']['session'] and sample['state']==target,'stale session or conflicting sensor state')
            yes(sample['healthy'],'sensor health')
            sources.add(token(sample['source'],'sensor source'))
            t=integer(sample['time_ms'],0,e['time_ms'],'sensor timestamp')
            if times:need(0<t-times[-1]<=MAX_SENSOR_AGE_MS,'sensor sample gap or order')
            times.append(t)
        need(len(sources)==1 and e['time_ms']-times[-1]==age,'sensor source or freshness mismatch')
        if idx==2:
            dwell=integer(e['far_dwell_ms'],MIN_FAR_MS,60000,'FAR dwell')
            need(times[-1]-times[0]==dwell,'FAR dwell not established by samples')
        else:
            need(integer(e['far_dwell_ms'],0,0,'NEAR dwell')==0 and len(times)==1,'invalid NEAR sample')
    return c

def validate(root):
    fields(root,'format source firmware hmi platform identity proximity_session reference_sha256 candidate_sha256 available profiles events','trace')
    need(root['format']=='fullscreen-bench-v1' and root['source'] in ('SYNTHETIC','BENCH_DECLARED'),'unknown trace format/source')
    need((root['firmware'],root['hmi'],root['platform'])==('1989','H42.325.153','MQB37_SE_HIGH_EU'),'unsupported reference profile')
    fields(root['identity'],'boot session display transport','identity')
    for k,v in root['identity'].items():token(v,'identity.'+k)
    need(root['identity']['transport'] in ('WIRED','WIRELESS'),'unknown transport')
    prox_session=token(root['proximity_session'],'proximity session')
    need(prox_session!=root['identity']['session'],'manual exit locks further expansion in the same session')
    proximity_context={'identity':dict(root['identity'],session=prox_session)}
    for k in ('reference_sha256','candidate_sha256'):need(type(root[k]) is str and HASH.fullmatch(root[k]) is not None,k+': invalid digest')
    layouts,bar,strip=profile_map(root)
    events=root['events'];need(type(events) is list and len(events)==14,'expected two separate baselines and four complete transition triples')
    last_time=-1
    for i,e in enumerate(events):
        need(type(e) is dict,'non-object event')
        need(integer(e.get('seq'),1,14,'sequence')==i+1,'non-consecutive event sequence')
        t=integer(e.get('time_ms'),0,2**53-1,'timestamp');need(t>last_time,'non-increasing timestamp');last_time=t
    used=set();leases=set();duration=[]
    for cycle,context in enumerate((root,proximity_context)):
        start=7*cycle
        previous=events[start];observation(previous,context,layouts,bar,strip,'normal',None,False)
        factory_owner=previous['owner']
        for step in range(2):
            i=2*cycle+step
            req,ack,obs=events[start+1+3*step:start+4+3*step];expected='expanded' if step==0 else 'normal'
            c=request(req,context,previous,i,expected,used)
            if cycle==1:
                need(req['sensor_window'][0]['time_ms']>events[6]['time_ms'],'sensor window predates prior session return')
            fields(ack,'kind seq time_ms identity command_id status area_id ack_source','ack')
            identity(ack['identity'],context['identity'],'ack')
            need(ack['kind']=='ack' and ack['command_id']==c and ack['status']=='ACCEPTED' and ack['area_id']==layouts[expected][3],'mismatched or rejected acknowledgement')
            token(ack['ack_source'],'ack source')
            observation(obs,context,layouts,bar,strip,expected,c,True)
            need(ack['ack_source'] not in {obs['frame_source'],obs['touch_source'],obs['control_source']},'ack is not independent rendering/touch evidence')
            need((obs['owner']==factory_owner)==(expected=='normal'),'original ownership not restored or expansion owner not distinct')
            if expected=='expanded':
                need(obs['owner'] not in leases,'reused expansion lease');leases.add(obs['owner'])
            delta=obs['time_ms']-req['time_ms'];need(delta<=MAX_TRANSITION_MS,'transition timeout');duration.append(delta)
            previous=obs
    return {'state':'TRACE_CONSISTENT','source':root['source'],'transport':root['identity']['transport'],
            'transitions_checked':4,'touch_observations_checked':sum(len(events[i]['touch_samples']) for i in (0,3,6,7,10,13)),
            'transition_ms':duration,'native_resize_verified':False,'native_return_verified':False,'vehicle_test_allowed':False}

def load_trace(path):
    with path.open('rb') as f:raw=f.read(LIMIT+1)
    need(len(raw)<=LIMIT,'trace exceeds size limit')
    def unique(pairs):
        result={}
        for k,v in pairs:need(k not in result,'duplicate JSON field');result[k]=v
        return result
    def reject_number(_):raise InvalidTrace('noninteger numeric value')
    return json.loads(raw,object_pairs_hook=unique,parse_float=reject_number,parse_constant=reject_number)

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('trace',type=Path);args=p.parse_args()
    try:r=validate(load_trace(args.trace))
    except (OSError,ValueError,TypeError,KeyError,OverflowError,RecursionError) as e:
        print(json.dumps({'state':'REJECTED','reason':str(e),'vehicle_test_allowed':False},indent=2));return 2
    print(json.dumps(r,indent=2));return 0
if __name__=='__main__':raise SystemExit(main())
