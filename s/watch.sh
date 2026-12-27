#!/usr/bin/env bash
# The computer's side: the test phone's memory, every five seconds.
while :; do echo "host $(date +%T) phone $(ps -eo rss,comm | awk '/qemu-system/{s+=$1}END{print int(s/1024)}') MB, free $(free -m | awk '/Mem:/{print $7}') MB"; sleep 5; done
