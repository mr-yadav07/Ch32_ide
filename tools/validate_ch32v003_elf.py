#!/usr/bin/env python3
"""Validate CH32V003F4P6 ELF32/RVE image and Intel HEX address/checksum ranges."""
from pathlib import Path
import struct
import sys

FLASH_START, FLASH_SIZE = 0x00000000, 16 * 1024
RAM_START, RAM_SIZE = 0x20000000, 2 * 1024
ELF_PATH, HEX_PATH, BIN_PATH = map(Path, sys.argv[1:4])
blob = ELF_PATH.read_bytes()
if len(blob) < 52 or blob[:4] != b"\x7fELF":
    raise SystemExit("invalid ELF file")
if blob[4] != 1 or blob[5] != 1:
    raise SystemExit("expected little-endian ELF32")
(e_type, e_machine, e_version, e_entry, e_phoff, e_shoff, e_flags,
 e_ehsize, e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx) = struct.unpack_from("<HHIIIIIHHHHHH", blob, 16)
if e_machine != 243:
    raise SystemExit(f"expected RISC-V ELF machine 243, got {e_machine}")
if not (e_flags & 0x8):
    raise SystemExit(f"ELF RVE ABI flag missing (e_flags=0x{e_flags:08x}); not ILP32E")
if e_entry < FLASH_START or e_entry >= FLASH_START + FLASH_SIZE:
    raise SystemExit(f"entry point outside CH32V003 Flash: 0x{e_entry:08x}")
if e_phentsize != 32 or e_shentsize != 40:
    raise SystemExit("unexpected ELF32 program/section header size")

load_segments = []
for i in range(e_phnum):
    off = e_phoff + i * e_phentsize
    p_type, p_offset, p_vaddr, p_paddr, p_filesz, p_memsz, p_flags, p_align = struct.unpack_from("<IIIIIIII", blob, off)
    if p_type != 1 or p_memsz == 0:
        continue
    load_segments.append((p_vaddr, p_paddr, p_filesz, p_memsz))
    if p_filesz and FLASH_START <= p_paddr < FLASH_START + FLASH_SIZE:
        if p_paddr + p_filesz > FLASH_START + FLASH_SIZE:
            raise SystemExit(f"load image exceeds 16 KiB Flash: paddr=0x{p_paddr:08x}, size={p_filesz}")
    elif p_filesz and RAM_START <= p_paddr < RAM_START + RAM_SIZE:
        raise SystemExit(f"unexpected file-backed load segment in SRAM: paddr=0x{p_paddr:08x}, size={p_filesz}; RAM reservations must be NOLOAD")
    elif p_filesz:
        raise SystemExit(f"load image has an invalid physical address: paddr=0x{p_paddr:08x}, size={p_filesz}")
    if RAM_START <= p_vaddr < RAM_START + RAM_SIZE:
        if p_vaddr + p_memsz > RAM_START + RAM_SIZE:
            raise SystemExit(f"load segment exceeds 2 KiB SRAM: vaddr=0x{p_vaddr:08x}, size={p_memsz}")
    elif not (FLASH_START <= p_vaddr < FLASH_START + FLASH_SIZE):
        raise SystemExit(f"unsupported load segment address: vaddr=0x{p_vaddr:08x}")
if not load_segments:
    raise SystemExit("ELF contains no loadable segments")

# Check allocated sections, including NOBITS SRAM sections.
names = blob[e_shoff + e_shstrndx * e_shentsize + 16:e_shoff + e_shstrndx * e_shentsize + 20]
str_off, str_size = struct.unpack_from("<II", blob, e_shoff + e_shstrndx * e_shentsize + 16)
strtab = blob[str_off:str_off + str_size]
for i in range(e_shnum):
    off = e_shoff + i * e_shentsize
    sh_name, sh_type, sh_flags, sh_addr, sh_offset, sh_size = struct.unpack_from("<IIIIII", blob, off)
    if not (sh_flags & 0x2) or sh_size == 0:  # SHF_ALLOC
        continue
    end = sh_addr + sh_size
    in_flash = FLASH_START <= sh_addr and end <= FLASH_START + FLASH_SIZE
    in_ram = RAM_START <= sh_addr and end <= RAM_START + RAM_SIZE
    if not (in_flash or in_ram):
        name = strtab[sh_name:].split(b"\0", 1)[0].decode("ascii", "replace") if sh_name < len(strtab) else "?"
        raise SystemExit(f"allocated section {name} outside target memory: 0x{sh_addr:08x}+{sh_size}")

# Validate every Intel HEX record checksum and every programmed byte address.
records = HEX_PATH.read_text().splitlines()
base = 0
saw_eof = False
data_bytes = 0
for line_no, line in enumerate(records, 1):
    if not line.startswith(":"):
        raise SystemExit(f"invalid Intel HEX record at line {line_no}")
    try:
        rec = bytes.fromhex(line[1:])
    except ValueError as exc:
        raise SystemExit(f"bad hex at line {line_no}: {exc}")
    if len(rec) < 5 or (sum(rec) & 0xff):
        raise SystemExit(f"bad Intel HEX checksum/record at line {line_no}")
    count = rec[0]
    if len(rec) != count + 5:
        raise SystemExit(f"Intel HEX length mismatch at line {line_no}")
    address = (rec[1] << 8) | rec[2]
    kind = rec[3]
    payload = rec[4:4 + count]
    if kind == 0:
        absolute = base + address
        if absolute < FLASH_START or absolute + count > FLASH_START + FLASH_SIZE:
            raise SystemExit(f"HEX data outside CH32V003 Flash at line {line_no}: 0x{absolute:08x}")
        data_bytes += count
    elif kind == 1:
        saw_eof = True
        break
    elif kind == 2 and count == 2:
        base = int.from_bytes(payload, "big") << 4
    elif kind == 4 and count == 2:
        base = int.from_bytes(payload, "big") << 16
    elif kind in (3, 5):
        continue
    else:
        raise SystemExit(f"unsupported Intel HEX record type {kind} at line {line_no}")
if not saw_eof or data_bytes == 0:
    raise SystemExit("Intel HEX is missing EOF or contains no data")

binary = BIN_PATH.read_bytes()
if not binary or len(binary) > FLASH_SIZE:
    raise SystemExit(f"binary size invalid for 16 KiB Flash: {len(binary)} bytes")
print(f"PASS: ELF32 RISC-V ILP32E, entry 0x{e_entry:08x}, {len(load_segments)} load segment(s)")
print(f"PASS: Intel HEX checksums and Flash bounds ({data_bytes} data bytes)")
print(f"PASS: BIN length {len(binary)} bytes fits 16 KiB Flash")
