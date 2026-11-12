param([string]$GradleExecutable = (Join-Path $PSScriptRoot '..\gradlew.bat'))
$ErrorActionPreference = 'Stop'
& (Join-Path $PSScriptRoot '..\build_release.ps1') -GradleExecutable $GradleExecutable
