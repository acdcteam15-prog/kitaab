# Book text for "Read aloud"

1. Double-click `setup-ocr.bat` once (it makes a private Python environment; answer **N** to Qari unless you want to compare).
2. Drag a book PDF onto `ocr-book.bat`. It writes `<book>.ocr.json` next to the PDF and lists the pages the OCR was unsure about.
3. Upload that `.ocr.json` to the **same Drive folder as the PDF** (the folder named after you inside `books`).
4. In Kitaab open the book → menu → **Read aloud** → **Get from Drive**.

`run-compare.bat` + `compare_ocr.py` compare Indra with Qari on a few pages of your own books.
The voice is the phone's Arabic text-to-speech; add an Arabic voice in Android Settings → Text-to-speech if the app asks.
