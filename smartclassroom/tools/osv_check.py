"""Checks the release runtime dependencies against the OSV vulnerability database.
Usage: ./gradlew -q :app:dependencies --configuration releaseRuntimeClasspath | python3 tools/osv_check.py report/deps.md"""
import json, re, sys, urllib.request
text = sys.stdin.read()
deps = set()
for m in re.finditer(r'([A-Za-z0-9_.-]+):([A-Za-z0-9_.-]+):([0-9][A-Za-z0-9_.-]*)(?: -> ([0-9][A-Za-z0-9_.-]*))?', text):
    g, a, v, r = m.groups(); deps.add((g, a, r or v))
deps = sorted(deps)
q = [{"package": {"ecosystem": "Maven", "name": f"{g}:{a}"}, "version": v} for g, a, v in deps]
out = ["## فحص الثغرات المعروفة في المكتبات (OSV)", ""]
try:
    res = json.load(urllib.request.urlopen(urllib.request.Request("https://api.osv.dev/v1/querybatch",
          data=json.dumps({"queries": q}).encode(), headers={"Content-Type": "application/json"}), timeout=60))
    hits = [(deps[i], [x["id"] for x in r.get("vulns", [])]) for i, r in enumerate(res["results"]) if r.get("vulns")]
    out.append(f"فُحصت {len(deps)} مكتبة؛ مكتبات لها ثغرات معروفة: **{len(hits)}**")
    for (g, a, v), ids in hits: out.append(f"- `{g}:{a}:{v}` — {', '.join(ids)}")
except Exception as e:
    out.append(f"تعذر الوصول إلى OSV: {e}")
open(sys.argv[1], "w").write("\n".join(out) + "\n")
print("\n".join(out))
