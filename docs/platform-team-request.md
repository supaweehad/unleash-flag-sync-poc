# Request to the platform team: Unleash → GitHub flag sync

**Requested by:** <your name>, Unleash admin
**What it is:** when a feature flag changes in Unleash, a GitHub Actions workflow opens a pull request
that records the new state in git (`unleash/flags/`) and refreshes the Java SDK bootstrap files
(`unleash/bootstrap/`) that the bff service ships in its jar. Proven in a POC; code and design in
this repo (`README.md`, `CLAUDE.md`).
**Writes to Unleash:** none. The workflow only reads Unleash and opens PRs; merging is a normal review.

## What I need from the platform team (GitHub Enterprise Server admin)

| # | Request | Details |
| --- | --- | --- |
| 1 | Create a repository | e.g. `<org>/unleash-flag-sync`, private, write access for me so I can push the code by PR |
| 2 | Allow Actions to open PRs | Repo → Settings → Actions → General: workflow permissions **Read and write** and **Allow GitHub Actions to create and approve pull requests** (enable at org/enterprise level first if it is locked there) |
| 3 | Self-hosted runner | Linux or macOS runner the repo can use, with **Python 3**, plus **JDK 17 and Maven** for the Java build check. Network: reach the Unleash API `https://<unleash-host>/api/admin/*` and our Maven repository. Then set repo **variable** `RUNNER_LABEL` = the runner's label |
| 4 | Actions from github.com | The workflows use `actions/checkout@v4`, `actions/setup-java@v4`, `peter-evans/create-pull-request@v7`. Enable them via GitHub Connect, mirror them with `actions-sync`, or tell me the approved alternatives |
| 5 | Repo secrets | `UNLEASH_URL` = `https://<unleash-host>` and `UNLEASH_API_TOKEN` = an Unleash read-only service-account token. **I create the token** and hand it over through `<approved secret-sharing tool>` |
| 6 | Bot token for Unleash | A token of a bot/service account that can call `POST /api/v3/repos/<org>/<repo>/dispatches`: fine-grained with **Contents: read and write** on this repo only (or classic `repo` scope if fine-grained tokens are not available on our server version). Hand it to me through `<approved secret-sharing tool>`; I store it in the Unleash webhook. Please tell me its expiry so we can plan rotation |
| 7 | Network path Unleash → GitHub | The Unleash server must reach `https://<ghes-host>/api/v3` over HTTPS (firewall/proxy allow-list). If GitHub uses an internal CA, Unleash must trust it |
| 8 | Optional: review rules | CODEOWNERS for `unleash/**` and branch protection on `main`, if we want flag-state PRs reviewed by a specific team |

## What I do (Unleash admin)
1. Create an Unleash service account with a read-only role and a token for it → item 5.
2. After items 1–7: run `python3 scripts/setup_unleash_webhook.py --repo <org>/<repo> --github-api-url https://<ghes-host>/api/v3 --project <project> --environment <env>`.
   It checks the bot token, starts a first sync run, and creates the Unleash webhook.
3. Test on a non-production project: change a flag, check that a PR appears within a minute.
4. Create Unleash backend tokens for the bff service per environment (for the Java SDK).

## Security notes
- Tokens: Unleash holds the GitHub bot token (webhook header); GitHub holds a read-only Unleash token. No personal tokens.
- The webhook payload is never interpolated into shell commands in the workflow (no script injection).
- The sync never writes to Unleash, so a merged or reverted PR cannot change live flags.
