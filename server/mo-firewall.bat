@echo off
rem Bam dup file nay de mo cong tuong lua cho dien thoai ket noi vao may chu (chi can 1 lan).
rem File se hien hop thoai xin quyen Administrator, bam Yes.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0mo-firewall.ps1"
