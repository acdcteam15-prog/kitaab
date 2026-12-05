@echo off
rem Usage: ocr-book.bat "D:\books\book.pdf"        (add --max-pages 5 for a quick test)
rem Or just drag the PDF file onto this .bat file.
cd /d "%~dp0"
if "%~1"=="" (echo Drag a PDF onto this file, or: ocr-book.bat "book.pdf" & pause & exit /b 1)
set "PDF=%~1"
shift
set "ARGS="
:loop
if "%~1"=="" goto go
set "ARGS=%ARGS% %~1"
shift
goto loop
:go
if not exist ".venv\Scripts\python.exe" (echo Run setup-ocr.bat first. & pause & exit /b 1)
".venv\Scripts\python.exe" ocr_book.py "%PDF%" %ARGS%
pause
