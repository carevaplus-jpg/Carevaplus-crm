#!/bin/sh
# Builds the studio and runs it with Mesa's software OpenGL ES.
cd "$(dirname "$0")" && gradle -q installDist 2>&1 | grep -v JAVA_TOOL
export EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1; unset JAVA_TOOL_OPTIONS
exec build/install/jarvis-studio/bin/jarvis-studio "$@"
