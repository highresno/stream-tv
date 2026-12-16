"""Writes build.json for the in-app updater: built commit, APK checksum and recent commits."""
import hashlib, json, os, subprocess, sys

apk, channel, out = sys.argv[1], sys.argv[2], sys.argv[3]
log = subprocess.run(
    ["git", "log", "-40", "--no-merges", "--format=%H%x1f%ct%x1f%s"],
    check=True, capture_output=True, text=True,
).stdout.splitlines()
changes = [dict(zip(("sha", "time", "message"), line.split("\x1f", 2))) for line in log if line]
for c in changes:
    c["time"] = int(c["time"])
head = subprocess.run(["git", "log", "-1", "--format=%H%x1f%ct"], check=True, capture_output=True, text=True).stdout.strip().split("\x1f")
data = open(apk, "rb").read()
info = {
    "channel": channel,
    "sha": head[0],
    "time": int(head[1]),
    "run": int(os.environ.get("GITHUB_RUN_NUMBER", "0")),
    "apk": os.path.basename(apk),
    "size": len(data),
    "sha256": hashlib.sha256(data).hexdigest(),
    "changes": changes,
}
with open(out, "w") as f:
    json.dump(info, f, indent=1)
