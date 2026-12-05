@echo off
rem One-time setup for the book OCR tools. Double-click it. No PATH, no typing pip.
cd /d "%~dp0"
set PYV=
for %%V in (3.12 3.13 3.11 3.14) do (
  if not defined PYV (
    py -%%V --version >nul 2>nul && set PYV=%%V
  )
)
if not defined PYV (
  echo Python launcher "py" not found. Install Python from python.org, then run this again.
  pause & exit /b 1
)
echo Using Python %PYV%
py -%PYV% -m venv .venv || (echo Could not create the environment & pause & exit /b 1)
".venv\Scripts\python.exe" -m pip install --upgrade pip
".venv\Scripts\python.exe" -m pip install indra-ocr pymupdf rapidfuzz pillow || (echo Install failed - send me this window & pause & exit /b 1)
echo.
set /p QARI=Also install Qari for comparing (big download, about 2-3 GB)? [y/N]:
if /i "%QARI%"=="y" ".venv\Scripts\python.exe" -m pip install torch transformers accelerate
echo.
echo Done. Drag a book PDF onto ocr-book.bat
pause
