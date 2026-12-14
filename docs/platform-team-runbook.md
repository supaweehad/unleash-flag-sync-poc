# Platform team runbook (GitHub Enterprise Server)

For a platform engineer with GitHub Enterprise Server admin rights, working on macOS, optionally
with Claude Code. Do the steps in order; each ends with a check and a Jira update.

## Rules for Claude
- Show each command before running it and wait for the engineer's OK. These are admin changes.
- Never ask for a token in the chat and never print one. Secrets are entered by the engineer in
  their own terminal (`gh secret set` reads them hidden from the prompt).
- After each step, update the Jira ticket: post the **Jira update** text (filled in) as a comment and
  move the matching sub-task to Done, using the Jira connector if one is available. Otherwise print
  the comment for the engineer to paste.
- If a check fails, stop, say what failed, and post it on the ticket as a blocker.

## Inputs

| Name | Example | Used in |
| --- | --- | --- |
| `GHES_HOST` | `github.mycompany.com` | all steps |
| `REPO` | `platform/unleash-flag-sync` | all steps |
| `UNLEASH_ADMIN_GH_USER` | `jdoe` | step 1 |
| `RUNNER_LABEL` | `linux-build` | step 3 |
| `UNLEASH_HOST` | `unleash.mycompany.com` | steps 5, 6 |
| `JIRA_KEY` | `PLAT-123` | every Jira update |

```
export GH_HOST=<GHES_HOST>          # gh then talks to GitHub Enterprise Server
export REPO=<org>/<repo>
gh auth status || gh auth login --hostname "$GH_HOST"
```

## Step 1. Create the repository
```
gh repo create "$REPO" --private --description "Unleash flag state, synced by PR"
gh api -X PUT "repos/$REPO/collaborators/<UNLEASH_ADMIN_GH_USER>" -f permission=push
```
Check: `gh repo view "$REPO" --json name,visibility` shows the repo as private.
Then the Unleash admin pushes the code (their runbook, step 1).

**Jira update:** `Step 1 done: repo <REPO> created (private); <UNLEASH_ADMIN_GH_USER> has write access. Waiting for code push.`

## Step 2. Let Actions run and open pull requests
```
gh api -X PUT "repos/$REPO/actions/permissions" -F enabled=true -f allowed_actions=all
gh api -X PUT "repos/$REPO/actions/permissions/workflow" \
  -f default_workflow_permissions=write -F can_approve_pull_request_reviews=true
gh api "repos/$REPO/actions/permissions/workflow"
```
Check: the last command shows `"default_workflow_permissions":"write","can_approve_pull_request_reviews":true`.
If the PUT is refused, the setting is locked at org or enterprise level: allow it there
(Org → Settings → Actions → General → Workflow permissions), or use `allowed_actions=selected`
with the three actions from step 4 if policy requires an allow-list.

**Jira update:** `Step 2 done: Actions enabled; workflow permissions read/write; Actions may create PRs.`

## Step 3. Self-hosted runner
The repo needs a runner with **Python 3**, **JDK 17** and **Maven** (Maven only for the Java build check).
```
gh api "orgs/<org>/actions/runners" --jq '.runners[] | [.name, .status, ([.labels[].name] | join(","))] | @tsv'
gh variable set RUNNER_LABEL -R "$REPO" --body "<RUNNER_LABEL>"
```
On the runner host: `python3 --version && java -version && mvn -version`.
Check: a runner with the label is `online`, and the three tools are present.

**Jira update:** `Step 3 done: runner label <RUNNER_LABEL> set as repo variable RUNNER_LABEL; python3/java 17/maven present.`

## Step 4. Actions from github.com
The workflows use `actions/checkout@v4`, `actions/setup-java@v4` and `peter-evans/create-pull-request@v7`.
GitHub Enterprise Server needs one of:
- GitHub Connect with "Server can use actions from GitHub.com" (Enterprise → Settings → GitHub Connect), or
- copies of these actions on the server via `actions-sync`, with `uses:` lines pointing at them.

Check: done in step 8 (the workflow run fails at "Set up job" if an action cannot be found).

**Jira update:** `Step 4 done: actions available via <GitHub Connect | actions-sync to <org>>.`

## Step 5. Repository secrets
The Unleash admin creates a read-only Unleash token and hands it over through the approved
secret-sharing tool. The engineer runs these in their own terminal (values are prompted, hidden):
```
gh secret set UNLEASH_URL -R "$REPO"          # enter https://<UNLEASH_HOST>  (no /api)
gh secret set UNLEASH_API_TOKEN -R "$REPO"    # paste the read-only Unleash token
gh secret list -R "$REPO"
```
Optional repo variable to limit the sync: `gh variable set UNLEASH_PROJECTS -R "$REPO" --body "bff"`.
Check: both secrets are listed.

**Jira update:** `Step 5 done: secrets UNLEASH_URL and UNLEASH_API_TOKEN set (values not shared here).`

## Step 6. Network paths
| From | To | Check |
| --- | --- | --- |
| Runner | Unleash API | on the runner: `curl -sS -o /dev/null -w '%{http_code}\n' https://<UNLEASH_HOST>/health` → `200` |
| Unleash server | GitHub API | from the Unleash host or its network: `curl -sS -o /dev/null -w '%{http_code}\n' https://<GHES_HOST>/api/v3` → `200` |

If GitHub Enterprise Server uses an internal CA, the Unleash server must trust it.
The Unleash → GitHub direction is also proven by the Unleash admin's setup script and step 8.

**Jira update:** `Step 6 done: runner → Unleash <code>; Unleash → GHES API <code>.`

## Step 7. Bot token for the Unleash webhook
Unleash calls `POST https://<GHES_HOST>/api/v3/repos/<REPO>/dispatches`. In the bot/service
account (not a personal account), create a token:
- fine-grained: repository access = only `<REPO>`, permission **Contents: Read and write**; or
- classic (if fine-grained tokens are not available on this server version): scope `repo`.

Set an expiry that matches policy and record it on the ticket. Hand the token to the Unleash admin
through the approved secret-sharing tool. This step is done in the browser; Claude cannot create it.

**Jira update:** `Step 7 done: bot token for <bot account> created, expires <date>, handed to the Unleash admin via <tool>.`

## Step 8. Verify
```
gh workflow run unleash-sync.yml -R "$REPO"
sleep 10; gh run list -R "$REPO" -L 3
gh run watch "$(gh run list -R "$REPO" -L 1 -w unleash-sync.yml --json databaseId --jq '.[0].databaseId')" -R "$REPO" --exit-status
gh pr list -R "$REPO"
```
Check: the run succeeds and a PR "Sync feature flags from Unleash" appears (first run only, or
whenever the state differs from `main`). Then the Unleash admin changes a flag in a non-production
project; a run starts within seconds and the PR shows the change.

**Jira update:** `Step 8 done: manual run <run URL> succeeded; PR <PR URL> opened. End-to-end flag change test: <result>.`

## Optional
- CODEOWNERS for `unleash/**` and branch protection on `main`, if flag-state PRs need a named reviewer.
- Rotation: the bot token expiry is on the ticket; the Unleash admin updates the webhook with the new token
  by re-running their setup script.
