"""Construct a ZIP containing the binary Android XML needed for package checks."""
from struct import pack
from zipfile import ZipFile

NONE = 0xffffffff


def write_apk(path, package):
    strings = [b"manifest", b"package", package.encode("ascii")]
    encoded = bytearray()
    offsets = []
    for string in strings:
        offsets.append(len(encoded))
        encoded.extend(bytes([len(string), len(string)]) + string + b"\0")
    encoded.extend(b"\0" * (-len(encoded) % 4))
    start = 28 + len(strings) * 4
    pool = pack("<HH6I", 1, 28, start + len(encoded), len(strings), 0, 256, start, 0)
    pool += pack("<3I", *offsets) + encoded
    node = pack("<HHIII", 0x102, 16, 56, 1, NONE)
    node += pack("<II6H", NONE, 0, 20, 20, 1, 0, 0, 0)
    node += pack("<IIIHBBI", NONE, 1, 2, 8, 0, 3, 2)
    end = pack("<HHIIIII", 0x103, 16, 24, 1, NONE, NONE, 0)
    with ZipFile(path, "w") as apk:
        apk.writestr("AndroidManifest.xml", pack("<HHI", 3, 8, 8 + len(pool+node+end)) + pool+node+end)
