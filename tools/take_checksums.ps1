# Commits the checksums CI wrote for a pull request's libraries to that pull request (#872,
# docs/dependency-checksums.md). For a Dependabot PR and for one of your own:
#   pwsh tools/take_checksums.ps1 925
# It works in a folder of its own: your branch and your open files stay as they are.
param([Parameter(Mandatory)][int]$PullRequest)
$ErrorActionPreference = 'Stop'

function Invoke-Checked([string]$Program, [string[]]$Arguments) {
    $output = & $Program @Arguments
    if ($LASTEXITCODE) { throw "$Program $($Arguments -join ' ') failed" }
    $output
}

$pr = Invoke-Checked gh @('pr', 'view', $PullRequest, '--json', 'headRefName,headRefOid,isCrossRepository,state') | ConvertFrom-Json
if ($pr.state -ne 'OPEN') { throw "PR $PullRequest is not open" }
if ($pr.isCrossRepository) { throw "PR $PullRequest comes from a fork: its author has to commit the file" }
$run = Invoke-Checked gh @('run', 'list', '--workflow', 'dependency-checksums.yml', '--commit', $pr.headRefOid,
    '--limit', '1', '--json', 'databaseId,status,url') | ConvertFrom-Json | Select-Object -First 1
if (-not $run) {
    throw "No run of Dependency checksums for this commit. Start one: gh workflow run dependency-checksums.yml --ref $($pr.headRefName)"
}
if ($run.status -ne 'completed') { throw "The run has not ended yet: $($run.url)" }

$folder = Join-Path ([IO.Path]::GetTempPath()) "checksums-$PullRequest-$([guid]::NewGuid().ToString('N'))"
# A run that broke before its list was whole has no list: then this fails, and nothing is committed.
Invoke-Checked gh @('run', 'download', $run.databaseId, '--name', 'verification-metadata', '--dir', "$folder-new")
Invoke-Checked git @('fetch', '--quiet', 'origin', $pr.headRefOid)
Invoke-Checked git @('worktree', 'add', '--quiet', '--detach', $folder, $pr.headRefOid)
try {
    Copy-Item "$folder-new/verification-metadata.xml" "$folder/gradle/verification-metadata.xml"
    if (-not (Invoke-Checked git @('-C', $folder, 'status', '--porcelain'))) { "The checksums are there already."; return }
    Invoke-Checked git @('-C', $folder, 'add', 'gradle/verification-metadata.xml')
    Invoke-Checked git @('-C', $folder, 'commit', '--quiet', '-m', 'chore(deps): checksums of the changed libraries')
    Invoke-Checked git @('-C', $folder, 'show', '--stat', '--format=%h %s')
    # Refused when the branch has moved on meanwhile.
    Invoke-Checked git @('-C', $folder, 'push', '--quiet', 'origin', "HEAD:refs/heads/$($pr.headRefName)")
    "Pushed to $($pr.headRefName). Read the change in the PR before you merge it."
} finally {
    git worktree remove --force $folder
    Remove-Item -Recurse -Force "$folder-new"
}
