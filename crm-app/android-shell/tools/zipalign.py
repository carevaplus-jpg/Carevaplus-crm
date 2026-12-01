"""Rewrites an APK so every uncompressed (stored) entry starts on a 4-byte boundary,
the same job as Android's zipalign -p 4. Android 11+ needs resources.arsc stored and aligned.

usage: python3 zipalign.py in.apk out.apk
"""
import struct
import sys
import zipfile
import zlib


def main(src, dst):
    with zipfile.ZipFile(src) as zin, open(dst, "wb") as out:
        central = []
        for info in zin.infolist():
            data = zin.read(info.filename)
            name = info.filename.encode("utf-8")
            if info.compress_type == zipfile.ZIP_STORED:
                comp = data
            else:
                c = zlib.compressobj(9, zlib.DEFLATED, -15)
                comp = c.compress(data) + c.flush()
            crc = zipfile.crc32(data) & 0xFFFFFFFF
            offset = out.tell()
            extra = b""
            if info.compress_type == zipfile.ZIP_STORED:
                data_start = offset + 30 + len(name)
                pad = (-data_start) % 4
                extra = b"\x00" * pad
            dostime = (info.date_time[3] << 11) | (info.date_time[4] << 5) | (info.date_time[5] // 2)
            dosdate = ((info.date_time[0] - 1980) << 9) | (info.date_time[1] << 5) | info.date_time[2]
            out.write(struct.pack("<IHHHHHIIIHH", 0x04034B50, 20, 0x0800, info.compress_type, dostime, dosdate,
                                  crc, len(comp), len(data), len(name), len(extra)))
            out.write(name)
            out.write(extra)
            out.write(comp)
            central.append((name, info.compress_type, dostime, dosdate, crc, len(comp), len(data), offset))
        cd_start = out.tell()
        for name, method, t, d, crc, csize, usize, off in central:
            out.write(struct.pack("<IHHHHHHIIIHHHHHII", 0x02014B50, 20, 20, 0x0800, method, t, d,
                                  crc, csize, usize, len(name), 0, 0, 0, 0, 0, off))
            out.write(name)
        cd_size = out.tell() - cd_start
        out.write(struct.pack("<IHHHHIIH", 0x06054B50, 0, 0, len(central), len(central), cd_size, cd_start, 0))


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
