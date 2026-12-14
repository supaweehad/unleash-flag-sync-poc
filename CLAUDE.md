# CLAUDE.md: Unleash → GitHub PR flag sync

This repo is a proven POC: an Unleash webhook triggers a GitHub Actions workflow that exports
flag state and opens a pull request. See README.md for the architecture and setup.

## Files
- `.github/workflows/unleash-sync.yml`: trigger (repository_dispatch, nightly cron, manual), export, PR
- `scripts/export_flags.py`: Unleash Admin API → `unleash/flags/<project>/<flag>.json` and `unleash/bootstrap/<env>.json` (stdlib Python only)
- `unleash/flags/`: generated; never hand-edit, the next sync overwrites it
- `unleash/bootstrap/<environment>.json`: generated SDK bootstrap files (client API format), same rule
- `java-demo/`: Spring Boot 3.5 bff-style REST app, Unleash Java SDK v12.3.3, bootstrap from the jar;
  `BootstrapTest` checks offline answers match git. CI: `.github/workflows/java-demo.yml`
- The company bff is a Spring Boot REST service; port `UnleashConfiguration` + `UnleashProperties` there
- `scripts/setup_unleash_webhook.py` (macOS/Linux/Windows) and `scripts/setup-unleash-webhook.ps1` (Windows):
  create the Unleash webhook; need only Unleash admin + the GitHub bot token
- `HANDOVER.md`: start page; `docs/overview.md`, `docs/jira-ticket.md`, `docs/platform-team-runbook.md`, `docs/unleash-admin-runbook.md`

## Company context
- Developers use **macOS**: give shell commands for zsh/bash, not PowerShell.
- The requester is an **Unleash admin but not a GitHub admin**: anything needing GitHub repo/org admin
  (repo settings, secrets, runners, Actions policy, bot tokens) goes to the platform team via
  `docs/platform-team-runbook.md` and the Jira ticket. Do not assume the user can change GitHub settings.

## Porting to the company environment (GitHub Enterprise Server, Unleash Enterprise self-hosted)
1. The company runs **GitHub Enterprise Server**. Webhook URL becomes
   `https://<ghes-host>/api/v3/repos/<org>/<repo>/dispatches`.
   - No GitHub-hosted runners: register a self-hosted Linux runner with Python 3 and set the repo
     variable `RUNNER_LABEL` to its label (the workflow falls back to `ubuntu-latest`).
   - `actions/checkout` and `peter-evans/create-pull-request` come from github.com: enable GitHub
     Connect, mirror them with `actions-sync`, or replace the PR step with `gh pr create`.
   - If the server uses an internal CA, Unleash must trust it to call the API.
   - Fine-grained tokens only on recent server versions; otherwise a classic `repo` token of a bot account.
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
