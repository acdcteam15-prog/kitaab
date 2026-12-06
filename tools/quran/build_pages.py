#!/usr/bin/env python3
"""
Builds app/src/main/assets/quran/pages.txt: the line-by-line layout of the printed Madani mushaf
(604 pages, 15 lines each), so the reader can show a whole page on one screen.

Layout data: the quran-qcf4 npm package (MIT licence for its pages/ JSON, author Mohamad Hajj Rabee),
unpacked in <qcf_dir>/pages/NNN.json. Only the layout (which words sit on which line) is used;
the text shown is always our own verified Tanzil text from quran.txt.

Usage: build_pages.py <qcf_package_dir> <assets_quran_dir>

Output, one line per mushaf page, rows separated by '|':
  H<surah>                 surah banner
  B                        basmala line
  T<item>,<item>,...       a line of text; items:  g.a.b  = words a..b (0-based) of ayah g
                                                   g.e    = the end-of-ayah ring of ayah g
                                                   Q      = rub' al-hizb marker
"""
import json, sys, os

qcf, assets = sys.argv[1], sys.argv[2]
ayat = [l.rstrip('\n') for l in open(os.path.join(assets, 'quran.txt'), encoding='utf-8')
        if l.strip() and not l.startswith('#')]
assert len(ayat) == 6236
meta = [l.split('|') for l in open(os.path.join(assets, 'meta.txt'), encoding='utf-8').read().split('\n') if l.startswith('S|')]
start, tot = {}, 0
for m in meta:
    start[int(m[1])] = tot; tot += int(m[4])
assert tot == 6236
nwords = [len(a.split(' ')) for a in ayat]

out = []
first_g = []
seen = [0] * 6236            # words consumed per ayah (must end equal to nwords)
for p in range(1, 605):
    d = json.load(open(os.path.join(qcf, 'pages', '%03d.json' % p), encoding='utf-8'))
    rows = []
    pg_first = None
    for ln in sorted(d['lines'], key=lambda l: l['line']):
        ws = ln['words']
        t = ws[0]['type'] if ws else 'word'
        if t == 'surah_header':
            rows.append('H%d' % ws[0]['sura']); continue
        if t == 'bismillah':
            rows.append('B'); continue
        items = []
        for w in ws:
            if w['type'] == 'quarter':
                items.append('Q'); continue
            s, a = map(int, w['verse_key'].split(':'))
            g = start[s] + a - 1
            if pg_first is None: pg_first = g
            if w['type'] == 'end':
                assert seen[g] == nwords[g], (p, g, seen[g], nwords[g])
                items.append('%d.e' % g); continue
            if w['text'].startswith('#'):        # sajda sign, part of the font, not of our text
                continue
            i = seen[g]; seen[g] += 1
            if items and items[-1].startswith('%d.' % g) and not items[-1].endswith('.e'):
                x = items[-1].split('.'); assert int(x[2]) == i - 1
                items[-1] = '%d.%s.%d' % (g, x[1], i)
            else:
                items.append('%d.%d.%d' % (g, i, i))
        rows.append('T' + ','.join(items))
    out.append('|'.join(rows)); first_g.append(pg_first)

assert all(seen[g] == nwords[g] for g in range(6236)), 'word mismatch'
# page starts must equal the page table in meta.txt
pm = [l for l in open(os.path.join(assets, 'meta.txt'), encoding='utf-8').read().split('\n') if l.startswith('P|')]
if pm:
    ps = [int(x) for x in pm[0].split('|')[1].split(',')]
    bad = [(i + 1, ps[i], first_g[i]) for i in range(604) if ps[i] != first_g[i]]
    print('page start differences vs meta.txt:', bad[:10], len(bad))
open(os.path.join(assets, 'pages.txt'), 'w', encoding='utf-8').write('\n'.join(out) + '\n')
print('ok', len(out), 'pages')
