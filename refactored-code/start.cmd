@echo off
rem Start the whole FinFlow system (infrastructure, nine services and the web app) with Docker only.
rem Nothing else needs to be installed: secrets, builds and runtimes all happen in containers.
rem Usage: start.cmd            stop: docker compose --profile apps down   (add -v to wipe data)
setlocal
cd /d "%~dp0"

docker info >nul 2>&1
if errorlevel 1 (
  echo Docker is not running. Start Docker Desktop and try again.
  exit /b 1
)

if not exist .env (
  echo Creating .env with random local secrets
  docker run --rm -v "%cd%:/w" -w /w bash:5.2 bash scripts/init-env.sh
  if errorlevel 1 exit /b 1
)

echo Building and starting FinFlow (the first run downloads and compiles everything; allow 10-20 minutes)
docker compose --profile apps up -d --build
if errorlevel 1 exit /b 1

echo Waiting for the web app...
for /l %%i in (1,1,120) do (
  for /f %%s in ('docker inspect -f "{{.State.Health.Status}}" web-app 2^>nul') do (
    if "%%s"=="healthy" goto ready
  )
  timeout /t 5 /nobreak >nul
)
echo The web app did not become healthy in 10 minutes. Check: docker compose --profile apps ps
exit /b 1

:ready
echo.
echo FinFlow is running:  http://localhost:8080
echo Staff sign-in:       BOOTSTRAP_EMPLOYEE_EMAIL / BOOTSTRAP_EMPLOYEE_PASSWORD in .env
echo Emails (Mailpit):    http://localhost:8025
echo Stop:                docker compose --profile apps down
start "" http://localhost:8080
exit /b 0
