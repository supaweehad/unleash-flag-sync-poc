# CLAUDE.md: Unleash → GitHub PR flag sync

This repo is a proven POC: an Unleash webhook triggers a GitHub Actions workflow that exports
flag state and opens a pull request. See README.md for the architecture and setup.

## Files
- `.github/workflows/unleash-sync.yml`: trigger (repository_dispatch, nightly cron, manual), export, PR
- `scripts/export_flags.py`: Unleash Admin API → `flags/<project>/<flag>.json` (stdlib Python only)
- `flags/`: generated; never hand-edit, the next sync overwrites it

## Porting to the company environment (GitHub Enterprise, Unleash Enterprise self-hosted)
1. GitHub Enterprise Server: webhook URL becomes `https://<ghe-host>/api/v3/repos/<org>/<repo>/dispatches`.
   GitHub Enterprise Cloud keeps `https://api.github.com/...`.
2. Use a GitHub App installation token or an org-approved fine-grained token, not a personal PAT.
   GitHub App tokens expire hourly, so a static Unleash header will not work with them: either use a
   fine-grained token owned by a bot/service account, or put a small relay (e.g. a function) in between
   that mints the App token.
3. Unleash Enterprise: use a service account token (read-only role) for `UNLEASH_API_TOKEN`.
4. Network: Unleash must reach the GitHub API (egress / proxy allow-list), and the Actions runners must
   reach the Unleash Admin API (self-hosted runners inside the network if Unleash is internal).
5. Pin `peter-evans/create-pull-request` and `actions/checkout` to commit SHAs if org policy requires,
   or replace with the org's approved PR action / `gh pr create`.
6. Check whether the org allows Actions to create pull requests (org-level setting overrides repo).
7. Decide scope: `UNLEASH_PROJECTS` repo variable, and which environments the webhook fires for.

## Conventions
- Keep the export deterministic: sorted keys, no timestamps, ids or metrics, so diffs show only real changes.
- Never interpolate `github.event.client_payload.*` into a `run:` shell line (script injection).
