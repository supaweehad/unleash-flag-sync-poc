# Handover: start here

This repository is the complete handover of the **Unleash → GitHub PR flag sync** POC.
Everything needed is in this repo; no external links are required.
Public source: https://github.com/supaweehad/unleash-flag-sync-poc

| Read | For |
| --- | --- |
| [docs/overview.md](docs/overview.md) | What it is, how it works, POC evidence, what changes in the company environment |
| [docs/jira-ticket.md](docs/jira-ticket.md) | Ready-to-paste Jira ticket with sub-tasks and acceptance criteria |
| [docs/platform-team-runbook.md](docs/platform-team-runbook.md) | Step by step for the **platform team** (GitHub Enterprise Server admins) |
| [docs/unleash-admin-runbook.md](docs/unleash-admin-runbook.md) | Step by step for the **Unleash admin** |
| [README.md](README.md) | Technical reference: workflow, webhook settings, design notes |
| [java-demo/README.md](java-demo/README.md) | Spring Boot bff demo with Unleash Java SDK bootstrap |

## Company environment
GitHub Enterprise Server · self-hosted Actions runners · Unleash Enterprise (self-hosted) ·
Spring Boot bff services · developers on macOS · Claude Enterprise.

## Who does what

| Order | Owner | Step | Runbook |
| --- | --- | --- | --- |
| 1 | Unleash admin | Create Jira ticket from `docs/jira-ticket.md` | — |
| 2 | Platform team | Create repo, give Unleash admin write access | Platform step 1 |
| 3 | Unleash admin | Push this code to the new repo | Unleash step 1 |
| 4 | Unleash admin | Create read-only Unleash service-account token, hand to platform team | Unleash step 2 |
| 5 | Platform team | Actions settings, runner, actions availability, secrets, network | Platform steps 2–6 |
| 6 | Platform team | Create bot token, hand to Unleash admin | Platform step 7 |
| 7 | Unleash admin | Create the Unleash webhook (script) | Unleash step 3 |
| 8 | Both | End-to-end test on a non-production project | Platform step 8, Unleash step 4 |

Tokens change hands twice (steps 4 and 6): always through the company's approved secret-sharing
tool, never in Jira, chat or email.

## Prompts for Claude Enterprise (Claude Code)
Clone the repo, open Claude Code in it, and paste the prompt for your role.

**Platform engineer**
```
Read HANDOVER.md and docs/platform-team-runbook.md. Run the platform team runbook for Jira ticket
<KEY-123>, step by step. Our GitHub Enterprise Server host is <ghes-host>, the repo is
<org>/<repo>, the Unleash admin's GitHub username is <username>, the runner label is <label>.
Show me each command before you run it and wait for my OK. Never ask me to paste a token into the
chat. After each step, update the Jira ticket as the runbook says.
```

**Unleash admin**
```
Read HANDOVER.md and docs/unleash-admin-runbook.md. Walk me through the Unleash admin runbook for
Jira ticket <KEY-123>. Unleash is at https://<unleash-host>, GitHub Enterprise Server at
<ghes-host>, the repo is <org>/<repo>, start with project <project> and environment <env>.
Show me each command before you run it. Never ask me to paste a token into the chat.
After each step, update the Jira ticket as the runbook says.
```

## Jira updates by Claude
Each runbook step ends with a **Jira update**. If Claude has a Jira connector, it posts that comment
on the ticket (and moves the sub-task to Done). If not, it prints the comment so you can paste it.
