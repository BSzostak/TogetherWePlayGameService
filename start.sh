#!/bin/sh
cd "$(dirname "$0")"
JAR=domowka.jar
[ -f "$JAR" ] || JAR=target/domowka.jar
exec java -jar "$JAR"
