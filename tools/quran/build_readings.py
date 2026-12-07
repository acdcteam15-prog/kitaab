#!/usr/bin/env python3
"""Builds assets/quran/readings/* from the quran-ws dataset (https://github.com/quran-ws/quran-text, CC BY 4.0;
Quran text and fonts: King Fahd Glorious Qur'an Printing Complex, KFGQPC).

usage: build_readings.py <quran-text repo dir> <assets/quran dir>

Per reading <r> in warsh, qalun, duri, shubah it writes
  readings/<r>.txt   one entry per line: the ayat of the reading in mushaf order (signs attached to their word, never a separate token).
                     Warsh, Qalun and Duri do not count the basmala of Al-Fatiha as an ayah: it is entry 0, shown without a ring.
  readings/<r>.pg    the printed pages: same row syntax as pages.txt, ayah numbers are entries of readings/<r>.txt
  readings/<r>.meta  S rows (surah, first entry, ayah count), page headers, sajdas, basmala text, and the two maps
                     to / from the Hafs numbering (the app keeps ONE progress mark in Hafs numbering)
  readings/fonts/<r>.ttf   the matching KFGQPC font (the text uses glyphs only this font draws)
"""
import csv, json, os, shutil, sys

SRC, OUT = sys.argv[1], sys.argv[2]
READINGS = ["warsh", "qalun", "duri", "shubah"]
FONT = {"warsh": "UthmanicWarsh-v-3.0.ttf", "qalun": "UthmanicQaloun-v-3.0.ttf", "duri": "UthmanicDouri-V20.ttf", "shubah": "UthmanicShubah-v-3.0.ttf"}
os.makedirs(os.path.join(OUT, "readings", "fonts"), exist_ok=True)

amap = list(csv.DictReader(open(os.path.join(SRC, "data/ayah-map.csv"), encoding="utf-8")))
hafs_index = {}
g = 0
for row in amap:
    hafs_index[(int(row["surah"]), int(row["ayah"]))] = g
    g += 1
assert g == 6236


def build(r):
    d = json.load(open(os.path.join(SRC, f"data/mushaf/{r}.json"), encoding="utf-8"))
    words = list(d["words"])
    n = len(words)
    # signs
    types = d["mark_types"]
    before = {}; after = {}
    sajda_words = set()
    for pos, t in d["marks"]:
        sign = types[t]["sign"]
        if types[t]["side"] == "before": before.setdefault(pos, []).append(sign)
        else: after.setdefault(pos, []).append(sign)
        if types[t]["kind"] == "sajdah": sajda_words.add(pos)
    text = [("".join(before.get(i, [])) + w + "".join(after.get(i, []))) for i, w in enumerate(words)]

    surah_starts = d["surah_starts"]; ayah_starts = d["ayah_starts"]
    page_starts = d["page_starts"]; line_starts = d["line_starts"]
    assert len(surah_starts) == 114 and len(page_starts) == 604
    assert max(ayah_starts) < n and max(line_starts) < n, (r, n, max(ayah_starts))
    surahs = d["surahs"]

    # entries: (surah, ayah number or 0 for the unnumbered basmala, first word, end word exclusive)
    entries = []
    bas_first = surah_starts[0]; first_ayah_word = ayah_starts[0]
    unnumbered = first_ayah_word > bas_first        # Warsh, Qalun, Duri: Fatiha's basmala is words 0..3 and not an ayah
    if unnumbered: entries.append((1, 0, bas_first, first_ayah_word))
    ai = 0
    for s in range(114):
        cnt = surahs[s]["ayah_count"]
        end_s = surah_starts[s + 1] if s < 113 else n
        for a in range(1, cnt + 1):
            st = ayah_starts[ai]; en = ayah_starts[ai + 1] if ai + 1 < len(ayah_starts) else n
            if a == cnt: en = end_s
            entries.append((s + 1, a, st, en)); ai += 1
    assert ai == len(ayah_starts), (r, ai, len(ayah_starts))
    total = len(entries)
    word_to_entry = [-1] * n
    for i, (s, a, st, en) in enumerate(entries):
        for w in range(st, en): word_to_entry[w] = i
    assert all(x >= 0 for x in word_to_entry), (r, "uncovered words", word_to_entry.count(-1))
    ayat = [" ".join(text[st:en]) for (_, _, st, en) in entries]

    # surah banner positions
    surah_at_word = {surah_starts[s]: s + 1 for s in range(114)}
    line_set = set(line_starts)
    for w in surah_at_word: assert w in line_set, (r, "surah does not start a line", surah_at_word[w])

    # pages
    first_line_of_page = []
    li = 0
    page_lines = []
    ls = list(line_starts)
    for p in range(604):
        lo = page_starts[p]; hi = page_starts[p + 1] if p < 603 else n
        lines = [x for x in ls if lo <= x < hi]
        assert lines and lines[0] == lo, (r, p)
        page_lines.append(lines)
    bas_row_text = " ".join(text[bas_first:first_ayah_word]) if unnumbered else None
    pages = []
    header_s = []; header_j = []
    juz_starts = d["juz_starts"]
    rows_per_page = []
    for p in range(604):
        lo = page_starts[p]; hi = page_starts[p + 1] if p < 603 else n
        rows = []
        cnt = 0
        lines = page_lines[p]
        for k, lstart in enumerate(lines):
            lend = lines[k + 1] if k + 1 < len(lines) else hi
            if lstart in surah_at_word:
                s = surah_at_word[lstart]
                rows.append(f"H{s}"); cnt += 1
                if s == 1 and unnumbered:
                    pass                      # the basmala words are the first text line of Al-Fatiha, an unnumbered entry
                elif s != 9 and s != 1:
                    rows.append("B"); cnt += 1
            items = []
            w = lstart
            while w < lend:
                e = word_to_entry[w]; es, ea, est, een = entries[e]
                to = min(lend, een)
                items.append(f"{e}.{w - est}.{to - 1 - est}")
                if to == een and ea != 0: items.append(f"{e}.e")
                w = to
            rows.append("T" + ",".join(items)); cnt += 1
        rows_per_page.append(cnt)
        pages.append("|".join(rows))
        s_first = entries[word_to_entry[lo]][0]
        header_s.append(s_first)
        j = 0
        while j + 1 < len(juz_starts) and juz_starts[j + 1] <= lo: j += 1
        header_j.append(j + 1)
    bad = [(p + 1, c) for p, c in enumerate(rows_per_page) if c != 15 and p > 1]
    print(r, "entries", total, "words", n, "pages with != 15 rows (after p2):", bad[:10], "p1,p2 rows:", rows_per_page[:2])

    # maps with Hafs numbering
    col = r
    to_hafs = [-1] * total
    from_hafs = [-1] * 6236
    ref_to_entry = {}
    for i, (s, a, _, _) in enumerate(entries): ref_to_entry[(s, a)] = i
    for row in amap:
        s = int(row["surah"]); a = int(row["ayah"]); gh = hafs_index[(s, a)]
        ref = row[col]
        rs, ra = ref.split(":"); rs = int(rs)
        lo_a = int(ra.split("-")[0]); hi_a = int(ra.split("-")[-1])
        from_hafs[gh] = ref_to_entry[(rs, lo_a)]
        for aa in range(lo_a, hi_a + 1):            # a Hafs ayah that spans several ayat of the reading covers all of them
            e = ref_to_entry[(rs, aa)]
            if to_hafs[e] < 0: to_hafs[e] = gh
    assert all(x >= 0 for x in to_hafs), (r, "entries without hafs ayah", [i for i, x in enumerate(to_hafs) if x < 0][:5])
    assert all(x >= 0 for x in from_hafs)

    surah_rows = []
    for s in range(114):
        first = ref_to_entry[(s + 1, 0)] if (s == 0 and unnumbered) else ref_to_entry[(s + 1, 1)]
        surah_rows.append(f"S|{s + 1}|{first}|{surahs[s]['ayah_count']}|{'M' if surahs[s]['revelation'] == 'makki' else 'D'}")
    saj = sorted({word_to_entry[w] for w in sajda_words})

    out = os.path.join(OUT, "readings")
    open(os.path.join(out, f"{r}.txt"), "w", encoding="utf-8", newline="\n").write("\n".join(ayat) + "\n")
    open(os.path.join(out, f"{r}.pg"), "w", encoding="utf-8", newline="\n").write("\n".join(pages) + "\n")
    meta = [f"N|{total}", f"U|{1 if unnumbered else 0}"]
    if bas_row_text: meta.append("BAS|" + bas_row_text)
    meta += surah_rows
    meta.append("HS|" + ",".join(map(str, header_s)))
    meta.append("HJ|" + ",".join(map(str, header_j)))
    meta.append("D|" + ",".join(map(str, saj)))
    meta.append("TOH|" + ",".join(map(str, to_hafs)))
    meta.append("FROMH|" + ",".join(map(str, from_hafs)))
    open(os.path.join(out, f"{r}.meta"), "w", encoding="utf-8", newline="\n").write("\n".join(meta) + "\n")
    shutil.copyfile(os.path.join(SRC, "data/fonts", FONT[r]), os.path.join(out, "fonts", f"{r}.ttf"))


for r in READINGS: build(r)
print("done")
