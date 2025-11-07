@echo off
REM Simple launcher for WebContainersFX
REM Runs the JavaFX application with Maven

echo ============================================
echo  WebContainersFX - Multi-Session Test
echo ============================================
echo.
echo Starting proxy and JavaFX application...
echo.

REM Run with Maven
call mvn javafx:run

echo.
echo Application closed.
pause
