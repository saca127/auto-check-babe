@echo off
chcp 65001 > nul
title Baby Monitor - Automated Test Runner
color 0E

echo ======================================================================
echo                  BABY MONITOR - AUTOMATED TEST SUITE                  
echo ======================================================================
echo.

cd /d "%~dp0server"

echo Compiling and running tests...
echo.

npm test

echo.
echo ======================================================================
echo                          TESTS FINISHED                               
echo ======================================================================
pause
