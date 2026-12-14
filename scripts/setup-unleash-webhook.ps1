<#
.SYNOPSIS
  Creates (or updates) the Unleash webhook that triggers the GitHub sync workflow.
  Needs only Unleash admin rights plus a GitHub token from the platform team.

.EXAMPLE
  # Company: GitHub Enterprise Server
  powershell -ExecutionPolicy Bypass -File scripts\setup-unleash-webhook.ps1 `
      -Repo my-org/unleash-flag-sync -GitHubApiUrl https://github.mycompany.com/api/v3 `
      -Projects bff -Environments development

.EXAMPLE
  # Personal POC on github.com, also setting the repo's Actions secrets (needs repo admin)
  powershell -ExecutionPolicy Bypass -File scripts\setup-unleash-webhook.ps1 `
      -Repo supaweehad/unleash-flag-sync-poc -SetGitHubSecrets

.NOTES
  Tokens are read hidden and are not printed or written to disk. The GitHub token is stored in
  the Unleash webhook's Authorization header, which is where Unleash needs it.
#>
param(
    [Parameter(Mandatory = $true)] [string] $Repo,                        # owner/repo
    [string]   $GitHubApiUrl = 'https://api.github.com',                  # GHES: https://<host>/api/v3
    [string[]] $Projects = @(),                                           # empty = all projects
    [string[]] $Environments = @(),                                       # empty = all environments
    [switch]   $SetGitHubSecrets                                          # needs repo admin + gh CLI
)
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$GitHubApiUrl = $GitHubApiUrl.TrimEnd('/')

function Read-Secret([string]$Prompt) {
    $s = Read-Host -Prompt $Prompt -AsSecureString
    [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)).Trim()
}

Write-Host "`nUnleash URL: the address in your browser before /projects (no /api)" -ForegroundColor Cyan
$UnleashUrl = (Read-Host -Prompt 'Unleash URL').Trim().TrimEnd('/')
if ($UnleashUrl.EndsWith('/api')) { $UnleashUrl = $UnleashUrl.Substring(0, $UnleashUrl.Length - 4) }

Write-Host "`nYour Unleash admin token (Profile > Personal API tokens), used only to create the webhook (input hidden)" -ForegroundColor Cyan
$UnleashToken = Read-Secret 'Unleash admin token'
$UH = @{ Authorization = $UnleashToken; Accept = 'application/json' }
$projectsFound = Invoke-RestMethod -Uri "$UnleashUrl/api/admin/projects" -Headers $UH
Write-Host ("   OK: Unleash reachable, projects: " + (($projectsFound.projects | ForEach-Object { $_.id }) -join ', ')) -ForegroundColor Green

Write-Host "`nGitHub token from the platform team (bot account, Contents: read and write on $Repo) (input hidden)" -ForegroundColor Cyan
$GhToken = Read-Secret 'GitHub token'

# --- Optional: Actions secrets (repo admin only; at the company the platform team does this)
if ($SetGitHubSecrets) {
    $ghHost = if ($GitHubApiUrl -eq 'https://api.github.com') { 'github.com' } else { ([Uri]$GitHubApiUrl).Host }
    Write-Host "`nUnleash read-only token for GitHub Actions (service account) (input hidden)" -ForegroundColor Cyan
    $ReadToken = Read-Secret 'Unleash read token'
    $UnleashUrl | gh secret set UNLEASH_URL -R "$ghHost/$Repo"
    $ReadToken | gh secret set UNLEASH_API_TOKEN -R "$ghHost/$Repo"
    Write-Host "   OK: GitHub secrets UNLEASH_URL and UNLEASH_API_TOKEN set" -ForegroundColor Green
}

# --- Check the GitHub token can trigger the workflow (starts one sync run)
$dispatchUrl = "$GitHubApiUrl/repos/$Repo/dispatches"
$GH = @{ Authorization = "Bearer $GhToken"; Accept = 'application/vnd.github+json'; 'X-GitHub-Api-Version' = '2022-11-28'; 'User-Agent' = 'unleash-webhook' }
$testBody = '{"event_type":"unleash-flag-changed","client_payload":{"type":"setup-test","by":"setup-unleash-webhook.ps1"}}'
Invoke-RestMethod -Method Post -Uri $dispatchUrl -Headers $GH -Body $testBody -ContentType 'application/json' | Out-Null
Write-Host "   OK: GitHub token can trigger the workflow from this machine (one sync run started)" -ForegroundColor Green
Write-Host "   Note: the Unleash server itself must also reach $GitHubApiUrl (ask the platform team if unsure)" -ForegroundColor Yellow

# --- Unleash webhook integration
$bodyTemplate = @'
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
'@
$description = "Sync flag changes to GitHub PR ($Repo)"
$addon = @{
    provider    = 'webhook'
    enabled     = $true
    description = $description
    parameters  = @{
        url           = $dispatchUrl
        contentType   = 'application/json'
        authorization = "Bearer $GhToken"
        customHeaders = '{"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "unleash-webhook"}'
        bodyTemplate  = $bodyTemplate
    }
    # The Webhook integration rejects feature-type-updated, feature-deleted and
    # feature-environment-variants-updated; the nightly sync run catches those changes.
    events      = @(
        'feature-created', 'feature-updated', 'feature-metadata-updated',
        'feature-project-change', 'feature-archived', 'feature-revived',
        'feature-stale-on', 'feature-stale-off',
        'feature-environment-enabled', 'feature-environment-disabled',
        'feature-strategy-add', 'feature-strategy-update', 'feature-strategy-remove',
        'feature-variants-updated'
    )
    projects     = @($Projects)
    environments = @($Environments)
}
$json = $addon | ConvertTo-Json -Depth 5
# Update an existing sync webhook for this repo instead of creating a duplicate.
$existing = (Invoke-RestMethod -Uri "$UnleashUrl/api/admin/addons" -Headers $UH).addons |
    Where-Object { ($_.description -eq $description) -or (($_.description -like 'Sync flag changes to GitHub PR*') -and ($_.parameters.url -eq $dispatchUrl)) } |
    Select-Object -First 1
if ($existing) {
    Invoke-RestMethod -Method Put -Uri "$UnleashUrl/api/admin/addons/$($existing.id)" -Headers $UH -Body $json -ContentType 'application/json' | Out-Null
    Write-Host "   OK: Unleash webhook updated (id $($existing.id))" -ForegroundColor Green
} else {
    $created = Invoke-RestMethod -Method Post -Uri "$UnleashUrl/api/admin/addons" -Headers $UH -Body $json -ContentType 'application/json'
    Write-Host "   OK: Unleash webhook created (id $($created.id))" -ForegroundColor Green
}

$web = $GitHubApiUrl -replace '/api/v3$', '' -replace '://api\.github\.com$', '://github.com'
Write-Host "`nAll set. Watch the sync run: $web/$Repo/actions" -ForegroundColor Cyan
