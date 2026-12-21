"""Synthetic geometry/trace tests only; dimensions are invented, not the CUPRA panel."""
import copy
import json
from pathlib import Path
import tempfile
import unittest
import qualify_trace as q


def fixture(transport='WIRED',scale=1):
    root={'format':'fullscreen-bench-v1','source':'SYNTHETIC','firmware':'1989','hmi':'H42.325.153','platform':'MQB37_SE_HIGH_EU',
          'identity':{'boot':'fixture-boot','session':'fixture-session','display':'fixture-central','transport':transport},
          'proximity_session':'fixture-proximity-session','reference_sha256':'a'*64,'candidate_sha256':'b'*64,'available':[10,20,1320,600],
          'profiles':{'normal':{'area_id':'normal-1','view':[130,20,1200,600],'safe':[150,40,1160,560],'frame_pixels':[1200*scale,600*scale]},
                      'expanded':{'area_id':'expanded-1','view':[10,20,1320,600],'safe':[30,40,1280,560],'frame_pixels':[1320*scale,600*scale]}},'events':[]}
    layouts,bar,strip=q.profile_map(root)
    def common(kind,seq):
        identity=dict(root['identity'])
        if seq>=8:identity['session']=root['proximity_session']
        return {'kind':kind,'seq':seq,'time_ms':seq*20+(4000 if seq>=8 else 0),'identity':identity}
    def observation(seq,mode,cmd,owner):
        view,safe,frame,area=layouts[mode];points=q.grid_points(safe)
        if mode=='expanded':points.add(strip)
        x,y,w,h=view;fw,fh=frame
        rows=[{'screen':[px,py],'projection':[round(((px-x)+.5)*fw/w-.5),round(((py-y)+.5)*fh/h-.5)],'target':'CARPLAY'} for px,py in sorted(points)]
        return dict(common('baseline' if seq in (1,8) else 'readback',seq),mode=mode,area_id=area,command_id=cmd,
                    owner=owner,frame_source='render-observer',touch_source='touch-observer',control_source='control-observer',
                    cupra_bar_visible=mode=='normal',visible_frame=[0,0,fw,fh],coded_frame=[0,0,fw+8,fh+8],presented=list(view),safe_area=list(safe),touch_samples=rows,
                    native_bar_sample={'screen':[bar[0]+5,bar[1]+5],'target':'CUPRA'} if mode=='normal' else None,
                    stationary=True,controls_accessible=True,independent_return=True,apple_controls_intact=True,audio_ok=True,priority_clear=True)
    prev=observation(1,'normal',None,'factory');root['events'].append(prev)
    for i,trigger in enumerate(('manual_expand','manual_exit','proximity_far','proximity_near')):
        if i==2:
            prev=observation(8,'normal',None,'factory');root['events'].append(prev)
        seq=2+3*i+(1 if i>=2 else 0);dest='expanded' if i%2==0 else 'normal';cmd='command-'+str(i)
        req=dict(common('request',seq),command_id=cmd,basis_seq=prev['seq'],to=dest,trigger=trigger,owner=prev['owner'],
                 interaction_idle=True,stationary=True,priority_clear=True,capability_verified=True,independent_return=True,
                 sensor_state='UNKNOWN' if i<2 else ('FAR' if i==2 else 'NEAR'),sensor_age_ms=None if i<2 else 50,far_dwell_ms=3000 if i==2 else 0,sensor_window=[])
        req['from']=prev['mode']
        if i>=2:
            req['sensor_window']=[{'session':root['proximity_session'],'time_ms':req['time_ms']-50-offset,'state':req['sensor_state'],'healthy':True,'source':'sensor-observer'} for offset in (range(3000,-1,-500) if i==2 else (0,))]
        ack=dict(common('ack',seq+1),command_id=cmd,status='ACCEPTED',area_id=layouts[dest][3],ack_source='receiver-ack')
        prev=observation(seq+2,dest,cmd,'lease-'+str(i) if dest=='expanded' else 'factory');root['events']+=[req,ack,prev]
    return root

class TraceTest(unittest.TestCase):
    def reject(self,fn,text=None):
        r=fixture();fn(r)
        with self.assertRaisesRegex(q.InvalidTrace,text or '.'):q.validate(r)
    def test_both_transports_and_pixel_scales(self):
        for transport in ('WIRED','WIRELESS'):
            for scale in (1,2):
                with self.subTest(transport=transport,scale=scale):
                    r=q.validate(fixture(transport,scale));self.assertEqual((4,56),(r['transitions_checked'],r['touch_observations_checked']));self.assertFalse(r['vehicle_test_allowed'])
    def test_bench_label_never_authorizes(self):
        r=fixture();r['source']='BENCH_DECLARED';result=q.validate(r);self.assertFalse(result['native_resize_verified']);self.assertFalse(result['native_return_verified']);self.assertFalse(result['vehicle_test_allowed'])
    def test_manual_exit_blocks_reuse_of_session(self):self.reject(lambda r:r.update(proximity_session=r['identity']['session']),'locks further expansion')
    def test_proximity_requires_new_baseline(self):self.reject(lambda r:r['events'][7].update(kind='readback'),'wrong event kind')
    def test_missing_transition(self):self.reject(lambda r:r['events'].pop(),'four complete')
    def test_stretched_image(self):self.reject(lambda r:r['profiles']['expanded'].update(frame_pixels=[1200,600]),'scaling ratio')
    def test_expanded_not_full_width(self):self.reject(lambda r:r['profiles']['expanded'].update(view=[20,20,1310,600],frame_pixels=[1310,600]),'does not fill')
    def test_identical_area_id(self):self.reject(lambda r:r['profiles']['expanded'].update(area_id='normal-1'),'distinct areas')
    def test_safe_area_outside(self):self.reject(lambda r:r['profiles']['expanded'].update(safe=[0,0,12,12]),'safe/view outside')
    def test_reclaimed_strip_not_safe(self):self.reject(lambda r:r['profiles']['expanded'].update(safe=[150,40,1160,560]),'reclaimed strip')
    def test_bad_frame_geometry(self):self.reject(lambda r:r['events'][3].update(visible_frame=[0,0,1200,600]),'visible frame')
    def test_bad_presentation(self):self.reject(lambda r:r['events'][3].update(presented=[11,20,1319,600]),'mismatched measured')
    def test_bad_safe_readback(self):self.reject(lambda r:r['events'][3].update(safe_area=[31,40,1279,560]),'mismatched measured')
    def test_touch_is_displaced(self):self.reject(lambda r:r['events'][3]['touch_samples'][0]['projection'].__setitem__(0,1000),'displaced touch')
    def test_touch_wrong_owner(self):self.reject(lambda r:r['events'][3]['touch_samples'][0].update(target='CUPRA'),'wrong touch owner')
    def test_touch_sample_missing(self):self.reject(lambda r:r['events'][3]['touch_samples'].pop(),'incomplete touch')
    def test_touch_sample_duplicate(self):self.reject(lambda r:r['events'][3]['touch_samples'].__setitem__(0,copy.deepcopy(r['events'][3]['touch_samples'][1])),'duplicate touch')
    def test_native_bar_wrong_target(self):self.reject(lambda r:r['events'][0]['native_bar_sample'].update(target='CARPLAY'),'native bar touch')
    def test_oem_bar_still_visible(self):self.reject(lambda r:r['events'][3].update(cupra_bar_visible=True),'OEM bar')
    def test_apple_bar_or_controls_are_hidden(self):self.reject(lambda r:r['events'][3].update(apple_controls_intact=False),'apple_controls_intact')
    def test_controls_lost(self):self.reject(lambda r:r['events'][3].update(controls_accessible=False),'controls_accessible')
    def test_no_return(self):self.reject(lambda r:r['events'][3].update(independent_return=False),'independent_return')
    def test_audio_lost(self):self.reject(lambda r:r['events'][3].update(audio_ok=False),'audio_ok')
    def test_request_during_touch(self):self.reject(lambda r:r['events'][1].update(interaction_idle=False),'interaction_idle')
    def test_request_during_priority(self):self.reject(lambda r:r['events'][1].update(priority_clear=False),'priority_clear')
    def test_not_parked(self):self.reject(lambda r:r['events'][1].update(stationary=False),'stationary')
    def test_receiver_capability_unknown(self):self.reject(lambda r:r['events'][1].update(capability_verified=None),'capability_verified')
    def test_early_dwell(self):self.reject(lambda r:r['events'][8].update(far_dwell_ms=2999),'FAR dwell')
    def test_stale_far_sensor(self):self.reject(lambda r:r['events'][8].update(sensor_age_ms=501),'sensor age')
    def test_declared_dwell_without_samples(self):self.reject(lambda r:r['events'][8].update(sensor_window=[]),'missing sensor samples')
    def test_gap_in_sensor_window(self):self.reject(lambda r:r['events'][8]['sensor_window'].pop(2),'sample gap')
    def test_sensor_window_predates_prior_return(self):self.reject(lambda r:r['events'][6].update(time_ms=1200),'predates prior session return')
    def test_wrong_sensor_session(self):self.reject(lambda r:r['events'][8]['sensor_window'][0].update(session='old-session'),'stale session')
    def test_sensor_unknown(self):self.reject(lambda r:r['events'][11].update(sensor_state='UNKNOWN'),'NEAR evidence')
    def test_manual_not_independent(self):self.reject(lambda r:r['events'][4].update(sensor_state='NEAR'),'independent of proximity')
    def test_stale_request_owner(self):self.reject(lambda r:r['events'][4].update(owner='wrong-owner'),'stale request')
    def test_stale_request_basis(self):self.reject(lambda r:r['events'][4].update(basis_seq=1),'stale request')
    def test_stale_request_time(self):
        def mutate(r):
            for e in r['events'][1:]:e['time_ms']+=1000
        self.reject(mutate,'stale observation')
    def test_ack_wrong_command(self):self.reject(lambda r:r['events'][2].update(command_id='other'),'mismatched or rejected')
    def test_ack_rejected(self):self.reject(lambda r:r['events'][2].update(status='REJECTED'),'mismatched or rejected')
    def test_ack_cannot_be_render_observer(self):self.reject(lambda r:r['events'][2].update(ack_source='render-observer'),'not independent')
    def test_observer_not_separate(self):self.reject(lambda r:r['events'][3].update(touch_source='render-observer'),'channels not distinct')
    def test_wrong_session_reconnect(self):self.reject(lambda r:r['events'][6]['identity'].update(session='new-session'),'changed session')
    def test_wrong_transport(self):self.reject(lambda r:r['events'][6]['identity'].update(transport='WIRELESS'),'changed session')
    def test_lost_factory_owner(self):self.reject(lambda r:r['events'][6].update(owner='foreign'),'ownership not restored')
    def test_reused_lease(self):self.reject(lambda r:r['events'][10].update(owner='lease-0'),'reused expansion lease')
    def test_same_sequence(self):self.reject(lambda r:r['events'][6].update(seq=6),'non-consecutive')
    def test_clock_regression(self):self.reject(lambda r:r['events'][6].update(time_ms=1),'non-increasing')
    def test_timeout(self):
        def mutate(r):
            for e in r['events'][3:]:e['time_ms']+=5001
        self.reject(mutate,'transition timeout')
    def test_unsupported_version(self):self.reject(lambda r:r.update(firmware='1988'),'unsupported')
    def test_duplicate_json_key(self):
        with tempfile.TemporaryDirectory() as work:
            f=Path(work)/'trace.json';f.write_text('{"format":"a","format":"b"}')
            with self.assertRaisesRegex(q.InvalidTrace,'duplicate'):q.load_trace(f)
    def test_float_json_rejected(self):
        with tempfile.TemporaryDirectory() as work:
            f=Path(work)/'trace.json';f.write_text('{"x":1.0}')
            with self.assertRaisesRegex(q.InvalidTrace,'noninteger'):q.load_trace(f)
    def test_bound(self):
        with tempfile.TemporaryDirectory() as work:
            f=Path(work)/'trace.json';f.write_bytes(b' '* (q.LIMIT+1))
            with self.assertRaisesRegex(q.InvalidTrace,'size limit'):q.load_trace(f)
    def test_50_runs_each_transport(self):
        for transport in ('WIRED','WIRELESS'):
            for i in range(50):
                r=fixture(transport,1+i%2);r['identity']['session']='session-'+str(i)
                r['proximity_session']='prox-session-'+str(i)
                for e in r['events']:
                    e['identity']=dict(r['identity'])
                    if e['seq']>=8:e['identity']['session']=r['proximity_session']
                    for sample in e.get('sensor_window',[]):sample['session']=r['proximity_session']
                self.assertEqual('TRACE_CONSISTENT',q.validate(r)['state'])

if __name__=='__main__':unittest.main(verbosity=2)
