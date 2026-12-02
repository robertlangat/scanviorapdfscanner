#!/usr/bin/env python3
"""Checks that every 64-bit native library in an APK supports 16 KB memory pages
(Google Play requirement for apps targeting Android 15+):
  * ELF LOAD segments aligned to >= 16 KB
  * if stored uncompressed, the zip data offset is 16 KB aligned
Usage: check_16kb.py app.apk"""
import struct, sys, zipfile

PAGE = 16384

def elf_min_load_align(data: bytes) -> int:
    if data[:4] != b"\x7fELF" or data[4] != 2:  # 64-bit only
        return PAGE
    endian = "<" if data[5] == 1 else ">"
    phoff = struct.unpack_from(endian + "Q", data, 0x20)[0]
    phentsize, phnum = struct.unpack_from(endian + "HH", data, 0x36)
    aligns = []
    for i in range(phnum):
        off = phoff + i * phentsize
        p_type = struct.unpack_from(endian + "I", data, off)[0]
        if p_type == 1:  # PT_LOAD
            aligns.append(struct.unpack_from(endian + "Q", data, off + 0x30)[0])
    return min(aligns) if aligns else PAGE

def main(path: str) -> int:
    bad = 0
    with zipfile.ZipFile(path) as z, open(path, "rb") as raw:
        for info in z.infolist():
            if not info.filename.startswith("lib/") or not info.filename.endswith(".so"):
                continue
            if not any(a in info.filename for a in ("arm64-v8a", "x86_64")):
                continue
            align = elf_min_load_align(z.read(info))
            raw.seek(info.header_offset + 26)
            name_len, extra_len = struct.unpack("<HH", raw.read(4))
            data_off = info.header_offset + 30 + name_len + extra_len
            zip_ok = info.compress_type != zipfile.ZIP_STORED or data_off % PAGE == 0
            ok = align >= PAGE and zip_ok
            bad += not ok
            print(f"{'OK  ' if ok else 'FAIL'} {info.filename}  elf_align={align}  stored={info.compress_type == zipfile.ZIP_STORED}  zip_aligned={zip_ok}")
    print("16 KB check:", "PASSED" if bad == 0 else f"{bad} library(ies) FAILED")
    return 1 if bad else 0

if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
