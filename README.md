# Unleash → GitHub PR flag sync (POC)

> **Handover:** start with [HANDOVER.md](HANDOVER.md).

When someone changes a feature flag in Unleash, GitHub opens (or updates) a pull
request that records the new flag state in `unleash/flags/<project>/<flag>.json`,
plus SDK bootstrap files in `unleash/bootstrap/<environment>.json`.

```
Flag changed in Unleash
   │  Webhook integration (POST)
   ▼
GitHub REST API  /repos/<owner>/<repo>/dispatches   (event_type: unleash-flag-changed)
   │
   ▼
GitHub Actions: .github/workflows/unleash-sync.yml
   1. scripts/export_flags.py reads the full flag state from the Unleash Admin API
   2. writes unleash/flags/<project>/<flag>.json (stable, sorted, no timestamps)
      and unleash/bootstrap/<environment>.json (Java SDK bootstrap format)
   3. peter-evans/create-pull-request opens or updates the PR on branch bot/unleash-sync
```

Git is the record; Unleash stays the source of truth. Merging the PR changes nothing in Unleash.

## Setup

Who does what in the company (GitHub Enterprise Server, macOS):
- **Platform team (GitHub admin):** steps 1 and 2, plus a self-hosted runner, the actions the
  workflows use, and the network path. Runbook: [docs/platform-team-runbook.md](docs/platform-team-runbook.md); Jira ticket: [docs/jira-ticket.md](docs/jira-ticket.md).
- **Unleash admin:** step 3, by script:
  ```
  python3 scripts/setup_unleash_webhook.py --repo <org>/<repo> \
      --github-api-url https://<ghes-host>/api/v3 --project <project> --environment <env>
  ```
  (Windows: `scripts\setup-unleash-webhook.ps1` with the same options.)

### 1. GitHub repository
- Settings → Actions → General → Workflow permissions: **Read and write** and
  **Allow GitHub Actions to create and approve pull requests**.
- Self-hosted runner (GitHub Enterprise Server has no GitHub-hosted runners): set repo variable
  `RUNNER_LABEL` to its label. It needs Python 3, and JDK 17 + Maven for the Java demo check.
- Secrets (Settings → Secrets and variables → Actions):
  | Name | Value |
  | --- | --- |
  | `UNLEASH_URL` | Base URL of the instance, without `/api`, e.g. `https://eu.app.unleash-hosted.com/abcd1234` |
  | `UNLEASH_API_TOKEN` | Unleash personal access token or service-account token (read access to the projects) |
- Optional variable `UNLEASH_PROJECTS`: comma-separated project ids to sync (default: all).

### 2. GitHub token for Unleash to call GitHub
Fine-grained token of a bot account (classic `repo` scope if fine-grained tokens are not available):
- Repository access: only this repository
- Permission: **Contents: Read and write** (needed by `repository_dispatch`)

### 3. Unleash webhook (Integrations → Webhook → Configure)
`scripts/setup_unleash_webhook.py` sets all of this; by hand:


| Field | Value |
| --- | --- |
| Webhook URL | `https://api.github.com/repos/<owner>/<repo>/dispatches` (GitHub Enterprise Server: `https://<host>/api/v3/repos/<owner>/<repo>/dispatches`) |
| Content-Type | `application/json` |
| Authorization | `Bearer <GitHub token from step 2>` |
| Extra HTTP headers | `{"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "unleash-webhook"}` |
| Body template | see below |
| Events | `feature-created`, `feature-updated`, `feature-metadata-updated`, `feature-project-change`, `feature-archived`, `feature-revived`, `feature-stale-on`, `feature-stale-off`, `feature-environment-enabled`, `feature-environment-disabled`, `feature-strategy-add`, `feature-strategy-update`, `feature-strategy-remove`, `feature-variants-updated` (the Webhook integration rejects `feature-type-updated`, `feature-deleted` and `feature-environment-variants-updated`; the nightly run catches those) |
| Projects / Environments | leave empty for all, or narrow down |

Body template:
```json
{
  "event_type": "unleash-flag-changed",
  "client_payload": {
    "type": "{{event.type}}",
    "project": "{{event.project}}",
    "flag": "{{event.featureName}}",
    "environment": "{{event.environment}}",
    "by": "{{event.createdBy}}"
  }
}
```

### 4. Test
- Without Unleash: `gh workflow run unleash-sync.yml`, or simulate the webhook:
  `gh api repos/<owner>/<repo>/dispatches -f event_type=unleash-flag-changed -F "client_payload[flag]=test"`
- End to end: toggle a flag in Unleash, then watch **Actions** and **Pull requests**.

## Design notes
- **Idempotent:** the webhook is only a trigger; every run re-reads the full state, so lost or
  out-of-order webhooks cannot corrupt the repo. The nightly cron catches missed webhooks.
- **One rolling PR:** fixed branch `bot/unleash-sync`; a burst of changes becomes commits on one PR.
- **No-op safe:** if nothing changed, no PR is opened.
- **Injection safe:** webhook payload values are used only as action inputs, never in shell lines.
- **No loops:** nothing here writes back to Unleash. If you add a git → Unleash direction later,
  skip events made by that pipeline's own token.
