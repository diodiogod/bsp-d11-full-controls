"""Deterministic patching of each owner's validated snapshot; standard library only."""
from dataclasses import dataclass
from pathlib import Path
import hashlib
import io
import json
import re
import struct
import zipfile
import zlib

from .builtin import PROFILE_NAME, PROFILE_SHA256
from .layout import raw_to_analysis, analysis_to_raw, validate_layout, boot_image, require_raw_change_coverage

SIZE = 0x70000
START, END = 0x6000, 0x35b0c
RECORDS = ((0x8030,0x8036),(0x8113,0x8119))
MAX_ARCHIVE = 2 * 1024 * 1024
PLAN_FILES = {'backup.zip','original-normal.bin','native-normal.bin','plan.json'}


class PatchError(ValueError):
    """Incompatible, incomplete or inconsistent input. No output is admitted."""


def require(condition, message):
    if not condition:
        raise PatchError(message)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def _pairs(pairs):
    result = {}
    for key,value in pairs:
        require(key not in result, 'Duplicate JSON field')
        result[key] = value
    return result


def _constant(value):
    raise PatchError('Non-finite JSON value is unsupported: ' + value)


def _json(data):
    try:
        return json.loads(data.decode('utf-8'), object_pairs_hook=_pairs,parse_constant=_constant)
    except (UnicodeError,ValueError) as error:
        raise PatchError('Invalid JSON: ' + str(error)) from error


def _bounded(path, limit):
    with Path(path).open('rb') as stream:
        data = stream.read(limit + 1)
    require(len(data) <= limit, 'Input exceeds size limit')
    return data


def _profile():
    data = (Path(__file__).parent/'profiles'/PROFILE_NAME).read_bytes()
    require(sha(data) == PROFILE_SHA256, 'Built-in profile integrity mismatch')
    profile = _json(data)
    require(profile['schema'] == 'd11_patch_profile_v1', 'Unknown patch profile')
    require(profile['snapshot_bytes'] == SIZE and profile['application_start'] == START
            and profile['application_end_exclusive'] == END, 'Profile bounds mismatch')
    require(profile['preserved_record_ranges'] == [list(r) for r in RECORDS], 'Profile record scope mismatch')
    require(profile['block_bytes'] == 4096, 'Unsupported loader block geometry')
    previous = START
    total = 0
    for patch in profile['patches']:
        at = patch['raw_offset']
        try:
            new = bytes.fromhex(patch['replacement_hex'])
        except (ValueError,TypeError) as error:
            raise PatchError('Invalid replacement bytes') from error
        require(type(at) is int and new and previous <= at < at+len(new) <= END,
                'Overlapping, empty or out-of-application patch')
        require(all(at+len(new) <= lo or at >= hi for lo,hi in RECORDS),
                'Patch overlaps preserved unit records')
        require(re.fullmatch('[0-9a-f]{64}',patch['before_sha256']) is not None,
                'Invalid patch preimage digest')
        previous = at + len(new)
        total += len(new)
    require(total == profile['changed_bytes'] == 2361, 'Unexpected patch scope')
    return profile


@dataclass(frozen=True)
class Snapshot:
    raw: bytes
    archive: bytes
    manifest: dict


def snapshot_from_bytes(data):
    """Read only two named ZIP members; never extract paths from an archive."""
    require(isinstance(data,bytes) and len(data) <= MAX_ARCHIVE, 'Invalid or oversized snapshot archive')
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            members = archive.infolist()
            require(len(members) == 2 and {m.filename for m in members} == {'manifest.json','flash-range.bin'},
                    'Expected exactly manifest.json and flash-range.bin, without duplicates or extra paths')
            require(archive.getinfo('manifest.json').file_size <= 65536
                    and archive.getinfo('flash-range.bin').file_size == SIZE, 'Unexpected snapshot member sizes')
            require(all(not m.flag_bits & 1 for m in members), 'Encrypted snapshots are unsupported')
            manifest = _json(archive.read('manifest.json'))
            raw = archive.read('flash-range.bin')
    except (zipfile.BadZipFile,zlib.error,RuntimeError,NotImplementedError,EOFError) as error:
        raise PatchError('Invalid snapshot ZIP') from error
    require(type(manifest) is dict and len(raw) == SIZE, 'Invalid snapshot manifest/data')
    require(manifest.get('format') == 'd11_readback_snapshot_v1', 'Unsupported snapshot format')
    for key,value in {'scope_start':0,'scope_end_exclusive':SIZE,'verified_start':0,
                      'verified_end_exclusive':SIZE,'verified_bytes':SIZE,
                      'unverified_prefix_bytes':0,'unverified_suffix_bytes':0}.items():
        require(type(manifest.get(key)) is int and manifest[key] == value,
                'Snapshot must cover the entire verified range: ' + key)
    for key in ['metadata_gate_known','low_metadata_readable','range_finished','entire_stock_file_range_read']:
        require(manifest.get(key) is True, 'Snapshot incomplete or metadata not verified: ' + key)
    require(manifest.get('verified_range_sha256') == sha(raw)
            and manifest.get('data_file_sha256') == sha(raw), 'Snapshot data hash mismatch')
    binding = manifest.get('device_binding_sha256')
    require(type(binding) is str and re.fullmatch('[0-9a-f]{64}',binding) is not None,
            'Missing snapshot pairing binding')
    return Snapshot(raw,data,manifest)


def load_snapshot(path):
    """A complete inspector ZIP is required; unverified bare dumps are not admitted."""
    return snapshot_from_bytes(_bounded(path,MAX_ARCHIVE))


def _normal_fingerprint(raw):
    normal = bytearray(raw[START:END])
    for lo,hi in RECORDS:
        normal[lo-START:hi-START] = bytes(hi-lo)
    return sha(normal)


def _classification(snapshot, profile):
    raw = snapshot.raw
    require(len(raw) == SIZE, 'Snapshot size mismatch')
    require(raw[:5].hex() == profile['normal_boot_header_hex'], 'Unsupported normal boot metadata')
    lo,hi = profile['boot_code_start'],profile['boot_code_end_exclusive']
    require(sha(raw[lo:hi]) == profile['boot_code_sha256'], 'Unsupported boot-loader code')
    require(raw[0x40000:] == raw[:0x30000],
            'Readback alias pattern differs from the supported profile; physical capacity is not inferred')
    a,b = [raw[lo:hi] for lo,hi in RECORDS]
    require(a == b and a not in (bytes(6),b'\xff'*6), 'Unsupported or placeholder unit-record layout')
    require(int.from_bytes(raw[0x847b:0x847e],'little') == END-START, 'Application length metadata mismatch')
    fingerprint = _normal_fingerprint(raw)
    if fingerprint == profile['normalized_stock_application_sha256']:
        classification = 'supported-stock'
    elif fingerprint == profile['normalized_native_application_sha256']:
        classification = 'already-native'
    else:
        raise PatchError('Unsupported application code/settings. Only the two reviewed unit records may vary; no patch generated.')
    try:
        view = raw_to_analysis(raw)
        validate_layout(view)
        boot_image(raw)
        require(analysis_to_raw(view,raw[:1]) == raw, 'Raw/analysis transform failed round trip')
    except (ValueError,IndexError,struct.error) as error:
        raise PatchError('Unsupported independent firmware layout anchors: ' + str(error)) from error
    return classification


def inspect_snapshot(snapshot):
    require(snapshot == snapshot_from_bytes(snapshot.archive), 'Snapshot object differs from its verified archive')
    profile = _profile()
    classification = _classification(snapshot,profile)
    return {'profile_id':profile['id'],'classification':classification,
            'can_prepare':classification == 'supported-stock',
            'snapshot_verified_bytes':SIZE,'application_bytes':END-START,
            'unit_records_preserved':True,'entire_other_application_hash_matched':True,
            'live_device_match_verified':False,'hardware_revision_verified':False,
            'independent_failed_boot_recovery_verified':False,'firmware_written':False}


@dataclass(frozen=True)
class Prepared:
    snapshot: Snapshot
    original: bytes
    native: bytes
    manifest: dict


def prepare(snapshot):
    require(snapshot == snapshot_from_bytes(snapshot.archive), 'Snapshot object differs from its verified archive')
    profile = _profile()
    require(_classification(snapshot,profile) == 'supported-stock',
            'Native firmware already recognized. No repeat patch; use the original stock backup for a restore plan.')
    raw = snapshot.raw
    modified = bytearray(raw)
    for patch in profile['patches']:
        at = patch['raw_offset']
        new = bytes.fromhex(patch['replacement_hex'])
        require(sha(raw[at:at+len(new)]) == patch['before_sha256'], 'Patch preimage mismatch')
        modified[at:at+len(new)] = new
    modified = bytes(modified)
    require(_normal_fingerprint(modified) == profile['normalized_native_application_sha256'],
            'Prepared application fingerprint mismatch')
    try:
        changes = require_raw_change_coverage(raw,modified,START,END)
        view = raw_to_analysis(modified)
        validate_layout(view)
        require(analysis_to_raw(view,raw[:1]) == modified, 'Patched transform failed round trip')
    except ValueError as error:
        raise PatchError('Patch layout/coverage mismatch: ' + str(error)) from error
    require(len(changes) == profile['changed_bytes'], 'Changed byte count mismatch')
    require(raw[:START] == modified[:START] and raw[END:] == modified[END:], 'Unreviewed outside-application edit')
    require(all(raw[a:b] == modified[a:b] for a,b in RECORDS), 'Unit record changed')
    original,native = raw[START:END],modified[START:END]
    manifest = {'format':'d11_owner_patch_plan_v1','profile_id':profile['id'],'profile_sha256':PROFILE_SHA256,
                'source_snapshot_sha256':sha(snapshot.archive),'source_raw_sha256':sha(raw),
                'snapshot_pairing_binding_sha256':snapshot.manifest['device_binding_sha256'],
                'unit_records_sha256':sha(b''.join(raw[a:b] for a,b in RECORDS)),
                'application_start':START,'application_end_exclusive':END,'application_bytes':END-START,
                'reviewed_block_bytes':4096,'changed_bytes':len(changes),'patch_hunks':len(profile['patches']),
                'artifact_sha256':{'backup.zip':sha(snapshot.archive),'original-normal.bin':sha(original),'native-normal.bin':sha(native)},
                'unit_records_and_outside_application_preserved':True,
                'output_format':'raw application payloads, not full-chip images or vendor update containers',
                'contains_private_owner_data':True,'firmware_written':False,'installer_included':False,
                'requires_live_exact_unit_and_loader_preflight':True,
                'new_unit_boot_or_hardware_compatibility_proved':False,
                'independent_failed_boot_recovery_verified':False}
    return Prepared(snapshot,original,native,manifest)


def write_plan(prepared, directory):
    """Create a new owner-private directory. Never overwrite any existing backup."""
    directory = Path(directory)
    require(not directory.exists() and not directory.is_symlink(), 'Output already exists; choose a new directory')
    # Recompute before writing rather than trusting a caller-constructed plan.
    verified = prepare(snapshot_from_bytes(prepared.snapshot.archive))
    require(prepared == verified, 'Prepared object does not match its original backup')
    directory.mkdir()
    files = {'backup.zip':prepared.snapshot.archive,'original-normal.bin':prepared.original,
             'native-normal.bin':prepared.native,
             'plan.json':(json.dumps(prepared.manifest,indent=2)+'\n').encode('utf-8')}
    for name,data in files.items():
        with (directory/name).open('xb') as stream:
            stream.write(data)
    return prepared.manifest


def verify_plan(directory):
    directory = Path(directory)
    require(directory.is_dir() and not directory.is_symlink(), 'Expected a plan directory')
    entries = list(directory.iterdir())
    require({p.name for p in entries} == PLAN_FILES and all(p.is_file() and not p.is_symlink() for p in entries),
            'Plan must contain exactly four regular files, without symlinks')
    snapshot = load_snapshot(directory/'backup.zip')
    expected = prepare(snapshot)
    manifest = _json(_bounded(directory/'plan.json',65536))
    require(manifest == expected.manifest, 'Plan manifest does not match recomputed backup/profile')
    require(_bounded(directory/'original-normal.bin',END-START) == expected.original, 'Original restore payload mismatch')
    require(_bounded(directory/'native-normal.bin',END-START) == expected.native, 'Native payload mismatch')
    return manifest
