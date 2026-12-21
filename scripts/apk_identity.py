"""Read the unnamespaced manifest package from an Android binary XML APK."""
import struct
import zipfile

NONE = 0xffffffff


def check(ok):
    if not ok:
        raise ValueError("Invalid binary Android manifest")


def string_reader(chunk, header):
    count, styles, flags, start, style_start = struct.unpack_from("<5I", chunk, 8)
    limit = style_start or len(chunk)
    check(header >= 28 and header + (count + styles) * 4 <= start <= limit <= len(chunk))
    utf8 = bool(flags & 0x100)

    def read_string(index):
        check(index < count)
        offset = start + struct.unpack_from("<I", chunk, header + index * 4)[0]
        check(offset < limit)
        def length(pos, width):
            mark = 1 << (width * 8 - 1)
            check(pos + width <= limit)
            size = int.from_bytes(chunk[pos:pos + width], "little")
            pos += width
            if size & mark:
                check(pos + width <= limit)
                size = ((size ^ mark) << (width * 8)) | int.from_bytes(chunk[pos:pos + width], "little")
                pos += width
            return size, pos

        if utf8:
            _, offset = length(offset, 1)
            size, offset = length(offset, 1)
            width = 1
        else:
            size, offset = length(offset, 2)
            width = 2
        end = offset + size * width
        check(end + width <= limit and chunk[end:end + width] == b"\0" * width)
        return chunk[offset:end].decode("utf-8" if utf8 else "utf-16le")
    return read_string


def apk_package(path):
    with zipfile.ZipFile(path) as archive:
        manifests = [i for i in archive.infolist() if i.filename == "AndroidManifest.xml"]
        check(len(manifests) == 1 and 8 < manifests[0].file_size <= 4 * 1024 * 1024)
        xml = archive.read(manifests[0])
    kind, offset, size = struct.unpack_from("<HHI", xml)
    check(kind == 3 and offset == 8 and size == len(xml))
    string_at = None
    package = None
    stack = []
    while offset < size:
        kind, header, length = struct.unpack_from("<HHI", xml, offset)
        check(8 <= header <= length <= size - offset)
        data = xml[offset:offset + length]
        offset += length
        if kind == 1:
            check(string_at is None and package is None)
            string_at = string_reader(data, header)
        elif kind == 0x102:
            check(header == 16 and string_at is not None)
            ns, name, first, stride, count = struct.unpack_from("<IIHHH", data, header)
            check(first >= 20 and stride >= 20 and header + first + stride * count <= length)
            if not stack:
                check(package is None and ns == NONE and string_at(name) == "manifest")
                for i in range(count):
                    attr = struct.unpack_from("<IIIHBBI", data, header + first + stride * i)
                    attr_ns, attr_name, raw, value_size, _, value_type, value = attr
                    if attr_ns == NONE and string_at(attr_name) == "package":
                        check(package is None and value_size == 8 and value_type == 3)
                        package = string_at(value)
                        check(raw == NONE or string_at(raw) == package)
                check(package)
            stack.append((ns, name))
        elif kind == 0x103:
            check(header == 16 and stack and stack.pop() == struct.unpack_from("<II", data, header))
        else:
            check(kind in (0x180, 0x100, 0x101, 0x104))
    check(not stack and package)
    return package
