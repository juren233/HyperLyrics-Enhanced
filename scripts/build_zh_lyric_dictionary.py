#!/usr/bin/env python3
# Copyright 2026 juren233
# Licensed under the Apache License, Version 2.0
# http://www.apache.org/licenses/LICENSE-2.0
#
# Upstream dictionary sources:
# - MIT jieba (`dict.txt`): word entries, frequencies, and part-of-speech (POS) tags
# - MIT chinese-xinhua: Chinese idiom markers (`isIdiom`)
#
# Builds the POS-filtered offline Chinese lyric dictionary in the `HLD1`
# columnar prefix-coded binary format compressed with `xz -9e`.

from __future__ import annotations

import argparse
import lzma
import struct
import sys
from collections import Counter
from pathlib import Path

MAGIC = b"HLD1"
MAX_WORD_LEN = 5

LYRIC_ALLOW: frozenset[str] = frozenset({
    "白月光", "温柔乡", "一剪梅", "全宇宙", "平安夜", "万圣节", "红绿灯", "十字路",
    "斑马线", "蒲公英", "风信子", "满天星", "美人鱼", "白雪公主", "罗密欧", "朱丽叶",
    "蓝莲花", "彼岸花", "暴风雨", "彩虹桥", "玻璃心", "纸飞机", "八音盒", "大冒险",
    "四叶草", "勿忘我", "康乃馨", "栀子花", "桂花香", "安全感", "归属感", "仪式感",
    "破碎感", "少年感", "烟火气", "一整夜", "爱上你", "喜欢你", "想念你", "电影院",
    "游乐园", "游乐场", "图书馆", "咖啡馆", "便利店", "摩天轮", "薰衣草", "时光机",
    "留声机", "过山车", "热气球", "旋转木马", "晴天娃娃", "流星雨", "牵手", "救赎",
    "轻吻", "蝉鸣", "夜雨", "心雨", "泪雨", "相拥", "星海", "桑田", "释怀", "黎明",
    "一眨眼",
})

NON_PERSON_LYRIC_TAIL: frozenset[str] = frozenset(
    "夜节灯花草雨风雪感乡桥街店馆园轮船伞琴笛诗酒茶盒球线铃塔亭楼阁殿"
)

ADMIN_SUFFIX: tuple[str, ...] = (
    "省", "市", "县", "区", "镇", "乡", "村", "旗", "盟", "州", "郡",
)

CORE_GENERAL_POS: frozenset[str] = frozenset({
    "v", "a", "d", "t", "r", "s", "f", "c", "p", "o", "e", "y", "u",
    "ad", "an", "vn", "vd", "vi", "vq", "rr", "rz", "df", "h",
})

IDIOMATIC_POS: frozenset[str] = frozenset({"l", "i", "z"})

ACAD_END: tuple[str, ...] = (
    "学", "症", "炎", "菌", "酶", "酯", "酸", "碱", "盐", "烷", "烯", "炔",
    "醇", "酚", "醚", "醛", "酮", "胺", "腈", "剂", "素", "性", "率", "量",
    "度", "法", "仪", "器", "型", "式", "科", "属", "纲", "目", "局", "委",
    "厅", "部", "署", "院", "所", "厂", "矿", "社", "司", "行", "会", "党",
    "团", "军", "师", "旅", "营", "省", "市", "县", "区", "镇", "乡", "村",
    "旗", "盟", "州", "郡", "府", "费", "税", "款", "债", "券", "股", "汇",
    "险", "额", "价", "值", "氏", "帝", "公", "侯", "伯", "爵",
    "先生", "女士", "教授", "博士", "经理", "局长", "书记", "主席", "总理",
    "总统", "部长", "价格", "设备", "包装", "工程", "管理", "系统", "技术",
    "公司", "集团", "银行", "政府", "大学", "学院", "中心", "委员会",
)


def load_jieba_pos(jieba_dict_path: Path) -> dict[str, str]:
    pos_map: dict[str, str] = {}
    with jieba_dict_path.open("r", encoding="utf-8") as fh:
        for raw_line in fh:
            line = raw_line.strip()
            if not line:
                continue
            parts = line.split()
            if len(parts) < 3:
                continue
            word, _, pos = parts[0], parts[1], parts[2]
            pos_map[word] = pos
    return pos_map


def read_input_entries(input_path: Path) -> list[tuple[str, int, bool]]:
    raw_bytes = input_path.read_bytes()
    if raw_bytes[:2] == b"\xfd7":
        # XZ stream
        decompressed = lzma.decompress(raw_bytes)
    else:
        decompressed = raw_bytes

    if decompressed[:4] == MAGIC:
        return decode_hld1(decompressed)

    entries: list[tuple[str, int, bool]] = []
    text = decompressed.decode("utf-8")
    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        parts = line.split("\t")
        if len(parts) < 2:
            continue
        word = parts[0]
        if not (1 <= len(word) <= MAX_WORD_LEN):
            continue
        weight = int(parts[1].strip())
        if weight <= 0:
            continue
        is_idiom = len(parts) >= 3 and parts[2].strip() == "1"
        entries.append((word, weight, is_idiom))
    return entries


def decode_hld1(data: bytes) -> list[tuple[str, int, bool]]:
    if data[:4] != MAGIC:
        raise ValueError("Invalid HLD1 magic")
    max_len = data[4]
    pos = 5
    out: list[tuple[str, int, bool]] = []
    for word_len in range(1, max_len + 1):
        (count,) = struct.unpack_from("<I", data, pos)
        pos += 4
        prev_word = ""
        words: list[str] = []
        for _ in range(count):
            prefix_len = data[pos]
            pos += 1
            if prefix_len > len(prev_word) or prefix_len >= word_len:
                raise ValueError(f"Corrupt sharedPrefixLen={prefix_len} for word_len={word_len}")
            need_chars = word_len - prefix_len
            chars: list[str] = []
            for _ in range(need_chars):
                b0 = data[pos]
                if b0 < 0x80:
                    chars.append(chr(b0))
                    pos += 1
                elif (b0 & 0xE0) == 0xC0:
                    cp = ((b0 & 0x1F) << 6) | (data[pos + 1] & 0x3F)
                    chars.append(chr(cp))
                    pos += 2
                elif (b0 & 0xF0) == 0xE0:
                    cp = ((b0 & 0x0F) << 12) | ((data[pos + 1] & 0x3F) << 6) | (data[pos + 2] & 0x3F)
                    chars.append(chr(cp))
                    pos += 3
                else:
                    raise ValueError(f"Unexpected non-BMP UTF-8 lead byte: 0x{b0:02x}")
            word = prev_word[:prefix_len] + "".join(chars)
            words.append(word)
            prev_word = word
        for i in range(count):
            packed = data[pos + i]
            weight = packed & 0x7F
            is_idiom = (packed & 0x80) != 0
            out.append((words[i], weight, is_idiom))
        pos += count
    if pos != len(data):
        raise ValueError(f"Trailing bytes in HLD1 stream: pos={pos}, len={len(data)}")
    return out


def should_keep_entry(
    word: str,
    weight: int,
    is_idiom: bool,
    pos_map: dict[str, str],
) -> bool:
    wlen = len(word)
    if wlen == 1 or is_idiom:
        return True
    if word in LYRIC_ALLOW:
        return True
    pos = pos_map.get(word)
    if pos is None:
        # Custom supplement words not present in jieba/dict.txt
        return True

    if pos == "nt":
        return wlen == 2 and weight >= 30

    if pos in ("nr", "nrt", "nrfg"):
        if wlen == 2:
            return weight >= 15
        if wlen == 3:
            return pos == "nr" and weight >= 18 and word[-1] in NON_PERSON_LYRIC_TAIL
        return False

    if pos == "nz":
        if wlen == 2:
            return weight >= 15
        if wlen == 3:
            return weight >= 18 and word[-1] in NON_PERSON_LYRIC_TAIL
        return False

    if pos == "ns":
        if wlen == 2:
            return weight >= 15
        if wlen == 3:
            return weight >= 35 and not word.endswith(ADMIN_SUFFIX)
        return False

    if pos in ("m", "mq", "q"):
        if wlen == 2:
            return weight >= 15
        if wlen == 3:
            return weight >= 22
        return False

    if pos in CORE_GENERAL_POS:
        if wlen in (2, 3):
            return True
        if wlen == 4:
            return weight >= 18
        if wlen == 5:
            return weight >= 30
        return False

    if pos in IDIOMATIC_POS:
        if wlen == 2:
            return True
        if wlen == 3:
            return weight >= 10
        if wlen == 4:
            return weight >= 15
        if wlen == 5:
            return weight >= 28
        return False

    # Common nouns (n, b, j) and any other unmatched POS tags
    if wlen == 2:
        return True
    if wlen == 3:
        return not word.endswith(ACAD_END) and weight >= 12
    if wlen == 4:
        return not word.endswith(ACAD_END) and weight >= 24
    return False


def utf16_key(word: str) -> tuple[int, ...]:
    return tuple(ord(ch) for ch in word)


def encode_hld1(entries: list[tuple[str, int, bool]]) -> tuple[bytes, dict[int, int]]:
    grouped: dict[int, dict[str, tuple[int, bool]]] = {
        length: {} for length in range(1, MAX_WORD_LEN + 1)
    }
    for word, weight, is_idiom in entries:
        wlen = len(word)
        if not (1 <= wlen <= MAX_WORD_LEN) or weight <= 0:
            continue
        for ch in word:
            if ord(ch) > 0xFFFF:
                raise ValueError(f"Non-BMP character U+{ord(ch):X} in word {word!r}")
        clamped = max(1, min(127, weight))
        prev = grouped[wlen].get(word)
        if prev is None:
            grouped[wlen][word] = (clamped, is_idiom)
        else:
            grouped[wlen][word] = (max(prev[0], clamped), prev[1] or is_idiom)

    buf = bytearray()
    buf.extend(MAGIC)
    buf.append(MAX_WORD_LEN)

    counts: dict[int, int] = {}
    for word_len in range(1, MAX_WORD_LEN + 1):
        bucket = grouped[word_len]
        sorted_words = sorted(bucket.keys(), key=utf16_key)
        count = len(sorted_words)
        counts[word_len] = count
        buf.extend(struct.pack("<I", count))

        # Column 1: prefix-coded UTF-8 words
        prev_word = ""
        for word in sorted_words:
            shared = 0
            limit = min(len(prev_word), word_len - 1)
            while shared < limit and prev_word[shared] == word[shared]:
                shared += 1
            buf.append(shared)
            buf.extend(word[shared:].encode("utf-8"))
            prev_word = word

        # Column 2: packed weights (bits 0..6 = weight 1..127, bit 7 = isIdiom)
        for word in sorted_words:
            w, is_idiom = bucket[word]
            packed = (w & 0x7F) | (0x80 if is_idiom else 0)
            buf.append(packed)

    return bytes(buf), counts


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Filter zh_lyric_words using jieba POS tags and encode as HLD1 + xz -9e."
    )
    parser.add_argument(
        "--input",
        type=Path,
        default=Path("app/src/main/assets/dictionary/zh_lyric_words.xz"),
        help="Input TSV/XZ or HLD1/XZ dictionary path.",
    )
    parser.add_argument(
        "--jieba-dict",
        type=Path,
        required=True,
        help="Path to upstream MIT jieba dict.txt with POS tags.",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("app/src/main/assets/dictionary/zh_lyric_words.xz"),
        help="Output HLD1/XZ dictionary path.",
    )
    args = parser.parse_args(argv)

    # Fully read inputs into memory before touching output path.
    pos_map = load_jieba_pos(args.jieba_dict)
    input_entries = read_input_entries(args.input)
    before_counts = Counter(len(w) for w, _, _ in input_entries)
    before_idioms = sum(1 for _, _, is_i in input_entries if is_i)

    kept_entries = [
        entry for entry in input_entries
        if should_keep_entry(entry[0], entry[1], entry[2], pos_map)
    ]

    hld1_bytes, after_counts = encode_hld1(kept_entries)

    # Round-trip integrity check before compressing/writing.
    decoded = decode_hld1(hld1_bytes)
    assert len(decoded) == sum(after_counts.values()), "HLD1 round-trip count mismatch"
    after_idioms = sum(1 for _, _, is_i in decoded if is_i)
    assert after_idioms == before_idioms, f"Idiom count changed: {before_idioms} -> {after_idioms}"

    compressed = lzma.compress(
        hld1_bytes,
        format=lzma.FORMAT_XZ,
        check=lzma.CHECK_CRC64,
        filters=[{
            "id": lzma.FILTER_LZMA2,
            "preset": 9 | lzma.PRESET_EXTREME,
            "dict_size": 1024 * 1024,
        }],
    )

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_bytes(compressed)

    input_size = args.input.stat().st_size if args.input.exists() else 0
    print(f"Jieba POS entries: {len(pos_map)}")
    print(f"Input entries:  {len(input_entries)} (idioms={before_idioms}), by len={dict(sorted(before_counts.items()))}")
    print(f"Output entries: {len(decoded)} (idioms={after_idioms}), by len={after_counts}")
    print(f"Raw HLD1 bytes: {len(hld1_bytes)} ({len(hld1_bytes) / 1024:.2f} KiB)")
    print(f"XZ -9e bytes:   {len(compressed)} ({len(compressed) / 1024:.2f} KiB)")
    if input_size > 0 and args.input.resolve() != args.output.resolve():
        print(f"Saved vs input: {input_size - len(compressed)} bytes ({(input_size - len(compressed)) / 1024:.2f} KiB)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
