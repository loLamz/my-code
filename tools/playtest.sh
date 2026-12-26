#!/usr/bin/env bash
# Starts a server and two clients on a virtual screen and lets PlaytestServer run a whole round.
set -u
sudo apt-get update -qq && sudo apt-get install -y -qq xvfb libgl1-mesa-dri mesa-utils libopenal1 >/dev/null
mkdir -p run/server run/A run/B/config
echo eula=true > run/server/eula.txt
printf 'online-mode=false\nlevel-seed=gilla\nspawn-protection=0\nview-distance=8\nsimulation-distance=6\ndifficulty=normal\nspawn-monsters=false\nmax-tick-time=-1\nsync-chunk-writes=false\n' > run/server/server.properties
for c in A B; do printf 'renderDistance:6\nmaxFps:30\nonboardAccessibility:false\nskipMultiplayerWarning:true\njoinedFirstServer:true\ntutorialStep:none\npauseOnLostFocus:false\nguiScale:2\nnarrator:0\nsoundCategory_master:0.0\ngraphicsMode:0\n' > run/$c/options.txt; done
VIVE='{"stereoProviderPluginID":"NULLVR","vrEnabled":"true","seated":"false","renderScaleFactor":"0.5"}'
echo "$VIVE" > run/B/config/vivecraft-client-config.json; echo "$VIVE" > run/B/optionsviveprofiles.txt
gradle remapJar remapPlaytestJar downloadAssets || exit 1
export CI=true LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe ALSOFT_DRIVERS=null
run() { # log task
  timeout 900 gradle --no-daemon --project-cache-dir ".gradle-$1" "$2" > "$1.log" 2>&1 &
  echo $! > "$1.pid"
}
alive() { kill -0 "$(cat "$1.pid")" 2>/dev/null; }
run server playtestServer
for i in $(seq 90); do grep -q 'Done (' server.log && break; alive server || break; sleep 2; done
run a playtestA; sleep 30; run b playtestB
for i in $(seq 260); do grep -q 'CI DONE' server.log && break; alive server && alive a && alive b || break; sleep 3; done
sleep 10
echo "=== results"; grep -hE "CI (PASS|FAIL|DONE|SRV)" server.log
echo "=== vr trace"; grep -hE "CI VR" a.log b.log | tail -90
for f in server a b; do echo "=== $f problems"; grep -nE "ERROR|Exception|Caused by|Mixin apply|\bat dev\.misha|FATAL|What went wrong" "$f.log" | grep -v "supporters txt\|NumberFormat\|IndexOutOfBounds\|flite\|icrophone\|Failed to retrieve profile\|yggdrasil\|Realms\|authlib" | head -30; echo "=== $f tail"; tail -6 "$f.log"; done
grep -q "CI DONE failures=0" server.log && R=0 || R=1
pkill -f KnotClient; pkill -f ServerLauncher; exit $R
