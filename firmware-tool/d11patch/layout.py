"""Validate the D11 CPU mapping using its vector table and scatter loader.

All addresses used by emulators must come from this module. Container offsets
are file coordinates, never CPU addresses. This module performs no device I/O.
"""
import struct
CONTAINER_ROM = 36796
LEGACY_CODE_OFFSET = 40960
LEGACY_CPU_BIAS = LEGACY_CODE_OFFSET - CONTAINER_ROM

def raw_to_analysis(raw):
    """Lossless word view with one omitted prefix byte and one FF sentinel."""
    _require(len(raw) >= 8 and len(raw) % 4 == 0, 'Unsupported firmware layout')
    middle = raw[1:-3]
    return b''.join((middle[i:i + 4][::-1] for i in range(0, len(middle), 4))) + raw[-3:] + b'\xff'

def analysis_to_raw(view, prefix):
    _require(len(prefix) == 1 and len(view) >= 8 and (len(view) % 4 == 0), 'Unsupported firmware layout')
    _require(view[-1:] == b'\xff', 'Analysis sentinel is not a stored raw byte')
    middle = view[:-4]
    return prefix + b''.join((middle[i:i + 4][::-1] for i in range(0, len(middle), 4))) + view[-4:-1]

def analysis_byte_to_raw(index, size):
    """Map a byte, never an exclusive range end, to its storage coordinate."""
    _require(0 <= index < size - 1 and size % 4 == 0, 'Unsupported firmware layout')
    return index // 4 * 4 + 4 - index % 4 if index < size - 4 else index + 1

def require_raw_change_coverage(before, after, start, end):
    """Reject omitted edits regardless of their source coordinate system."""
    _require(len(before) == len(after) and 0 <= start <= end <= len(before), 'Unsupported firmware layout')
    changes = [i for i, (a, b) in enumerate(zip(before, after)) if a != b]
    _require(all((start <= i < end for i in changes)), 'Payload omits changed raw bytes or includes an out-of-scope edit')
    return changes

def cpu_address(container_offset):
    return container_offset - CONTAINER_ROM

def validate_layout(view):
    stack, reset = struct.unpack_from('<II', view, CONTAINER_ROM)
    _require(stack == 268531648 and reset == 193, 'Vector table mismatch')
    _require(struct.unpack_from('<I', view, CONTAINER_ROM + 224)[0] == 4097, 'Unsupported firmware layout')
    loader = CONTAINER_ROM + 4096
    _require(view[loader:loader + 4] == bytes.fromhex('00f002f8'), 'Unsupported firmware layout')
    rel_start, rel_end = struct.unpack_from('<II', view, loader + 60)
    table_start, table_end = (rel_start + 4156, rel_end + 4156)
    _require(table_end - table_start == 32, 'Unsupported firmware layout')
    entries = [struct.unpack_from('<4I', view, CONTAINER_ROM + p) for p in range(table_start, table_end, 16)]
    _require(entries == [(179040, 268501008, 6436, 152058), (181968, 268507444, 17524, 4164)], 'Unsupported firmware layout')
    _require(view[CONTAINER_ROM + entries[0][3]:CONTAINER_ROM + entries[0][3] + 4] == bytes.fromhex('70b58d18'), 'Unsupported firmware layout')
    _require(view[CONTAINER_ROM + entries[1][3]:CONTAINER_ROM + entries[1][3] + 4] == bytes.fromhex('00230024'), 'Unsupported firmware layout')
    _require(view[CONTAINER_ROM + 159714:CONTAINER_ROM + 159714 + 9] == b'*\x07BSP-D11', 'Unsupported firmware layout')
    return {'container_rom_offset': hex(CONTAINER_ROM), 'legacy_code_cpu_bias': hex(LEGACY_CPU_BIAS), 'vector_stack': hex(stack), 'vector_reset': hex(reset), 'scatter_table': hex(table_start), 'scatter_entries': entries}

def cpu_image(view):
    validate_layout(view)
    return view[CONTAINER_ROM:]
BOOT_RAW_START = 8014
BOOT_RAW_END = 23210

def boot_image(raw):
    """Boot-area words have their own alignment, unlike the main word view."""
    _require(raw[BOOT_RAW_START - 4:BOOT_RAW_START] == bytes.fromhex('aa555a3b'), 'Unsupported firmware layout')
    payload = raw[BOOT_RAW_START:BOOT_RAW_END]
    _require(len(payload) == 15196 and len(payload) % 4 == 0, 'Unsupported firmware layout')
    image = b''.join((payload[i:i + 4][::-1] for i in range(0, len(payload), 4)))
    validate_boot_layout(image)
    return image

def validate_boot_layout(image):
    _require(struct.unpack_from('<4I', image) == (268547648, 4817, 4841, 4841), 'Unsupported firmware layout')
    _require(image[4816:4826] == bytes.fromhex('064800680078012801d0'), 'Unsupported firmware layout')
    _require(struct.unpack_from('<II', image, 4848) == (193, 625), 'Unsupported firmware layout')
    _require(image[192:200] == bytes.fromhex('0348854603f044fc'), 'Unsupported firmware layout')
    _require(struct.unpack_from('<II', image, 204) == (625, 268547648), 'Unsupported firmware layout')
    _require(image[14672:14678] == bytes.fromhex('064c0125064e'), 'Unsupported firmware layout')
    _require(struct.unpack_from('<II', image, 14700) == (14924, 14956), 'Unsupported firmware layout')
    entries = [struct.unpack_from('<4I', image, p) for p in (14924, 14940)]
    _require(entries == [(14956, 268500992, 508, 14708), (15192, 268501500, 9444, 14836)], 'Unsupported firmware layout')
    _require(image[14708:14712] == bytes.fromhex('70b58c18'), 'Unsupported firmware layout')
    _require(image[14836:14840] == bytes.fromhex('002001e0'), 'Unsupported firmware layout')
    return {'raw_word_start': hex(BOOT_RAW_START), 'raw_end_exclusive': hex(BOOT_RAW_END), 'cpu_base': 0, 'vector_stack': '0x1001b640', 'vector_reset': '0x12d1', 'scatter_table': '0x3a4c', 'scatter_entries': entries, 'independent_failed_boot_recovery_verified': False}

def _require(condition,message):
    if not condition:
        raise ValueError(message)

