adb install -r app/build/outputs/apk/debug/app-debug.apk
timeout 500 node essai.mjs > log.txt 2>&1
adb logcat -d | grep -E "AndroidRuntime.*(FATAL|ci.koro)| Koro |CONSOLE" | tail -12 >> log.txt
true
