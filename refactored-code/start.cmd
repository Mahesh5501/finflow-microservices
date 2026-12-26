@echo off
rem Start the full stack, or infrastructure plus one app. Use --stop to stop the stack.
setlocal
cd /d "%~dp0"

docker info >nul 2>&1
if errorlevel 1 (
  echo Docker is not running. Start Docker Desktop and try again.
  exit /b 1
)

set "SERVICE=%~1"
if /i "%SERVICE%"=="--stop" goto stop
if not "%~2"=="" (
  echo Usage: start.cmd [service-name^|--stop]
  exit /b 1
)
if not "%SERVICE%"=="" (
  set "VALID="
  for %%s in (api-gateway identity-service wallet-service banking-service credit-service commerce-service notification-service chat-service streaming-service web-app) do (
    if "%SERVICE%"=="%%s" set "VALID=1"
  )
  if not defined VALID (
    echo Usage: start.cmd [service-name^|--stop]
    exit /b 1
  )
)

echo Ensuring local .env settings exist
docker run --rm -v "%cd%:/w" -w /w bash:5.2 bash init-env.sh
if errorlevel 1 exit /b 1

echo Starting shared infrastructure...
docker compose --env-file .env -p finflow -f infrastructure\docker-compose.yml up -d --wait --wait-timeout 180
if errorlevel 1 exit /b 1

if "%SERVICE%"=="" (
  for %%s in (identity-service wallet-service banking-service credit-service commerce-service notification-service chat-service streaming-service api-gateway web-app) do (
    call :start-service %%s
    if errorlevel 1 exit /b 1
  )
) else (
  call :start-service %SERVICE%
  if errorlevel 1 exit /b 1
)

echo.
if "%SERVICE%"=="" (
  echo FinFlow is running:  http://localhost:8080
  echo Staff sign-in:       BOOTSTRAP_EMPLOYEE_EMAIL / BOOTSTRAP_EMPLOYEE_PASSWORD in .env
  echo Emails (Mailpit):    http://localhost:8025
  start "" http://localhost:8080
) else (
  echo %SERVICE% is running. Start any required peer with: start.cmd ^<service-name^>
)
exit /b 0

:start-service
echo Starting %~1...
docker compose --env-file .env -p finflow -f %~1\docker-compose.yml up -d --build --wait --wait-timeout 180
exit /b %ERRORLEVEL%

:stop
if not "%~2"=="" (
  echo Usage: start.cmd [service-name^|--stop]
  exit /b 1
)
for /f "delims=" %%c in ('docker ps -q --filter "label=com.docker.compose.project=finflow"') do (
  docker stop %%c >nul
  if errorlevel 1 exit /b 1
)
echo Stopped running FinFlow containers. Data volumes were preserved.
exit /b 0
