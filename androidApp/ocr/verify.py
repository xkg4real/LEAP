#!/usr/bin/env python3
"""Check unpacked ELF segments in LEAP's preview APK. zipalign is a separate CI check."""
import hashlib
import struct
import sys
import zipfile

LIBRARIES = ("libjpgt.so", "liblept.so", "libpngt.so", "libtess.so")
ABIS = ("x86", "armeabi-v7a", "x86_64", "arm64-v8a")
MODEL_SHA256 = "fb312ebe119a7673ca68c0a9f7b9ddd13a704f64609dd22f2fd606889c918de6"
PAGE_SIZE = 16384


def verify_elf(name, data):
    # Android 64-bit little-endian ELF. A larger alignment is valid too.
    if data[:6] != b"\x7fELF\x02\x01":
        raise ValueError(f"{name} is not ELF64 LE")
    offset, = struct.unpack_from("<Q", data, 32)
    stride, count = struct.unpack_from("<HH", data, 54)
    loads = 0
    for index in range(count):
        kind, _, file_pos, address, _, _, _, alignment = struct.unpack_from(
            "<IIQQQQQQ", data, offset + index * stride
        )
        if kind == 1:  # PT_LOAD
            loads += 1
            if alignment < PAGE_SIZE or (file_pos - address) % PAGE_SIZE:
                raise ValueError(f"{name} PT_LOAD {index} is not 16KB aligned ({alignment})")
    if not loads:
        raise ValueError(f"{name} has no PT_LOAD segments")


def verify_apk(path):
    with zipfile.ZipFile(path) as apk:
        if hashlib.sha256(apk.read("assets/kor.traineddata")).hexdigest() != MODEL_SHA256:
            raise ValueError("Korean OCR model changed. Check compatibility and its license.")
        for abi in ABIS:
            for lib in LIBRARIES:
                apk.getinfo(f"lib/{abi}/{lib}")
        for name in apk.namelist():
            if name.startswith(("lib/x86_64/", "lib/arm64-v8a/")) and name.endswith(".so"):
                verify_elf(name, apk.read(name))
    print(f"{path} OK. OCR model, four ABIs and 16KB alignment verified.")


if __name__ == "__main__":
    verify_apk(sys.argv[1])
