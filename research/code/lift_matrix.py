#!/usr/bin/env python3
"""Raw pypcode probe for existing AArch64 rule vectors; no rule solver."""

from __future__ import annotations

import json
import platform
import pypcode
import struct
from pathlib import Path

LANGUAGE = "AARCH64:LE:64:v8A"

CASES: tuple[tuple[str, tuple[int, ...], int], ...] = (
    ("PRIO", (0xB9408408, 0x51019100, 0xD65F03C0), 0x40),
    ("NORMAL_PRIO", (0xB9408008, 0xB9408409, 0x6B08013F, 0x54000040, 0xB9008408, 0xD65F03C0), 0x40),
    ("PID_TGID", (0xD5384108, 0xB40000A8, 0xB9461D09, 0xB9861908, 0xAA098100, 0xD65F03C0, 0x928002A0, 0xD65F03C0),
     0x40),
    ("TASKS", (0xF9420008, 0xF9420409, 0xF9000509, 0xF9000128, 0xD65F03C0), 0x40),
    ("PI_LOCK", (0x910A8008, 0x88E17D02, 0xD65F03C0), 0x40),
    ("ATOMIC_FLAGS",
     (0xD5384114, 0xAA0003F3, 0xF9402E89, 0x360000C9, 0x91016269, 0xC85F7D2A, 0xB240014A, 0xC80B7D2A, 0x35FFFFAB,
      0xD65F03C0), 0x40),
    ("REAL_CRED", (0x9104800A, 0xC8DFFD53, 0xAA1303E0, 0xD65F03C0), 0x40),
    ("CRED commit path", (0xD5384114, 0xF943C288, 0x911E0289, 0xC89FFD35, 0xD65F03C0), 0x40),
    ("CRED prepare path", (0xD5384114, 0xF943C288, 0xD65F03C0), 0x40),
    ("PI_TOP_TASK", (0xF9409008, 0xF9009001, 0xD65F03C0), 0x40),
    ("PI_BLOCKED_ON", (0xF903C041, 0xD65F03C0), 0x40),
    ("SCHED_TASK_GROUP", (0xF9009001, 0xD65F03C0), 0x40),
    ("SECCOMP", (0xD5384108, 0xB9486100, 0xD65F03C0), 0x40),
    ("COMM", (0xD5384108, 0x9120C108, 0xAA0803E1, 0x9400000D), 0x800),
    ("PI_WAITERS", (0x91000401, 0x9400000F), 0x40),
    ("LDR X19,[X10]", (0xF9400153,), 0x100),
    ("LDAR X19,[X10]", (0xC8DFFD53,), 0x100),
    ("LDXR X19,[X10]", (0xC85F7D53,), 0x100),
    ("STR X21,[X9]", (0xF9000135,), 0x100),
    ("STLR X21,[X9]", (0xC89FFD35,), 0x100),
    ("STXR W11,X21,[X9]", (0xC80B7D35,), 0x100),
    ("CAS W1,W2,[X8]", (0x88A17D02,), 0x100),
    ("CASA W1,W2,[X8]", (0x88E17D02,), 0x100),
    ("CASL W1,W2,[X8]", (0x88A1FD02,), 0x100),
    ("CASAL W1,W2,[X8]", (0x88E1FD02,), 0x100),
)


def bytes_for(words: tuple[int, ...]) -> bytes:
    return b"".join(struct.pack("<I", word) for word in words)


def main() -> None:
    records = []
    print(f"pypcode={pypcode.__version__}")
    print(f"python={platform.python_version()} machine={platform.machine()}")
    print(f"language={LANGUAGE}")
    print("method=Context.disassemble + Context.translate; each machine word translated independently")
    for label, words, pc in CASES:
        code = bytes_for(words)
        context = pypcode.Context(LANGUAGE)
        record = {
            "label": label,
            "start_pc": pc,
            "words": [f"{word:08x}" for word in words],
            "bytes_le": code.hex(),
            "requested_instruction_count": len(words),
            "translated_instruction_count": 0,
            "instructions": [],
        }
        print(f"\n=== {label} pc=0x{pc:x} words=" + " ".join(f"{w:08x}" for w in words) + " ===")
        print(f"bytes_le={code.hex()} expected_instructions={len(words)}")
        for index, word in enumerate(words):
            instruction_pc = pc + index * 4
            instruction_bytes = struct.pack("<I", word)
            item = {
                "pc": instruction_pc,
                "word": f"{word:08x}",
                "bytes_le": instruction_bytes.hex(),
            }
            try:
                disassembly = context.disassemble(instruction_bytes, base_address=instruction_pc, max_instructions=1)
                item["disassembly"] = str(disassembly.instructions[0])
                translation = context.translate(instruction_bytes, base_address=instruction_pc, max_bytes=4,
                                                max_instructions=1)
                item["pcode"] = str(translation)
                item["pcode_imark_count"] = item["pcode"].count("IMARK ")
                if item["pcode_imark_count"] == 1:
                    record["translated_instruction_count"] += 1
                print(f"\n  word=0x{word:08x} pc=0x{instruction_pc:x} {item['disassembly']}")
                print(item["pcode"], end="" if item["pcode"].endswith("\n") else "\n")
            except Exception as error:  # Preserve a per-word failure in the result record.
                item["error"] = f"{type(error).__name__}: {error}"
                print(f"\n  word=0x{word:08x} pc=0x{instruction_pc:x} ERROR {item['error']}")
            record["instructions"].append(item)
        record["success"] = record["translated_instruction_count"] == len(words)
        print(f"case_summary={record['translated_instruction_count']}/{len(words)} translated")
        records.append(record)

    result_path = Path(__file__).parent / "results" / "matrix.json"
    result_path.write_text(json.dumps({
        "pypcode_version": pypcode.__version__,
        "python_version": platform.python_version(),
        "machine": platform.machine(),
        "language_id": LANGUAGE,
        "method": "Context.disassemble and Context.translate one machine word at a time",
        "case_count": len(records),
        "requested_instruction_count": sum(record["requested_instruction_count"] for record in records),
        "translated_instruction_count": sum(record["translated_instruction_count"] for record in records),
        "success_count": sum(bool(record["success"]) for record in records),
        "cases": records,
    }, indent=2) + "\n", encoding="utf-8")
    print(f"\njson_result={result_path}")


if __name__ == "__main__":
    main()
