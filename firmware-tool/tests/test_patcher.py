"""No firmware fixtures are distributed. Optional integration uses owner's files."""
from pathlib import Path
import copy
import io
import json
import os
import random
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from d11patch import core

ROOT = Path(__file__).resolve().parents[1]


def archive_bytes(raw,manifest=None,**updates):
    data = dict(manifest or {})
    data.update(format='d11_readback_snapshot_v1',scope_start=0,scope_end_exclusive=core.SIZE,
                verified_start=0,verified_end_exclusive=core.SIZE,verified_bytes=core.SIZE,
                unverified_prefix_bytes=0,unverified_suffix_bytes=0,metadata_gate_known=True,
                low_metadata_readable=True,range_finished=True,entire_stock_file_range_read=True,
                verified_range_sha256=core.sha(raw),data_file_sha256=core.sha(raw),
                device_binding_sha256=core.sha(b'synthetic test pairing'))
    data.update(updates)
    return zip_members([('manifest.json',json.dumps(data).encode()),('flash-range.bin',raw)])


def zip_members(members):
    out = io.BytesIO()
    with zipfile.ZipFile(out,'w') as archive:
        for name,data in members:
            archive.writestr(name,data)
    return out.getvalue()


def coherent(raw):
    data = bytearray(raw)
    data[0x40000:] = data[:0x30000]
    return bytes(data)


class ArchiveAndProfileTests(unittest.TestCase):
    def setUp(self):
        self.raw = bytes(core.SIZE)

    def test_snapshot_reader_preserves_bytes_but_unsupported_firmware_is_rejected(self):
        snapshot = core.snapshot_from_bytes(archive_bytes(self.raw))
        self.assertEqual(snapshot.raw,self.raw)
        with self.assertRaises(core.PatchError):core.inspect_snapshot(snapshot)

    def test_complete_range_is_required_even_with_consistent_file_hash(self):
        for field,value in [('verified_start',1),('verified_end_exclusive',core.SIZE-1),
            ('verified_bytes',core.SIZE-1),('unverified_prefix_bytes',1),('range_finished',False),
            ('low_metadata_readable',False),('scope_start',False),('metadata_gate_known',1)]:
            with self.subTest(field=field),self.assertRaises(core.PatchError):
                core.snapshot_from_bytes(archive_bytes(self.raw,**{field:value}))

    def test_hash_and_binding_validation(self):
        for field,value in [('data_file_sha256','0'*64),('verified_range_sha256','0'*64),
                            ('device_binding_sha256','not a binding'),('format','wrong-format')]:
            with self.subTest(field=field),self.assertRaises(core.PatchError):
                core.snapshot_from_bytes(archive_bytes(self.raw,**{field:value}))

    def test_short_wrong_or_extra_member_rejected(self):
        variants=[zip_members([('manifest.json',b'{}'),('flash-range.bin',b'short')]),
                  zip_members([('manifest.json',b'{}'),('../flash-range.bin',self.raw)]),
                  zip_members([('manifest.json',b'{}'),('flash-range.bin',self.raw),('extra',b'')]),b'not a zip']
        for data in variants:
            with self.subTest(size=len(data)),self.assertRaises(core.PatchError):core.snapshot_from_bytes(data)

    def test_duplicate_zip_members_rejected(self):
        import warnings
        with warnings.catch_warnings():
            warnings.simplefilter('ignore',UserWarning)
            data=zip_members([('manifest.json',b'{}'),('manifest.json',b'{}')])
        with self.assertRaises(core.PatchError):core.snapshot_from_bytes(data)

    def test_duplicate_json_and_non_finite_values_rejected(self):
        for data in [b'{"format":"a","format":"b"}',b'{"value":NaN}',b'{"value":Infinity}']:
            with self.subTest(data=data),self.assertRaises(core.PatchError):
                core.snapshot_from_bytes(zip_members([('manifest.json',data),('flash-range.bin',self.raw)]))

    def test_damaged_compressed_member_rejected(self):
        stream=io.BytesIO()
        with zipfile.ZipFile(stream,'w',compression=zipfile.ZIP_DEFLATED) as archive:
            archive.writestr('manifest.json',b'{}')
            archive.writestr('flash-range.bin',self.raw)
            info=archive.getinfo('flash-range.bin')
        data=bytearray(stream.getvalue())
        at=info.header_offset+30+len(info.filename.encode())+len(info.extra)
        data[at]=(data[at]&0xf8)|7  # DEFLATE reserved block type, not just bad CRC.
        with self.assertRaises(core.PatchError):core.snapshot_from_bytes(bytes(data))

    def test_profile_hash_rejects_unreviewed_recipe(self):
        with patch.object(core,'PROFILE_SHA256','0'*64),self.assertRaises(core.PatchError):core._profile()

    def test_profile_bounds_overlap_and_record_edits_rejected(self):
        original = core._profile()
        variants=[]
        for at in [core.START-1,core.END,core.RECORDS[0][0]]:
            p=copy.deepcopy(original);p['patches'][0]['raw_offset']=at;variants.append(p)
        p=copy.deepcopy(original);p['patches'][1]['raw_offset']=p['patches'][0]['raw_offset'];variants.append(p)
        for profile in variants:
            data=json.dumps(profile).encode()
            with patch.object(Path,'read_bytes',return_value=data),patch.object(core,'PROFILE_SHA256',core.sha(data)),self.assertRaises(core.PatchError):
                core._profile()

    def test_optimized_python_keeps_layout_checks(self):
        result=subprocess.run([sys.executable,'-O','-c',
            'from d11patch.layout import validate_layout; validate_layout(bytes(0x70000))'],cwd=ROOT,capture_output=True,text=True)
        self.assertNotEqual(result.returncode,0)
        self.assertIn('Vector table mismatch',result.stderr)

    def test_optimized_python_keeps_profile_checks(self):
        result=subprocess.run([sys.executable,'-O','-c',
            "import d11patch.core as c; c.PROFILE_SHA256='0'*64; c._profile()"],cwd=ROOT,capture_output=True,text=True)
        self.assertNotEqual(result.returncode,0)
        self.assertIn('integrity mismatch',result.stderr)


class OwnerSnapshotIntegrationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        source=os.environ.get('D11_TEST_STOCK')
        if not source:raise unittest.SkipTest('Set D11_TEST_STOCK to your complete supported original snapshot ZIP')
        cls.snapshot=core.load_snapshot(source)
        cls.raw=cls.snapshot.raw
        cls.prepared=core.prepare(cls.snapshot)

    def setUp(self):
        workspace=ROOT/'.test-work';workspace.mkdir(exist_ok=True)
        self.temp=tempfile.TemporaryDirectory(prefix='owned-test-',dir=workspace)
        self.assertTrue(Path(self.temp.name).resolve().is_relative_to(workspace.resolve()))
        self.addCleanup(self.temp.cleanup)
        self.work=Path(self.temp.name)

    def snapshot_for(self,raw):
        return core.snapshot_from_bytes(archive_bytes(raw,self.snapshot.manifest))

    def test_original_source_qualified_and_restore_is_exact(self):
        self.assertEqual(core.inspect_snapshot(self.snapshot)['classification'],'supported-stock')
        self.assertEqual(self.prepared.original,self.raw[core.START:core.END])
        self.assertEqual(self.prepared.snapshot.archive,self.snapshot.archive)
        self.assertEqual(self.prepared.manifest['changed_bytes'],2361)
        self.assertEqual(self.prepared.manifest['patch_hunks'],208)
        self.assertFalse(self.prepared.manifest['firmware_written'])

    def test_reproduces_optional_archived_hardware_payload(self):
        reference=os.environ.get('D11_TEST_NATIVE')
        if not reference:self.skipTest('Set D11_TEST_NATIVE to the archived known-working native application payload')
        self.assertEqual(self.prepared.native,Path(reference).read_bytes())

    def test_32_synthetic_unit_records_preserved_and_change_their_own_outputs(self):
        rng=random.Random(8311)
        outputs=set()
        for index in range(32):
            record=bytes(rng.randrange(1,255) for _ in range(6))
            raw=bytearray(self.raw)
            for a,b in core.RECORDS:raw[a:b]=record
            raw=coherent(raw)
            with self.subTest(index=index):
                result=core.prepare(self.snapshot_for(raw))
                for a,b in core.RECORDS:
                    self.assertEqual(result.native[a-core.START:b-core.START],record)
                self.assertEqual(result.original,raw[core.START:core.END])
                self.assertEqual(result.snapshot.raw,raw)
                self.assertEqual(result.manifest['changed_bytes'],2361)
                outputs.add(core.sha(result.native))
        self.assertEqual(len(outputs),32)

    def test_outside_application_settings_preserved_in_the_backup(self):
        raw=bytearray(self.raw);raw[0x37000:0x37080]=bytes(range(128))
        result=core.prepare(self.snapshot_for(bytes(raw)))
        self.assertEqual(result.snapshot.raw[0x37000:0x37080],bytes(range(128)))
        self.assertEqual(result.native,self.prepared.native)

    def test_160_unrecognized_application_changes_rejected(self):
        rng=random.Random(317)
        offsets=set()
        while len(offsets)<160:
            at=rng.randrange(core.START,core.END)
            if not any(a<=at<b for a,b in core.RECORDS):offsets.add(at)
        for at in sorted(offsets):
            raw=bytearray(self.raw);raw[at]^=1
            with self.subTest(offset=hex(at)),self.assertRaises(core.PatchError):
                core.prepare(self.snapshot_for(coherent(raw)))

    def test_boot_header_loader_and_inconsistent_alias_rejected(self):
        for at in [0,1,2,3,4,0x2000,0x5900,0x48030]:
            raw=bytearray(self.raw);raw[at]^=1
            with self.subTest(offset=hex(at)),self.assertRaises(core.PatchError):
                core.prepare(self.snapshot_for(bytes(raw)))

    def test_mismatched_or_placeholder_unit_records_rejected(self):
        for value in [bytes(6),b'\xff'*6,b'broken']:
            raw=bytearray(self.raw)
            raw[0x8030:0x8036]=value
            if value!=b'broken':raw[0x8113:0x8119]=value
            with self.subTest(value=value.hex()),self.assertRaises(core.PatchError):
                core.prepare(self.snapshot_for(coherent(raw)))

    def test_already_native_is_identified_and_not_patched_again(self):
        raw=bytearray(self.raw);raw[core.START:core.END]=self.prepared.native
        snapshot=self.snapshot_for(coherent(raw))
        self.assertEqual(core.inspect_snapshot(snapshot)['classification'],'already-native')
        with self.assertRaises(core.PatchError):core.prepare(snapshot)

    def test_preimage_checks_are_enforced_independently(self):
        profile=copy.deepcopy(core._profile());profile['patches'][0]['before_sha256']='0'*64
        with patch.object(core,'_profile',return_value=profile),self.assertRaisesRegex(core.PatchError,'preimage'):
            core.prepare(self.snapshot)

    def test_modified_snapshot_object_cannot_bypass_archive_validation(self):
        raw=bytearray(self.raw);raw[0x10000]^=1
        crafted=core.Snapshot(bytes(raw),self.snapshot.archive,self.snapshot.manifest)
        for call in [core.inspect_snapshot,core.prepare]:
            with self.subTest(call=call.__name__),self.assertRaises(core.PatchError):call(crafted)

    def test_create_and_recompute_plan_without_modifying_input(self):
        path=self.work/'plan';core.write_plan(self.prepared,path)
        self.assertEqual(core.verify_plan(path),self.prepared.manifest)
        self.assertEqual((path/'backup.zip').read_bytes(),self.snapshot.archive)
        self.assertEqual((path/'original-normal.bin').read_bytes(),self.prepared.original)

    def test_existing_output_never_overwritten(self):
        path=self.work/'existing';path.mkdir();(path/'keep').write_text('untouched')
        with self.assertRaises(core.PatchError):core.write_plan(self.prepared,path)
        self.assertEqual((path/'keep').read_text(),'untouched')

    def test_plan_tampering_rejected_even_when_hashes_are_updated(self):
        for name in ['native-normal.bin','original-normal.bin','backup.zip','plan.json']:
            path=self.work/name.replace('.','-');core.write_plan(self.prepared,path)
            if name=='plan.json':
                manifest=json.loads((path/name).read_text());manifest['requires_live_exact_unit_and_loader_preflight']=False
                (path/name).write_text(json.dumps(manifest))
            else:
                data=bytearray((path/name).read_bytes());data[-10]^=1;(path/name).write_bytes(data)
                manifest=json.loads((path/'plan.json').read_text())
                manifest['artifact_sha256'][name]=core.sha(data)
                (path/'plan.json').write_text(json.dumps(manifest))
            with self.subTest(name=name),self.assertRaises(core.PatchError):core.verify_plan(path)

    def test_extra_files_and_truncated_payload_rejected(self):
        path=self.work/'plan';core.write_plan(self.prepared,path)
        (path/'extra').write_text('not part of plan')
        with self.assertRaises(core.PatchError):core.verify_plan(path)
        (path/'extra').unlink()
        (path/'native-normal.bin').write_bytes(self.prepared.native[:-1])
        with self.assertRaises(core.PatchError):core.verify_plan(path)

    def test_cli_prepare_verify_and_unknown_rejection(self):
        source=self.work/'source.zip';source.write_bytes(self.snapshot.archive)
        output=self.work/'result'
        for arguments in [['inspect',str(source)],['prepare',str(source),'--output-dir',str(output)],['verify',str(output)]]:
            result=subprocess.run([sys.executable,'-m','d11patch',*arguments],cwd=ROOT,capture_output=True,text=True)
            self.assertEqual(result.returncode,0,result.stderr)
            self.assertEqual(json.loads(result.stdout)['status'],'PASS')
        source.write_bytes(b'unknown firmware')
        result=subprocess.run([sys.executable,'-m','d11patch','prepare',str(source),'--output-dir',str(self.work/'rejected')],cwd=ROOT,capture_output=True,text=True)
        self.assertEqual(result.returncode,2)
        self.assertEqual(json.loads(result.stderr)['status'],'REJECTED')
        self.assertFalse((self.work/'rejected').exists())


if __name__=='__main__':
    unittest.main()
