# Jira ticket (copy and paste)

Create one ticket (Story or Task) with the sub-tasks below. Claude updates it from the runbooks:
each runbook step ends with the comment to post and the sub-task to close.

---

**Summary:** Set up Unleash → GitHub PR flag sync (GitHub Enterprise Server)

**Description:**

When a feature flag changes in Unleash, a GitHub Actions workflow opens a pull request that records
the new state in git (`unleash/flags/`) and refreshes the Java SDK bootstrap files
(`unleash/bootstrap/`) that the bff service ships in its jar, so it answers correctly even if
Unleash is unreachable at startup. Proven in a POC; code, design and runbooks are in the repo
(`HANDOVER.md`).

The sync only reads Unleash. It never writes to Unleash, so merging or reverting a PR cannot change live flags.

Needed from the platform team (GitHub Enterprise Server admin):
1. Private repo `<org>/<repo>`, write access for `<Unleash admin GitHub user>`
2. Actions enabled; workflow permissions read/write; Actions allowed to create pull requests
3. Self-hosted runner with Python 3, JDK 17, Maven; repo variable `RUNNER_LABEL`
4. Actions `actions/checkout@v4`, `actions/setup-java@v4`, `peter-evans/create-pull-request@v7` available (GitHub Connect or actions-sync)
5. Repo secrets `UNLEASH_URL`, `UNLEASH_API_TOKEN` (read-only token from the Unleash admin)
6. Network: runner → Unleash API; Unleash server → GitHub Enterprise Server API (`/api/v3`)
7. Bot-account token (Contents: read and write on this repo only) for the Unleash webhook, with its expiry date

Step-by-step: `docs/platform-team-runbook.md` (platform team), `docs/unleash-admin-runbook.md` (Unleash admin).
Secrets are exchanged only through `<approved secret-sharing tool>`, never in this ticket.

**Acceptance criteria:**
- Changing a flag in a non-production Unleash project opens or updates a PR in `<org>/<repo>` within 1 minute.
- The PR diff shows only the changed flag state (`unleash/flags/...`, `unleash/bootstrap/...`).
- The nightly scheduled run succeeds.
- The Java build check (`java-demo` workflow) passes on the self-hosted runner.
- No personal tokens are used: GitHub side uses a bot account token, Unleash side a service account.

**Sub-tasks:**

| # | Sub-task | Owner | Runbook step |
| --- | --- | --- | --- |
| 1 | Create repo and grant write access | Platform | Platform 1 |
| 2 | Push code to repo | Unleash admin | Unleash 1 |
| 3 | Create read-only Unleash service-account token, hand over | Unleash admin | Unleash 2 |
| 4 | Actions settings (permissions, PR creation) | Platform | Platform 2 |
| 5 | Self-hosted runner + `RUNNER_LABEL` | Platform | Platform 3 |
| 6 | Make required actions available | Platform | Platform 4 |
| 7 | Set repo secrets | Platform | Platform 5 |
| 8 | Network paths both ways | Platform | Platform 6 |
| 9 | Bot token for Unleash webhook, hand over | Platform | Platform 7 |
| 10 | Create Unleash webhook | Unleash admin | Unleash 3 |
| 11 | End-to-end test on non-production project | Both | Platform 8, Unleash 4 |
| 12 | Backend tokens for bff (Java SDK) | Unleash admin | Unleash 5 |

**Labels:** `unleash`, `feature-flags`, `github-actions`
