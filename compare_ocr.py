#!/usr/bin/env python3
"""
Kitaab OCR comparison: Indra OCR 1.x vs Qari-OCR on pages of YOUR Arabic books.

  pip install indra-ocr pymupdf rapidfuzz
  pip install torch transformers accelerate pillow        # only for Qari (optional)

  python compare_ocr.py book.pdf --pages 12,40,88,120,200
  python compare_ocr.py book.pdf --pages 12-20 --no-qari   # Indra only, fast
  python compare_ocr.py book.pdf --pages 12,40 --ground-truth gt.txt   # optional: your own typed text of ONE page

Output folder (default: ocr_report/): report.html (open it), page images, and one .txt per engine and page.
"""
import argparse, html, io, re, sys, time, unicodedata
from pathlib import Path

def parse_pages(spec):
    out = []
    for part in spec.split(","):
        part = part.strip()
        if "-" in part:
            a, b = part.split("-"); out += list(range(int(a), int(b) + 1))
        elif part:
            out.append(int(part))
    return sorted(set(out))

TASHKEEL = re.compile("[ؐ-ًؚ-ٰٟۖ-ۭـ]")

def norm(s):
    """Fair comparison: no diacritics/tatweel, unify alef/yeh/teh-marbuta forms, drop all spaces and punctuation."""
    s = unicodedata.normalize("NFKC", s)
    s = TASHKEEL.sub("", s)
    s = re.sub("[آأإٱ]", "ا", s)
    s = s.replace("ى", "ي").replace("ی", "ي").replace("ک", "ك")
    s = re.sub(r"[^\w]", "", s)
    return s.translate(str.maketrans("٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹", "01234567890123456789"))

def cer(a, b):
    """Character error rate of a against reference b (0 = identical)."""
    from rapidfuzz.distance import Levenshtein
    a, b = norm(a), norm(b)
    if not b: return 1.0 if a else 0.0
    return Levenshtein.distance(a, b) / len(b)

def render(doc, page_no, dpi):
    try:
        import pymupdf as fitz
    except ImportError:
        import fitz
    pix = doc[page_no - 1].get_pixmap(dpi=dpi, colorspace=fitz.csGRAY)
    return pix

def run_indra(conv, pix_gray_np):
    t = time.time()
    page = conv.ocr(pix_gray_np)
    ms = (time.time() - t) * 1000
    lines = getattr(page, "lines", [])
    confs = [l.conf for l in lines] if lines else []
    blocks = getattr(page, "blocks", [])
    foot = [b for b in blocks if b.get("label") in ("Footnote", "Page-Footer", "Page-Header")]
    body = [b for b in blocks if b.get("label") not in ("Footnote", "Page-Footer", "Page-Header")]
    body_text = "\n".join(b["text"] for b in body) if blocks else page.text
    return dict(text=page.text, body=body_text, ms=ms,
                conf=(sum(confs) / len(confs) if confs else None),
                low=sum(1 for c in confs if c < 0.8), nlines=len(lines),
                notes=f"{len(foot)} footnote/header/footer blocks")

class Qari:
    MODEL = "NAMAA-Space/Qari-OCR-0.2.2.1-VL-2B-Instruct"   # check the Hugging Face collection for a newer one
    PROMPT = "Below is the image of one page of a document. Just return the plain text representation of this page as if you were reading it naturally. Do not hallucinate."
    def __init__(self):
        import torch
        from transformers import Qwen2VLForConditionalGeneration, AutoProcessor
        self.torch = torch
        dev = "cuda" if torch.cuda.is_available() else "cpu"
        self.dev = dev
        self.model = Qwen2VLForConditionalGeneration.from_pretrained(
            self.MODEL, torch_dtype=torch.float16 if dev == "cuda" else torch.float32).to(dev).eval()
        self.proc = AutoProcessor.from_pretrained(self.MODEL)
    def __call__(self, pil_img, max_side=1400):
        t = time.time()
        w, h = pil_img.size; s = min(1.0, max_side / max(w, h))
        if s < 1: pil_img = pil_img.resize((int(w * s), int(h * s)))
        msgs = [{"role": "user", "content": [{"type": "image"}, {"type": "text", "text": self.PROMPT}]}]
        text = self.proc.apply_chat_template(msgs, tokenize=False, add_generation_prompt=True)
        inp = self.proc(text=[text], images=[pil_img.convert("RGB")], return_tensors="pt").to(self.dev)
        with self.torch.no_grad():
            out = self.model.generate(**inp, max_new_tokens=1500, do_sample=False)
        out = out[:, inp.input_ids.shape[1]:]
        res = self.proc.batch_decode(out, skip_special_tokens=True)[0].strip()
        return dict(text=res, ms=(time.time() - t) * 1000)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("pdf"); ap.add_argument("--pages", required=True, nargs="+", help="1-based, e.g. 12,40,88 or 10-20 (spaces also fine)")
    ap.add_argument("--dpi", type=int, default=200); ap.add_argument("--out", default="ocr_report")
    ap.add_argument("--no-qari", action="store_true"); ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--ground-truth", help="UTF-8 text file with the correct text of the FIRST listed page (optional)")
    a = ap.parse_args()

    try:
        import pymupdf as fitz
    except ImportError:
        import fitz
    import numpy as np
    from PIL import Image
    import indra_ocr
    out = Path(a.out); out.mkdir(parents=True, exist_ok=True)
    doc = fitz.open(a.pdf)
    conv = indra_ocr.load(threads=a.threads)
    qari = None
    if not a.no_qari:
        try: qari = Qari()
        except Exception as e: print("Qari unavailable, continuing with Indra only:", e, file=sys.stderr)
    gt = Path(a.ground_truth).read_text(encoding="utf-8") if a.ground_truth else None

    rows = []; pages = parse_pages(",".join(a.pages))
    for n, p in enumerate(pages):
        if not 1 <= p <= len(doc): print("skip page", p); continue
        pix = render(doc, p, a.dpi)
        gray = np.frombuffer(pix.samples, dtype=np.uint8).reshape(pix.height, pix.width)
        img_path = out / f"p{p:04d}.jpg"
        Image.fromarray(gray).save(img_path, quality=80)
        print(f"page {p} …", flush=True)
        ind = run_indra(conv, gray)
        (out / f"p{p:04d}_indra.txt").write_text(ind["text"], encoding="utf-8")
        qa = None
        if qari:
            qa = qari(Image.fromarray(gray))
            (out / f"p{p:04d}_qari.txt").write_text(qa["text"], encoding="utf-8")
        row = dict(p=p, img=img_path.name, ind=ind, qa=qa)
        if qa: row["diff"] = cer(ind["text"], qa["text"])
        if gt is not None and n == 0:
            row["gt_ind"] = cer(ind["text"], gt)
            if qa: row["gt_qa"] = cer(qa["text"], gt)
        rows.append(row)

    def f(x, d=1): return "–" if x is None else f"{x:.{d}f}"
    head = "<tr><th>Page</th><th>Indra ms</th><th>Indra avg conf</th><th>low-conf lines</th>" + \
           ("<th>Qari s</th><th>Indra vs Qari difference</th>" if qari else "") + "<th>Notes</th></tr>"
    trs, cards = [], []
    for r in rows:
        i, q = r["ind"], r["qa"]
        trs.append(f"<tr><td>{r['p']}</td><td>{f(i['ms'],0)}</td><td>{f(i['conf'],2)}</td><td>{i['low']}/{i['nlines']}</td>" +
                   (f"<td>{f(q['ms']/1000)}</td><td>{f(r['diff']*100)}%</td>" if q else "") + f"<td>{html.escape(i['notes'])}</td></tr>")
        gtline = ""
        if "gt_ind" in r: gtline = f"<p><b>Against your typed text:</b> Indra {r['gt_ind']*100:.1f}% error" + (f", Qari {r['gt_qa']*100:.1f}% error" if "gt_qa" in r else "") + "</p>"
        cols = f"<div><h4>Indra</h4><pre dir='rtl'>{html.escape(i['text'])}</pre></div>"
        if q: cols += f"<div><h4>Qari</h4><pre dir='rtl'>{html.escape(q['text'])}</pre></div>"
        cards.append(f"<section><h3>Page {r['p']}</h3>{gtline}<div class='g'><div><img src='{r['img']}'></div>{cols}</div></section>")
    (out / "report.html").write_text(f"""<!doctype html><meta charset=utf-8><title>OCR comparison</title>
<style>body{{font-family:sans-serif;margin:20px}}table{{border-collapse:collapse}}td,th{{border:1px solid #ccc;padding:4px 10px}}
.g{{display:grid;grid-template-columns:repeat({3 if qari else 2},1fr);gap:12px}}img{{width:100%}}pre{{white-space:pre-wrap;font-size:16px;line-height:1.9}}</style>
<h2>Indra vs Qari — {html.escape(Path(a.pdf).name)}</h2>
<p>"Difference" ignores diacritics, spaces and punctuation. Lower is closer. It is NOT accuracy: if both engines are wrong the same way it shows 0%. Read the texts next to the page.</p>
<table>{head}{''.join(trs)}</table>{''.join(cards)}""", encoding="utf-8")
    print("\nDone →", out / "report.html")

if __name__ == "__main__":
    main()
