# Unleash admin runbook

For the Unleash admin (no GitHub admin rights needed), on macOS, optionally with Claude Code.

## Rules for Claude
- Show each command before running it.
- Never ask for a token in the chat and never print one; tokens are typed into hidden prompts.
- After each step, update the Jira ticket: post the **Jira update** text as a comment and move the
  sub-task to Done, using the Jira connector if available; otherwise print the comment to paste.

## Inputs
`UNLEASH_HOST`, `GHES_HOST`, `REPO` (`<org>/<repo>`), Unleash project and environment to start with, `JIRA_KEY`.

## Step 1. Push the code to the company repo
After the platform team has created the repo and given you write access (their step 1).
Start from the public POC repo's files, without its git history
(source: https://github.com/supaweehad/unleash-flag-sync-poc):
```
mkdir unleash-flag-sync && cd unleash-flag-sync
curl -sSL https://github.com/supaweehad/unleash-flag-sync-poc/archive/refs/heads/main.tar.gz | tar -xz --strip-components=1
# or, from the handover zip: unzip ~/Downloads/unleash-flag-sync-handover.zip
# The POC's flag state comes from a personal trial: start clean from the company Unleash
rm -rf unleash/flags unleash/bootstrap
git init -b main && git add -A && git commit -m "Unleash to GitHub PR flag sync (from POC)"
git remote add origin https://<GHES_HOST>/<REPO>.git
git push -u origin main
```
**Jira update:** `Unleash step 1 done: code pushed to <REPO> (commit <sha>).`

## Step 2. Read-only token for GitHub Actions
In Unleash: Admin settings → Service accounts → New service account
- name `github-flag-sync`, root role **Viewer** (read-only)
- create a token for it, then hand it to the platform team through the approved secret-sharing
  tool, with the Unleash URL `https://<UNLEASH_HOST>`. They store both as repo secrets (their step 5).

**Jira update:** `Unleash step 2 done: service account github-flag-sync (Viewer) created; token handed to platform team via <tool>.`

## Step 3. Create the Unleash webhook
After the platform team has handed you the bot token (their step 7). Python 3 is on macOS with the
Xcode Command Line Tools (`xcode-select --install` if `python3` is missing).
```
python3 scripts/setup_unleash_webhook.py \
  --repo <REPO> \
  --github-api-url https://<GHES_HOST>/api/v3 \
  --project <project> --environment <environment>
```
It asks for the Unleash URL, your personal Unleash admin token (only to create the webhook) and
the bot token, then:
1. checks Unleash access,
2. sends a test trigger to GitHub (starts one sync run),
3. creates the webhook in Unleash, or updates it if it exists.

Re-run it any time, e.g. to rotate the bot token or add projects.

**Jira update:** `Unleash step 3 done: webhook created for project <project>, environment <environment>; test trigger started run <URL>.`

## Step 4. End-to-end test
On a non-production project/environment: change a flag (enable, disable, or edit a strategy).
Within about a minute a PR "Sync feature flags from Unleash" shows the change in
`unleash/flags/<project>/<flag>.json` and `unleash/bootstrap/<environment>.json`.
Review and merge it.

**Jira update:** `Unleash step 4 done: changed <flag> in <environment> at <time>; PR <URL> opened automatically and merged.`

## Step 5. Backend tokens for the bff (Java SDK)
Admin settings → API access → New API token → type **Backend**, per environment. These go into the
bff service's secrets as `UNLEASH_CLIENT_TOKEN` (see `java-demo/README.md`).

**Jira update:** `Unleash step 5 done: backend tokens for <environments> created and handed to the bff team.`
