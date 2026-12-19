import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import diagnostic_review as d
import baseline_review as b

def status(state, detail=""):return ("state="+state+"\ndetail="+detail+"\n").encode("ascii")
def guard(state, route=None):return ("state="+state+(" cluster_routed="+route if route is not None else "")+"\n").encode("ascii")
def full_baseline():
    return {"schema":1,"vehicle":{"firmware":"1989","hmi":"H42.325.153","hmi_plus":"Beta 1","version_confirmed":True},
            "stationary":True,"unmodified_normal_session":True,"observations":[{"id":i,"phone":p,"transport":t,"ios":"27.3",
                **dict.fromkeys(b.CHECKS,"pass"),"unexpected_anomaly":False} for i,(p,t) in b.MATRIX.items()]}

class DiagnosticTest(unittest.TestCase):
    def examine(self,s,g,classification):
        result=d.review(s,g)
        self.assertEqual(result["classification"],classification)
        for key in ("native_enabled","live_proven","recovery_proven","causal_identity_verified"):
            self.assertIs(result[key],False)
        return result
    def test_missing(self):self.examine(None,None,"NO_STATUS")
    def test_idle_only(self):self.examine(status("idle"),None,"STATUS_LABEL_ONLY")
    def test_ready_waiting(self):self.examine(status("ready"),guard("waiting_stream","0"),"CORROBORATED_LABEL_ONLY")
    def test_ready_waiting_unknown_route(self):self.examine(status("ready"),guard("waiting_stream"),"CORROBORATED_LABEL_ONLY")
    def test_live_pair_not_proof(self):self.examine(status("live"),guard("live","1"),"CORROBORATED_LABEL_ONLY")
    def test_live_idle_pair_not_proof(self):self.examine(status("live"),guard("live_idle","1"),"CORROBORATED_LABEL_ONLY")
    def test_live_missing(self):self.examine(status("live"),None,"UNCONFIRMED_LIVE_LABEL")
    def test_live_route_missing(self):self.examine(status("live"),guard("live"),"UNCONFIRMED_LIVE_LABEL")
    def test_live_waiting_conflict(self):self.examine(status("live"),guard("waiting_stream","0"),"CONFLICTING_LABELS")
    def test_idle_projected_conflict(self):self.examine(status("idle"),guard("live","1"),"CONFLICTING_LABELS")
    def test_ready_projected_conflict(self):self.examine(status("ready"),guard("live","1"),"CONFLICTING_LABELS")
    def test_status_recovery_warning(self):
        for value in ("error","rebootRequired","restoring"):
            with self.subTest(value=value):self.examine(status(value),None,"REVIEW_STOP")
    def test_malformed_status(self):
        for raw in (b"state=live",b"state=live\ndetail=\nstate=idle",status("LIVE"),b"state=live\ndetail=\\u0041",b"state=live\ndetail=\xff",b"state=live\ndetail=secret\x00"):
            with self.subTest(raw=raw):self.examine(raw,None,"REVIEW_STOP")
    def test_detail_redacted(self):
        secret="PRIVATE-ADDRESS-AND-NAVIGATION"
        result=self.examine(status("idle",secret),None,"STATUS_LABEL_ONLY")
        self.assertNotIn(secret,json.dumps(result));self.assertNotIn(secret,d.bridge_line(result))
    def test_crlf_status(self):self.examine(status("idle").replace(b"\n",b"\r\n"),None,"STATUS_LABEL_ONLY")
    def test_guard_substring_not_proof(self):self.examine(status("live"),b"message=state=live cluster_routed=1","REVIEW_STOP")
    def test_guard_free_text_rejected(self):self.examine(status("live"),b"error state=live cluster_routed=1","REVIEW_STOP")
    def test_guard_duplicate_rejected(self):self.examine(status("live"),b"state=live state=waiting_stream cluster_routed=1","REVIEW_STOP")
    def test_guard_invalid_route(self):
        for value in ("true","01","MISSING","-1"):
            with self.subTest(value=value):self.examine(status("live"),guard("live",value),"REVIEW_STOP")
    def test_guard_unknown_state(self):
        self.assertEqual(self.examine(status("live"),guard("MISSING","1"),"UNCONFIRMED_LIVE_LABEL")["guard_label"],"OTHER")
    def test_guard_key_not_equivalent(self):self.examine(status("live"),b"other_state=live cluster_routed=1","UNCONFIRMED_LIVE_LABEL")
    def test_guard_only(self):self.examine(None,guard("live","1"),"NO_STATUS")
    def test_size_bound(self):
        self.examine(b"a"*2049,None,"REVIEW_STOP")
        self.examine(status("live"),b"a"*8193,"REVIEW_STOP")
    def test_no_default_filesystem_read(self):
        with patch.object(d,"read_copy",side_effect=AssertionError("unexpected read")):
            self.assertEqual(d.review_files()["classification"],"NO_STATUS")
    def test_local_copy_and_no_mutation(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp)/"status";raw=status("ready");p.write_bytes(raw)
            self.assertEqual(d.review_files(p)["status_label"],"ready");self.assertEqual(p.read_bytes(),raw)
    def test_unreadable_is_invalid_not_absent(self):
        with tempfile.TemporaryDirectory() as tmp:self.assertEqual(d.review_files(Path(tmp)/"missing")["classification"],"REVIEW_STOP")
    def test_symlink_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp)/"real";p.write_bytes(status("idle"));link=Path(tmp)/"link";link.symlink_to(p)
            self.assertEqual(d.review_files(link)["classification"],"REVIEW_STOP")
    @unittest.skipUnless(hasattr(os,"mkfifo"),"POSIX only")
    def test_fifo_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp)/"fifo";os.mkfifo(p)
            self.assertEqual(d.review_files(p)["classification"],"REVIEW_STOP")

class BaselineTest(unittest.TestCase):
    def examine(self,doc,state):
        output=b.review(doc);self.assertEqual(output["state"],state)
        self.assertIs(output["native_enabled"],False);self.assertIs(output["cluster_live_proven"],False)
        self.assertIs(output["release_approved"],False)
        return output
    def test_full_report_is_review_only(self):self.examine(full_baseline(),"BASELINE_RECORDED_REVIEW_REQUIRED")
    def test_missing_cell(self):
        doc=full_baseline();doc["observations"].pop()
        self.assertEqual(self.examine(doc,"BASELINE_PENDING")["cases"]["CP04"],"PENDING")
    def test_partial_cell(self):
        doc=full_baseline();doc["observations"][0]["normal_disconnect"]="not_observed"
        self.examine(doc,"BASELINE_PENDING")
    def test_version_unconfirmed(self):
        doc=full_baseline();doc["vehicle"]["version_confirmed"]=False
        self.examine(doc,"BASELINE_PENDING")
    def test_firmware_mismatch(self):
        doc=full_baseline();doc["vehicle"]["firmware"]="1988"
        self.examine(doc,"TARGET_MISMATCH")
    def test_hmi_mismatch(self):
        doc=full_baseline();doc["vehicle"]["hmi"]="other"
        self.examine(doc,"TARGET_MISMATCH")
    def test_not_parked(self):
        doc=full_baseline();doc["stationary"]=False
        self.examine(doc,"BASELINE_CONDITIONS_UNCONFIRMED")
    def test_experimental_session(self):
        doc=full_baseline();doc["unmodified_normal_session"]=False
        self.examine(doc,"BASELINE_CONDITIONS_UNCONFIRMED")
    def test_instruments_failure_halts(self):
        doc=full_baseline();doc["observations"][0]["cockpit_instruments_normal"]="fail"
        self.examine(doc,"STOP_REVIEW")
    def test_recovery_failure_halts(self):
        doc=full_baseline();doc["observations"][0]["baseline_restored"]="fail"
        self.examine(doc,"STOP_REVIEW")
    def test_unexpected_anomaly_halts(self):
        doc=full_baseline();doc["observations"][0]["unexpected_anomaly"]=True
        self.examine(doc,"STOP_REVIEW")
    def test_main_carplay_failure(self):
        doc=full_baseline();doc["observations"][0]["main_carplay"]="fail"
        self.examine(doc,"BASELINE_ISSUE")
    def test_duplicate_cell(self):
        doc=full_baseline();doc["observations"][1]=doc["observations"][0]
        self.examine(doc,"INVALID_RECORD")
    def test_wrong_transport(self):
        doc=full_baseline();doc["observations"][0]["transport"]="wireless"
        self.examine(doc,"INVALID_RECORD")
    def test_wrong_phone(self):
        doc=full_baseline();doc["observations"][0]["phone"]="other"
        self.examine(doc,"INVALID_RECORD")
    def test_unknown_ios(self):
        doc=full_baseline();doc["observations"][0]["ios"]=""
        self.examine(doc,"BASELINE_PENDING")
    def test_bad_ios(self):
        doc=full_baseline();doc["observations"][0]["ios"]="latest"
        self.examine(doc,"INVALID_RECORD")
    def test_type_confusion(self):
        doc=full_baseline();doc["schema"]=True
        self.examine(doc,"INVALID_RECORD")
    def test_extra_private_field_rejected(self):
        doc=full_baseline();doc["VIN"]="SHOULD NOT BE SHARED"
        output=self.examine(doc,"INVALID_RECORD");self.assertNotIn(doc["VIN"],json.dumps(output))
    def test_duplicate_json_key(self):
        with self.assertRaises(ValueError):b.decode(b'{"schema":1,"schema":2}')
    def test_no_user_data_in_output(self):
        doc=full_baseline();doc["vehicle"]["hmi_plus"]="private-label"
        self.assertNotIn("private-label",json.dumps(self.examine(doc,"BASELINE_RECORDED_REVIEW_REQUIRED")))
if __name__=="__main__":unittest.main()
