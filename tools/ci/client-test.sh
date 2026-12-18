#!/usr/bin/env bash
# Runs a client gametest Gradle task on a virtual display (used by CI).
#
#   tools/ci/client-test.sh <gradle task> <run dir> [gradle arguments...]
#
# Xvfb gets a 24-bit screen with GLX, so Mesa (llvmpipe) gives the game OpenGL like a real desktop;
# Vulkan on the CPU (lavapipe) stays available as the game's fallback. If the game is still running
# after HANG_AFTER_SECONDS (default 720: a healthy run takes seven to eight and a half minutes, the step is cut
# off at fifteen), a watchdog saves a thread dump and a screenshot of the display into <run dir>/diagnostics/ so
# a hang can be diagnosed from the artifacts.
set -uo pipefail

task="$1"
run_dir="$2"
hang_after="${HANG_AFTER_SECONDS:-720}"

watchdog() {
	sleep "$hang_after"
	local pid
	pid=$(pgrep -f 'launch.knot.KnotClient' | head -n 1)
	[ -z "$pid" ] && return 0
	echo "::warning::the game is still running after ${hang_after}s; saving a thread dump and a screenshot"
	mkdir -p "$run_dir/diagnostics"
	jstack "$pid" > "$run_dir/diagnostics/threads.txt" 2>&1 || true
	local display xauthority
	display=$(tr '\0' '\n' < "/proc/$pid/environ" | sed -n 's/^DISPLAY=//p')
	xauthority=$(tr '\0' '\n' < "/proc/$pid/environ" | sed -n 's/^XAUTHORITY=//p')
	if [ -n "$display" ] && command -v import > /dev/null; then
		XAUTHORITY="$xauthority" import -display "$display" -window root "$run_dir/diagnostics/screen.png" || true
	fi
	grep -A 40 '"Render thread"' "$run_dir/diagnostics/threads.txt" || true
}

watchdog &
watchdog_pid=$!

xvfb-run -a -s "-screen 0 1920x1080x24 +extension GLX +render -noreset" ./gradlew "$task" --stacktrace "${@:3}"
status=$?

kill "$watchdog_pid" 2> /dev/null
wait "$watchdog_pid" 2> /dev/null
exit "$status"
