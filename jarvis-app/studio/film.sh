#!/bin/sh
# film.sh <folder with voices> <out.mp4>: the film to choose from, one person at a time side by side, then joined.
cd "$(dirname "$0")"; export EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 LP_NUM_THREADS=1; unset JAVA_TOOL_OPTIONS
t=$(mktemp -d); for i in classic bright future; do build/install/jarvis-studio/bin/jarvis-studio choose "$1" "$t/$i.mp4" $i & echo "file $t/$i.mp4" >> "$t/l"; done; wait
ffmpeg -v error -y -f concat -safe 0 -i "$t/l" -c copy "$2"
