#!/usr/bin/env python3
"""
Makes the text of a scanned Arabic book for Kitaab's "Read aloud".

  python ocr_book.py "D:\\books\\book.pdf"
  -> writes  D:\\books\\book.ocr.json   (put it in the book's Drive folder, same folder as the PDF)

It reads every page with Indra OCR, keeps the body text and the footnotes apart (so the voice skips the
footnotes), and saves how sure the OCR was about each page, so you know which pages to check.
Runs on the CPU, no GPU needed. Use ocr-book.bat so you never type Python commands.
"""
import argparse, json, sys, time
from pathlib import Path

SKIP = {"Page-Header", "Page-Footer", "Footnote"}   # never spoken as body text


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("pdf")
    ap.add_argument("--out", help="output file (default: next to the PDF, <name>.ocr.json)")
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--dpi", type=int, default=200)
    ap.add_argument("--max-pages", type=int, default=0, help="only the first N pages (for a quick test)")
    ap.add_argument("--auto", action="store_true",
                    help="use the PDF's own text layer when it has one (default: always OCR the page image)")
    ap.add_argument("--low", type=float, default=0.90, help="pages below this average confidence are listed")
    a = ap.parse_args()

    import indra_ocr

    pdf = Path(a.pdf)
    out = Path(a.out) if a.out else pdf.with_suffix("").with_name(pdf.stem + ".ocr.json")
    conv = indra_ocr.load(threads=a.threads, dpi=a.dpi, mode="auto" if a.auto else "ocr")

    pages, weak = [], []
    t0 = time.time()
    kwargs = {"max_pages": a.max_pages} if a.max_pages else {}
    n = 0
    for _, page in conv.convert(str(pdf), **kwargs):
        n += 1                                   # pages arrive in order, one result per page
        blocks = list(getattr(page, "blocks", []) or [])
        if blocks:
            body = "\n".join(b["text"] for b in blocks if b.get("label") not in SKIP and b.get("text"))
            notes = "\n".join(b["text"] for b in blocks if b.get("label") == "Footnote" and b.get("text"))
        else:
            body, notes = (page.text or ""), ""
        lines = list(getattr(page, "lines", []) or [])
        confs = [l.conf for l in lines]
        conf = round(sum(confs) / len(confs), 3) if confs else None
        pages.append({"n": n, "body": body, "notes": notes, "conf": conf})
        if conf is not None and conf < a.low:
            weak.append((n, conf))
        if n % 10 == 0:
            print(f"  {n} pages, {time.time() - t0:.0f} s", flush=True)

    out.write_text(json.dumps({"version": 1, "engine": "indra-ocr", "pages": pages}, ensure_ascii=False),
                   encoding="utf-8")
    empty = [p["n"] for p in pages if not p["body"].strip()]
    print(f"\nDone: {len(pages)} pages in {time.time() - t0:.0f} s  ->  {out}")
    if empty:
        print(f"Pages with no text (pictures, blank pages): {', '.join(map(str, empty[:40]))}"
              + (" …" if len(empty) > 40 else ""))
    if weak:
        print(f"Pages the OCR was unsure about (below {a.low}): "
              + ", ".join(f"{p} ({c})" for p, c in weak[:40]) + (" …" if len(weak) > 40 else ""))
    print("Next: upload the .ocr.json into the same Drive folder as the PDF, then open the book and use Read aloud.")


if __name__ == "__main__":
    try:
        main()
    except ModuleNotFoundError as e:
        sys.exit(f"Missing package: {e.name}. Run setup-ocr.bat first.")
