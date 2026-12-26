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
G="gradle --no-daemon -PplaytestMods"
$G compilePlaytestJava configureLaunch || exit 1
export LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe ALSOFT_DRIVERS=null
run() { # name task
  xvfb-run -a -s "-screen 0 1280x720x24" timeout 1500 $G "$2" > "$1.log" 2>&1 &
}
run server runPlaytestServer
for i in $(seq 120); do grep -q 'Done (' server.log && break; sleep 2; done
run a runPlaytestA; sleep 25; run b runPlaytestB
for i in $(seq 400); do grep -q 'CI DONE' server.log && break; sleep 3; done
sleep 12
echo "=== results"; grep -hE "CI (PASS|FAIL|DONE)" server.log
echo "=== vr trace"; grep -h "CI VR" b.log | tail -60
for f in server a b; do echo "=== $f problems"; grep -nE "ERROR|Exception|Caused by|Mixin apply|\bat dev\.misha|FATAL|What went wrong" "$f.log" | grep -v "Failed to retrieve profile\|yggdrasil\|Realms\|authlib" | head -45; echo "=== $f tail"; tail -12 "$f.log"; done
grep -q "CI DONE failures=0" server.log
