# Recording the demo GIF (T26)

Target: 10–20 s, ≤ 5 MB, shows (1) an answer with the **On-device** badge, (2) switching to
**Cloud first** or turning on airplane mode with no model, (3) an answer with the **Cloud** badge.

```bash
# 1. Record (max 3 min; stop with Ctrl+C)
adb shell screenrecord --size 720x1600 --bit-rate 6000000 /sdcard/demo.mp4
adb pull /sdcard/demo.mp4

# 2. Convert to a small GIF (2-pass palette keeps it sharp)
ffmpeg -i demo.mp4 -vf "fps=12,scale=360:-1:flags=lanczos,palettegen" -y palette.png
ffmpeg -i demo.mp4 -i palette.png -lavfi "fps=12,scale=360:-1:flags=lanczos[x];[x][1:v]paletteuse" -y docs/demo.gif
```

Then in `README.md`, uncomment the `![Demo](docs/demo.gif)` line and delete the "coming soon" note.

Tips: turn on Do Not Disturb, set the clock to 9:41 with demo mode
(`adb shell settings put global sysui_demo_allowed 1`), use a short prompt with a visible answer.
