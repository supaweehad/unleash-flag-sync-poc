#!/usr/bin/env python3
"""Create (or update) the Unleash webhook that triggers the GitHub sync workflow.

Needs only Unleash admin rights plus a GitHub token from the platform team.
Works on macOS, Linux and Windows with Python 3.8+ (standard library only;
on macOS, python3 comes with the Xcode Command Line Tools, like git).

Company (GitHub Enterprise Server), macOS:
  python3 scripts/setup_unleash_webhook.py \
      --repo my-org/unleash-flag-sync \
      --github-api-url https://github.mycompany.com/api/v3 \
      --project bff --environment development

Personal POC on github.com, also setting the repo's Actions secrets (needs repo admin + gh CLI):
  python3 scripts/setup_unleash_webhook.py --repo supaweehad/unleash-flag-sync-poc --set-github-secrets

Tokens are read hidden, never printed or written to disk. The GitHub token is stored in the
Unleash webhook's Authorization header, which is where Unleash needs it.
"""
import argparse
import getpass
import json
import subprocess
import sys
import urllib.error
import urllib.request
from urllib.parse import urlparse

# The Webhook integration rejects feature-type-updated, feature-deleted and
# feature-environment-variants-updated; the nightly sync run catches those changes.
EVENTS = [
    "feature-created", "feature-updated", "feature-metadata-updated",
    "feature-project-change", "feature-archived", "feature-revived",
    "feature-stale-on", "feature-stale-off",
    "feature-environment-enabled", "feature-environment-disabled",
    "feature-strategy-add", "feature-strategy-update", "feature-strategy-remove",
    "feature-variants-updated",
]

BODY_TEMPLATE = """{
  "event_type": "unleash-flag-changed",
  "client_payload": {
    "type": "{{event.type}}",
    "project": "{{event.project}}",
    "flag": "{{event.featureName}}",
    "environment": "{{event.environment}}",
    "by": "{{event.createdBy}}"
  }
}"""

GITHUB_HEADERS = {
    "Accept": "application/vnd.github+json",
    "X-GitHub-Api-Version": "2022-11-28",
    "User-Agent": "unleash-webhook",
}


def call(method, url, headers, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method, headers=dict(headers))
    if data is not None:
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read()
            return json.loads(raw) if raw else None
    except urllib.error.HTTPError as err:
        sys.exit(f"\nERROR {err.code} from {method} {url}:\n{err.read().decode(errors='replace')[:500]}")
    except urllib.error.URLError as err:
        sys.exit(f"\nERROR: cannot reach {url}: {err.reason}")


def ok(msg):
    print(f"   OK: {msg}")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--repo", required=True, help="owner/repo of the sync repository")
    p.add_argument("--github-api-url", default="https://api.github.com",
                   help="GitHub Enterprise Server: https://<host>/api/v3")
    p.add_argument("--project", action="append", default=[], help="Unleash project to watch (repeatable; default all)")
    p.add_argument("--environment", action="append", default=[], help="Unleash environment to watch (repeatable; default all)")
    p.add_argument("--set-github-secrets", action="store_true", help="also set Actions secrets with gh (needs repo admin)")
    a = p.parse_args()
    api = a.github_api_url.rstrip("/")

    print("\nUnleash URL: the address in your browser before /projects (no /api)")
    unleash = input("Unleash URL: ").strip().rstrip("/")
    if unleash.endswith("/api"):
        unleash = unleash[:-4]

    print("\nYour Unleash admin token (Profile > Personal API tokens), used only to create the webhook")
    uh = {"Authorization": getpass.getpass("Unleash admin token (hidden): ").strip(), "Accept": "application/json"}
    projects = call("GET", f"{unleash}/api/admin/projects", uh)
    ok("Unleash reachable, projects: " + ", ".join(x["id"] for x in projects.get("projects", [])))

    print(f"\nGitHub token from the platform team (bot account, Contents: read and write on {a.repo})")
    gh_token = getpass.getpass("GitHub token (hidden): ").strip()

    if a.set_github_secrets:
        host = "github.com" if api == "https://api.github.com" else urlparse(api).hostname
        read_token = getpass.getpass("\nUnleash read-only token for GitHub Actions (hidden): ").strip()
        for name, value in (("UNLEASH_URL", unleash), ("UNLEASH_API_TOKEN", read_token)):
            subprocess.run(["gh", "secret", "set", name, "-R", f"{host}/{a.repo}"], input=value.encode(), check=True)
        ok("GitHub secrets UNLEASH_URL and UNLEASH_API_TOKEN set")

    dispatch = f"{api}/repos/{a.repo}/dispatches"
    call("POST", dispatch, {**GITHUB_HEADERS, "Authorization": f"Bearer {gh_token}"},
         {"event_type": "unleash-flag-changed",
          "client_payload": {"type": "setup-test", "by": "setup_unleash_webhook.py"}})
    ok("GitHub token can trigger the workflow from this machine (one sync run started)")
    print(f"   Note: the Unleash server itself must also reach {api} (ask the platform team if unsure)")

    description = f"Sync flag changes to GitHub PR ({a.repo})"
    addon = {
        "provider": "webhook",
        "enabled": True,
        "description": description,
        "parameters": {
            "url": dispatch,
            "contentType": "application/json",
            "authorization": f"Bearer {gh_token}",
            "customHeaders": json.dumps(GITHUB_HEADERS),
            "bodyTemplate": BODY_TEMPLATE,
        },
        "events": EVENTS,
        "projects": a.project,
        "environments": a.environment,
    }
    # Update an existing sync webhook for this repo instead of creating a duplicate.
    existing = next((x for x in call("GET", f"{unleash}/api/admin/addons", uh).get("addons", [])
                     if x.get("description") == description
                     or (str(x.get("description", "")).startswith("Sync flag changes to GitHub PR")
                         and x.get("parameters", {}).get("url") == dispatch)), None)
    if existing:
        call("PUT", f"{unleash}/api/admin/addons/{existing['id']}", uh, addon)
        ok(f"Unleash webhook updated (id {existing['id']})")
    else:
        created = call("POST", f"{unleash}/api/admin/addons", uh, addon)
        ok(f"Unleash webhook created (id {created.get('id')})")

    if api == "https://api.github.com":
        web = "https://github.com"
    else:
        web = api[: -len("/api/v3")] if api.endswith("/api/v3") else api
    print(f"\nAll set. Watch the sync run: {web}/{a.repo}/actions")


if __name__ == "__main__":
    main()
