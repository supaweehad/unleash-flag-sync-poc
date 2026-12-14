#!/usr/bin/env python3
"""Export Unleash feature flag state to JSON files, one file per flag.

Output: <OUTPUT_DIR>/<project>/<flag>.json (default unleash/flags), keys sorted, volatile fields
(ids, timestamps, last-seen, metrics) left out, so a diff shows only real
configuration changes. Each run rebuilds the folder from scratch, so archived
or deleted flags disappear from the repo too.

Environment variables:
  UNLEASH_URL        Base URL of the Unleash instance, e.g.
                     https://eu.app.unleash-hosted.com/abcd1234  (no /api)
  UNLEASH_API_TOKEN  Admin API token: personal access token or service
                     account token with read access to the projects.
  UNLEASH_PROJECTS   Optional comma-separated project ids. Default: all.
  OUTPUT_DIR         Optional. Default: unleash/flags
  BOOTSTRAP_DIR      Optional. Default: unleash/bootstrap

Standard library only, so it runs on any runner with Python 3.8+.
"""
import json
import os
import shutil
import sys
import urllib.error
import urllib.parse
import urllib.request

BASE = os.environ["UNLEASH_URL"].strip().rstrip("/")
if BASE.endswith("/api"):
    BASE = BASE[: -len("/api")]
TOKEN = os.environ["UNLEASH_API_TOKEN"].strip()
OUT = os.environ.get("OUTPUT_DIR", "unleash/flags")
PROJECTS = [p.strip() for p in os.environ.get("UNLEASH_PROJECTS", "").split(",") if p.strip()]


def get(path):
    req = urllib.request.Request(
        BASE + path,
        headers={
            "Authorization": TOKEN,
            "Accept": "application/json",
            "User-Agent": "unleash-flag-sync",
        },
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.load(resp)


def q(s):
    return urllib.parse.quote(s, safe="")


def list_projects():
    return sorted(p["id"] for p in get("/api/admin/projects").get("projects", []))


def list_flag_names(project):
    try:
        data = get(f"/api/admin/projects/{q(project)}/features")
    except urllib.error.HTTPError as err:
        if err.code not in (404, 405, 410):
            raise
        # Newer Unleash versions page flags through the search API instead.
        data = get(f"/api/admin/search/features?project=IS:{q(project)}&limit=1000")
    return sorted(f["name"] for f in data.get("features", []) if not f.get("archived"))


def pick(d, keys):
    return {k: d[k] for k in keys if k in d and d[k] not in (None, "", [], {})}


def constraint(c):
    out = pick(c, ["contextName", "operator", "values", "value"])
    if c.get("inverted"):
        out["inverted"] = True
    if c.get("caseInsensitive"):
        out["caseInsensitive"] = True
    return out


def variant(v):
    return pick(v, ["name", "weight", "weightType", "stickiness", "payload", "overrides"])


def strategy(s):
    out = pick(s, ["name", "title", "parameters"])
    out["disabled"] = bool(s.get("disabled"))
    if s.get("constraints"):
        out["constraints"] = [constraint(c) for c in s["constraints"]]
    if s.get("segments"):
        out["segments"] = sorted(s["segments"])
    if s.get("variants"):
        out["variants"] = [variant(v) for v in s["variants"]]
    return out


def environment(e):
    strategies = sorted(e.get("strategies") or [], key=lambda s: (s.get("sortOrder", 0), s.get("id", "")))
    out = {"enabled": bool(e.get("enabled")), "strategies": [strategy(s) for s in strategies]}
    if e.get("variants"):
        out["variants"] = [variant(v) for v in e["variants"]]
    return out


def flag(project, name):
    f = get(f"/api/admin/projects/{q(project)}/features/{q(name)}")
    out = pick(f, ["name", "project", "type", "description"])
    out["stale"] = bool(f.get("stale"))
    out["impressionData"] = bool(f.get("impressionData"))
    out["environments"] = {e["name"]: environment(e) for e in f.get("environments") or []}
    if f.get("variants"):
        out["variants"] = [variant(v) for v in f["variants"]]
    return out


# --- SDK bootstrap files -------------------------------------------------------
# unleash/bootstrap/<environment>.json is in the client API format (/api/client/features)
# that server-side SDKs read at startup, e.g. the Java SDK's ToggleBootstrapFileProvider.
BOOTSTRAP_DIR = os.environ.get("BOOTSTRAP_DIR", "unleash/bootstrap")


def client_feature(f, env_name):
    env = f["environments"].get(env_name)
    if env is None:
        return None
    strategies = []
    for s in env["strategies"]:
        if s.get("disabled"):
            continue  # the client API leaves disabled strategies out
        cs = {"name": s["name"], "parameters": s.get("parameters", {}), "constraints": s.get("constraints", [])}
        for key in ("segments", "variants"):
            if s.get(key):
                cs[key] = s[key]
        strategies.append(cs)
    return {
        "name": f["name"],
        "project": f["project"],
        "type": f.get("type", "release"),
        "description": f.get("description"),
        "enabled": env["enabled"],
        "stale": f["stale"],
        "impressionData": f["impressionData"],
        "strategies": strategies,
        "variants": env.get("variants", f.get("variants", [])),
        "dependencies": [],
    }


def write_bootstrap(flags):
    env_names = sorted({e for f in flags for e in f["environments"]})
    used = {sid for f in flags for e in f["environments"].values() for s in e["strategies"] for sid in s.get("segments", [])}
    segments = []
    if used:
        for seg in get("/api/admin/segments").get("segments", []):
            if seg["id"] in used:
                segments.append({"id": seg["id"], "name": seg.get("name"),
                                 "constraints": [constraint(c) for c in seg.get("constraints") or []]})
        segments.sort(key=lambda s: s["id"])
    shutil.rmtree(BOOTSTRAP_DIR, ignore_errors=True)
    os.makedirs(BOOTSTRAP_DIR, exist_ok=True)
    for env_name in env_names:
        features = [cf for cf in (client_feature(f, env_name) for f in flags) if cf]
        doc = {"version": 2, "features": sorted(features, key=lambda x: x["name"]), "segments": segments}
        with open(os.path.join(BOOTSTRAP_DIR, f"{env_name}.json"), "w", encoding="utf-8", newline="\n") as fh:
            json.dump(doc, fh, indent=2, sort_keys=True, ensure_ascii=False)
            fh.write("\n")
    print(f"Wrote SDK bootstrap files for {', '.join(env_names) or 'no environments'} to {BOOTSTRAP_DIR}/")


def main():
    projects = PROJECTS or list_projects()
    if PROJECTS:
        for p in projects:
            shutil.rmtree(os.path.join(OUT, p), ignore_errors=True)
    else:
        shutil.rmtree(OUT, ignore_errors=True)

    total = 0
    all_flags = []
    for project in projects:
        names = list_flag_names(project)
        folder = os.path.join(OUT, project)
        os.makedirs(folder, exist_ok=True)
        for name in names:
            data = flag(project, name)
            all_flags.append(data)
            with open(os.path.join(folder, f"{name}.json"), "w", encoding="utf-8", newline="\n") as fh:
                json.dump(data, fh, indent=2, sort_keys=True, ensure_ascii=False)
                fh.write("\n")
        # Keep empty projects visible in git.
        if not names:
            open(os.path.join(folder, ".gitkeep"), "w").close()
        print(f"{project}: {len(names)} flag(s)")
        total += len(names)
    print(f"Exported {total} flag(s) from {len(projects)} project(s) to {OUT}/")
    write_bootstrap(all_flags)


if __name__ == "__main__":
    try:
        main()
    except urllib.error.HTTPError as err:
        sys.exit(f"Unleash API error {err.code} on {err.url}: {err.read()[:300]!r}")
