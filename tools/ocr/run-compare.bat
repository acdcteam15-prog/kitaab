@echo off
rem Usage: run-compare.bat "D:\books\book.pdf" 12,40,88,120   (add --no-qari at the end for Indra only)
cd /d "%~dp0"
if "%~2"=="" (echo Usage: run-compare.bat "book.pdf" 12,40,88 [--no-qari] & pause & exit /b 1)
set "PDF=%~1"
shift
set "ARGS="
:loop
if "%~1"=="" goto go
set "ARGS=%ARGS% %~1"
shift
goto loop
:go
".venv\Scripts\python.exe" compare_ocr.py "%PDF%" --pages %ARGS%
if exist ocr_report\report.html start "" ocr_report\report.html
pause
