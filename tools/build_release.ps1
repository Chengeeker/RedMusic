param([string]$GradleExecutable = (Join-Path $PSScriptRoot '..\compose\gradlew.bat'))
$ErrorActionPreference = 'Stop'
& (Join-Path $PSScriptRoot '..\compose\build_release.ps1') -GradleExecutable $GradleExecutable
