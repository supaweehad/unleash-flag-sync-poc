# Unleash → GitHub PR flag sync: overview, POC evidence, enterprise rollout

## Summary
The POC works: a flag change in Unleash opens a GitHub pull request on its own, about 10 seconds
later, with the exact change as the diff. It uses only built-in features: an Unleash webhook
integration, the GitHub `repository_dispatch` API and one GitHub Actions workflow. There is no
extra server to run.

Each PR also refreshes Java SDK bootstrap files, so a Spring Boot service built from `main` answers
with the right flag state from its first request, even when Unleash is unreachable at startup.

Recommendation: set it up in the company environment (GitHub Enterprise Server, self-hosted Unleash
Enterprise) on a non-production Unleash project first. The code carries over unchanged; the work is
GitHub admin setup (platform team) and the Unleash webhook (Unleash admin). See `HANDOVER.md`.

## How it works

```mermaid
flowchart LR
    U["Unleash<br/>someone changes a flag;<br/>webhook integration fires"]
    API["GitHub API<br/>POST /repos/.../dispatches<br/>event unleash-flag-changed"]
    CRON["Nightly schedule<br/>catches missed webhooks"]
    WF["Actions workflow<br/>runs export_flags.py"]
    PR["Pull request<br/>branch bot/unleash-sync<br/>one rolling PR"]
    U --> API --> WF
    CRON --> WF
    WF -. "reads full flag state<br/>(Unleash Admin API)" .-> U
    WF --> PR
```

The webhook only triggers the workflow. The workflow then reads the full flag state back from
Unleash, so what lands in the PR is always the live state, never a replay of one event.

| Output | Format | Used by |
| --- | --- | --- |
| `unleash/flags/<project>/<flag>.json` | One file per flag, all environments, sorted, no timestamps or ids | People: history and review of flag changes |
| `unleash/bootstrap/<environment>.json` | Unleash client API format (`/api/client/features`) | Java SDK `ToggleBootstrapFileProvider` at startup |

Design rules:
- **The webhook only triggers a run.** A lost or out-of-order webhook cannot leave the repo wrong.
- **One rolling PR** on branch `bot/unleash-sync`; a burst of changes becomes commits on that PR.
- **No change means no PR.** A nightly run catches webhooks Unleash failed to deliver.
- **No script injection:** webhook payload values never reach a shell command.
- **Nothing is written back to Unleash.** Merging a PR only records the state in git.

## POC evidence (personal Unleash trial + github.com, 14 Dec 2026)

| Time (UTC) | What happened |
| --- | --- |
| 19:59:10 | Setup test triggered the workflow; PR #1 recorded the starting state of `bff/pensiongap` |
| 20:01:59 | `pensiongap` switched off in `development`; two webhooks started two runs |
| 20:02:08 | PR #2 opened automatically; the second run found nothing new and added no commit |
| 20:17:56 | `pensiongap` switched on in `development`, kept off in `production` |
| 20:18:09 | PR #4 opened automatically: `development` enabled `false → true` in flags and bootstrap files |
| 20:19 | Spring Boot test on PR #4's branch: offline, app answered from `bootstrap/development.json`, `pensiongap` on, HTTP 200 |

All runs succeeded in 12–33 seconds. The PR diffs matched the change made in Unleash exactly.

Limits found:
- The Unleash Webhook integration does not accept `feature-type-updated`, `feature-deleted` and
  `feature-environment-variants-updated`; the nightly run picks those changes up.
- One flag change can produce two webhook events; runs are queued, so they cannot conflict.

## Spring Boot bff with SDK bootstrap
`java-demo/` is a Spring Boot 3.5 REST app (also runs on Spring Boot 4) with Unleash Java SDK v12.3.3.

| Part | Role |
| --- | --- |
| `UnleashConfiguration` | One shared `Unleash` bean: bootstrap provider, backup file, shutdown with the app |
| `GET /api/pension-gap` | Endpoint behind `pensiongap`: 200 when on for the user, 404 when off |
| `GET /api/flags/{name}` | Flag state and whether it came from the bootstrap or live Unleash |
| `BootstrapTest` | Starts the app with no Unleash connection; checks it answers from the bootstrap with the state git records |

How the file is chosen: Maven packs `unleash/bootstrap/*.json` into the jar under `bootstrap/`;
`application.yml` sets `bootstrap-file` to `classpath:bootstrap/${UNLEASH_ENVIRONMENT}.json`
(override with `UNLEASH_BOOTSTRAP_FILE`). The SDK reads its own backup file first and uses the
bootstrap only when there is no backup, then switches to live state once it reaches Unleash.

Before copying into the company bff:
- **Backup file:** give it a fixed writable path (`UNLEASH_BACKUP_FILE`); the bootstrap covers cold starts.
- **Bootstrap into the bff build:** build against this repo's `unleash/bootstrap/`, or extend the sync
  workflow to open a PR in the bff repo that updates its copy.
- **User context:** build `UnleashContext` from the authenticated user, not a request header.
- **Environment consistency:** `UNLEASH_ENVIRONMENT` picks the bootstrap file; the backend token picks
  the live environment. Keep them the same.
- **Spring Boot starter:** `springboot-unleash-starter` v2.0.0 targets Spring Boot 4.1 and has no
  bootstrap setting; the hand-written bean works on 3.x and 4.x.

## POC vs company environment

| Area | POC | Company (GitHub Enterprise Server) |
| --- | --- | --- |
| Webhook URL | `https://api.github.com/repos/<owner>/<repo>/dispatches` | `https://<ghes-host>/api/v3/repos/<org>/<repo>/dispatches` |
| Runners | GitHub-hosted `ubuntu-latest` | Self-hosted; set repo variable `RUNNER_LABEL` |
| Actions from github.com | Used directly | GitHub Connect or `actions-sync` |
| Token Unleash uses to call GitHub | Personal fine-grained token | Bot account token, this repo only |
| Token Actions uses to read Unleash | Personal access token | Service account, read-only role |
| Network | Both SaaS | Unleash → GHES API; runner → Unleash API; internal CA trust |
| Actions policy | Repo setting | Enterprise/org policy must allow Actions to create PRs |
| Admin rights | One person | Platform team (GitHub) + Unleash admin; see `HANDOVER.md` |
| Workstations | Windows | macOS: `scripts/setup_unleash_webhook.py`, bash commands |
