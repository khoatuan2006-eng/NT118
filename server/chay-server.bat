@echo off
rem Bam dup file nay de chay may chu NoteCraft.
chcp 65001 >nul
cd /d "%~dp0"

where node >nul 2>nul || (
  echo Chua cai Node.js. Tai ban LTS tai https://nodejs.org roi chay lai.
  pause
  exit /b 1
)

if not exist node_modules\firebase-admin (
  echo Dang cai thu vien lan dau...
  call npm install --no-fund --no-audit || (pause & exit /b 1)
)

if not exist .env (
  copy .env.example .env >nul
  echo Da tao file .env. Mo file .env, dien GEMINI_API_KEY roi chay lai.
  echo Chua dien thi may chu chay che do thu ^(tra loi mau^).
  echo.
)

if not exist .tls\server.key (node scripts\lan-cert.js || (pause & exit /b 1))
call npm start
pause
