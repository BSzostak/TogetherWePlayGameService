@echo off
chcp 65001 >nul
cd /d "%~dp0"
set JAR=domowka.jar
if not exist %JAR% set JAR=target\domowka.jar
java -Dstdout.encoding=UTF-8 -jar %JAR%
pause
