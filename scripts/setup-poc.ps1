# One-time POC setup: GitHub secrets + Unleash webhook, then a test trigger.
# Run it yourself in a PowerShell window:  powershell -ExecutionPolicy Bypass -File scripts\setup-poc.ps1
# It asks for three values; tokens are read hidden and never written to disk or printed.
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$Repo = 'supaweehad/unleash-flag-sync-poc'

function Read-Secret([string]$Prompt) {
    $s = Read-Host -Prompt $Prompt -AsSecureString
    [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)).Trim()
}

Write-Host "`n1/3 Unleash URL: the address in your browser before /projects (no /api)" -ForegroundColor Cyan
$UnleashUrl = (Read-Host -Prompt 'Unleash URL').Trim().TrimEnd('/')
if ($UnleashUrl.EndsWith('/api')) { $UnleashUrl = $UnleashUrl.Substring(0, $UnleashUrl.Length - 4) }

Write-Host "`n2/3 Unleash token: Profile > Personal API tokens > New token (input hidden)" -ForegroundColor Cyan
$UnleashToken = Read-Secret 'Unleash token'

$UH = @{ Authorization = $UnleashToken; Accept = 'application/json' }
$projects = Invoke-RestMethod -Uri "$UnleashUrl/api/admin/projects" -Headers $UH
Write-Host ("   OK: Unleash reachable, projects: " + (($projects.projects | ForEach-Object { $_.id }) -join ', ')) -ForegroundColor Green

Write-Host "`n3/3 GitHub fine-grained token: only repo unleash-flag-sync-poc, Contents = Read and write (input hidden)" -ForegroundColor Cyan
$GhPat = Read-Secret 'GitHub token'

# --- GitHub secrets for the workflow (values piped on stdin, not on the command line)
$UnleashUrl | gh secret set UNLEASH_URL -R $Repo
$UnleashToken | gh secret set UNLEASH_API_TOKEN -R $Repo
Write-Host "   OK: GitHub secrets UNLEASH_URL and UNLEASH_API_TOKEN set" -ForegroundColor Green

# --- Check the GitHub token works for repository_dispatch (this also starts a first sync run)
$GH = @{ Authorization = "Bearer $GhPat"; Accept = 'application/vnd.github+json'; 'X-GitHub-Api-Version' = '2022-11-28'; 'User-Agent' = 'unleash-webhook' }
$testBody = '{"event_type":"unleash-flag-changed","client_payload":{"type":"setup-test","by":"setup-poc.ps1"}}'
Invoke-RestMethod -Method Post -Uri "https://api.github.com/repos/$Repo/dispatches" -Headers $GH -Body $testBody -ContentType 'application/json' | Out-Null
Write-Host "   OK: GitHub token can trigger the workflow (first sync run started)" -ForegroundColor Green

# --- Unleash webhook integration (created, or updated if it already exists)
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
$customHeaders = '{"Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "unleash-webhook"}'
$description = 'Sync flag changes to GitHub PR (unleash-flag-sync-poc)'
$addon = @{
    provider    = 'webhook'
    enabled     = $true
    description = $description
    parameters  = @{
        url           = "https://api.github.com/repos/$Repo/dispatches"
        contentType   = 'application/json'
        authorization = "Bearer $GhPat"
        customHeaders = $customHeaders
        bodyTemplate  = $bodyTemplate
    }
    events      = @(
        # The Webhook integration rejects feature-type-updated, feature-deleted and
        # feature-environment-variants-updated; the nightly run catches those changes.
        'feature-created', 'feature-updated', 'feature-metadata-updated',
        'feature-project-change', 'feature-archived', 'feature-revived',
        'feature-stale-on', 'feature-stale-off',
        'feature-environment-enabled', 'feature-environment-disabled',
        'feature-strategy-add', 'feature-strategy-update', 'feature-strategy-remove',
        'feature-variants-updated'
    )
    projects     = @()
    environments = @()
}
$json = $addon | ConvertTo-Json -Depth 5
$existing = (Invoke-RestMethod -Uri "$UnleashUrl/api/admin/addons" -Headers $UH).addons | Where-Object { $_.description -eq $description } | Select-Object -First 1
if ($existing) {
    Invoke-RestMethod -Method Put -Uri "$UnleashUrl/api/admin/addons/$($existing.id)" -Headers $UH -Body $json -ContentType 'application/json' | Out-Null
    Write-Host "   OK: Unleash webhook updated (id $($existing.id))" -ForegroundColor Green
} else {
    $created = Invoke-RestMethod -Method Post -Uri "$UnleashUrl/api/admin/addons" -Headers $UH -Body $json -ContentType 'application/json'
    Write-Host "   OK: Unleash webhook created (id $($created.id))" -ForegroundColor Green
}

Write-Host "`nAll set. Watch: https://github.com/$Repo/actions" -ForegroundColor Cyan
