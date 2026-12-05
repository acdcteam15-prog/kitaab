#!/usr/bin/env python3
"""
Rebuilds app/src/main/assets/quran/* (only needed if you ever want to regenerate them).
Sources used for the shipped files:
  - Tanzil Quran Text, Uthmani 1.1 (tanzil.net, CC BY 3.0, verbatim; the basmala that this export prefixes
    to verse 1 of surahs 2-114 except 9 is removed and shown as a header). Checked letter-for-letter against
    the King Fahd Complex Hafs text: 6236/6236 ayat identical.
  - Search text: Tanzil "simple" spelling, diacritics removed (normalize() must match ArabicText.normalize).
  - التفسير الميسر (King Fahd Complex) per ayah; surah intros (المختصر في التفسير) split out of verse 1.
  - Structure (juz, rub', pages, sajdas): fawazahmed0/quran-api info.json.
"""
info=json.load(open('info.json'))
counts=[len(c['verses']) for c in info['chapters']]
starts=[sum(counts[:i]) for i in range(114)]
g=lambda s,a: starts[s-1]+a-1
raw=open('c_content-tanzil/tanzil-uthmani-1.1.txt',encoding='utf-8').read().split('\n')
hdr=[l for l in raw if l.startswith('#')]
V=[l for l in raw if l.strip() and not l.startswith('#')]
def strip_b(X):
    B=X[0].split(' ')
    for s in range(2,115):
        if s==9: continue
        i=g(s,1); w=X[i].split(' ')
        assert w[1:4]==B[1:4] and w[0].replace('ّ','')==B[0].replace('ّ',''),(s,X[i][:40])
        X[i]=' '.join(w[4:])
strip_b(V)
open('out/quran.txt','w',encoding='utf-8').write('\n'.join(hdr)+'\n#  (Basmala of surahs 2-114 except 9 is shown as a header, not inside verse 1.)\n'+'\n'.join(V)+'\n')
S=[x['text'] for x in json.load(open('simple.json'))['quran']]
strip_b(S)
def norm(t):
    out=[]
    for c in t:
        o=ord(c)
        if 0x610<=o<=0x61A or 0x64B<=o<=0x65F or o==0x670 or 0x6D6<=o<=0x6ED or o==0x640: continue
        out.append({'أ':'ا','إ':'ا','آ':'ا','ٱ':'ا','ى':'ي','ؤ':'و','ئ':'ي','ة':'ه'}.get(c,c))
    return re.sub(r'\s+',' ',''.join(out)).strip()
N=[norm(x) for x in S]
open('out/search.txt','w',encoding='utf-8').write('\n'.join(N)+'\n')
print(N[g(2,3)])
T=[];I=[]
base='taf/tafsir/ar-tafsir-muyassar'
for s in range(1,115):
    for a in range(1,counts[s-1]+1):
        d=json.load(open(f'{base}/{s}/{a}.json',encoding='utf-8'))
        t=d['text'] if isinstance(d,dict) else d[0]['text']
        if 'تسمية السورة' in t:
            if '[التفسير]' in t: intro,t=t.split('[التفسير]',1)
            else:
                parts=t.rstrip().split('\n\n'); intro='\n\n'.join(parts[:-1]); t=parts[-1]
            if a==1: I.append(re.sub(r'\n+',' \\n ',intro.strip()))
        assert 'تسمية السورة' not in t,(s,a)
        t=re.sub(r'\s*\n\s*',' ',t).strip(); assert t,(s,a); T.append(t)
open('out/muyassar.txt','w',encoding='utf-8').write('# التفسير الميسر - مجمع الملك فهد لطباعة المصحف الشريف\n'+'\n'.join(T)+'\n')
open('out/intro.txt','w',encoding='utf-8').write('# المختصر في التفسير: تسمية السورة ومقاصدها\n'+'\n'.join(I)+'\n')
print(len(T),len(I)); print(I[0][:120]); print(T[g(1,1)][:100]); print(T[g(2,255)][:80])
L=[]
for i,c in enumerate(info['chapters']):
    n=re.sub(r'^سوره\s+','',norm(c['arabicname']))
    L.append(f"S|{i+1}|{n}|{'M' if c['revelation']=='Mecca' else 'D'}|{counts[i]}")
def refs(k): return ','.join(str(g(r['start']['chapter'],r['start']['verse'])) for r in info[k]['references'])
L.append('J|'+refs('juzs')); L.append('Q|'+refs('maqras')); L.append('P|'+refs('pages'))
L.append('D|'+','.join(str(g(r['chapter'],r['verse'])) for r in info['sajdas']['references']))
open('out/meta.txt','w',encoding='utf-8').write('\n'.join(L)+'\n')
print(L[0],L[1],L[8],L[113]); print([len(x.split(',')) for x in L[114:]])
print(' '.join(l.split('|')[2] for l in L[:114]))
