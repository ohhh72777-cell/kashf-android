"""Audits a merged AndroidManifest from `aapt2 dump xmltree --file AndroidManifest.xml <apk>` (stdin).
Prints markdown rows and exits 1 when a release requirement is broken."""
import re, sys
lines = sys.stdin.read().splitlines()
def attr(line, name):
    m = re.search(r':%s\(0x[0-9a-f]+\)=(?:"([^"]*)"|(\S+))' % name, line)
    return (m.group(1) if m.group(1) is not None else m.group(2)) if m else None
app = {}; comps = []; cur = None; depth_app = None
for ln in lines:
    stripped = ln.lstrip(); ind = len(ln) - len(stripped)
    m = re.match(r'E: (\w[\w-]*)', stripped)
    if m:
        tag = m.group(1)
        if tag in ("activity", "activity-alias", "service", "receiver", "provider"): cur = {"tag": tag, "ind": ind, "name": None, "exported": None, "permission": None, "filters": False}; comps.append(cur)
        elif tag == "intent-filter" and cur: cur["filters"] = True
        elif tag == "application": depth_app = ind; cur = None
        continue
    if stripped.startswith("A: "):
        if cur and ind > cur["ind"] and cur["name"] is None and attr(stripped, "name"): cur["name"] = attr(stripped, "name")
        elif cur and attr(stripped, "exported") is not None and ind == cur["ind"] + 2: cur["exported"] = attr(stripped, "exported")
        elif cur and attr(stripped, "permission") is not None and ind == cur["ind"] + 2: cur["permission"] = attr(stripped, "permission")
        elif depth_app is not None and ind == depth_app + 2:
            for k in ("allowBackup", "debuggable", "usesCleartextTraffic", "fullBackupContent", "dataExtractionRules"):
                v = attr(stripped, k)
                if v is not None: app[k] = v
fails = 0
def row(name, ok, detail):
    global fails
    if not ok: fails += 1
    print(f"| {name} | {'✅' if ok else '❌'} | {detail} |")
row("قابلية التصحيح", app.get("debuggable", "false") == "false", f"debuggable={app.get('debuggable', 'غير محدد (false)')}")
row("نسخ adb الاحتياطي", app.get("allowBackup") == "false", f"allowBackup={app.get('allowBackup', 'غير محدد (true!)')}")
exported = [c for c in comps if c["exported"] == "true" or (c["exported"] is None and c["filters"])]
unexpected = [c for c in exported if c["name"] not in ("com.alborai.classroom.MainActivity",) and not c["permission"]]
row("المكونات المكشوفة", not unexpected,
    "؛ ".join(f"{c['tag']} {c['name']}" + (f" (محمي بصلاحية {c['permission']})" if c["permission"] else "") for c in exported) or "لا شيء")
sys.exit(1 if fails else 0)
