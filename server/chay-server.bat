@echo off
rem Bam dup file nay de chay may chu NoteCraft.
chcp 65001 >nul
cd /d "%~dp0"

where node >nul 2>nul || (
  echo Chua cai Node.js. Tai ban LTS tai https://nodejs.org roi chay lai.
  pause
  exit /b 1
)

if not exist node_modules\express (
  echo Dang cai thu vien lan dau...
  call npm ci --no-fund --no-audit || (pause & exit /b 1)
)

if not exist .env (
  copy .env.example .env >nul
  echo Da tao file .env. Mo file .env, dien JWT_SECRET va GEMINI_API_KEY roi chay lai.
  echo Chua dien thi may chu chay che do thu ^(tra loi mau^).
  echo.
)

if not exist .tls\server.key (node scripts\lan-cert.js || (pause & exit /b 1))

rem Ap cac migration moi. Can PostgreSQL dang chay (lenh: docker compose up -d trong thu muc server).
call npm run db:migrate || (
  echo [!] Chua cap nhat duoc co so du lieu. Kiem tra PostgreSQL va DATABASE_URL trong .env.
  echo     Server van chay, nhung cac API ghi chu va dong bo se bao loi.
  echo.
)

call npm start
pause
