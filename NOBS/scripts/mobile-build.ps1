<#
.SYNOPSIS
  本机受限网络下的 Android 构建脚本（离线仓库映射 + 独立 Gradle Home）。

.DESCRIPTION
  本机 dl.google.com / Maven 直连被拦截，且沙箱不允许写 %USERPROFILE%\.gradle 与 %USERPROFILE%\.kotlin。
  这个脚本做三件事，全部落在临时目录，不污染版本库：

  1. 把已有 Gradle 依赖缓存复制成本地 Maven 仓库（m2vault）；
  2. 生成 local-vault.gradle（init script，指向 m2vault）；
  3. 用独立的 -g（Gradle Home）跑构建，避免写 ~/.gradle。

  前提：依赖必须已经在 ~/.gradle/caches/modules-2 里（即之前联网构建过一次）。
  联网环境（CI）直接 `gradlew assembleRelease` 即可，不需要本脚本。

.EXAMPLE
  pwsh scripts/mobile-build.ps1            # 默认 assembleDebug + 单元测试
  pwsh scripts/mobile-build.ps1 -Task assembleRelease
#>
param(
    [string]$Task = 'testDebugUnitTest assembleDebug',
    [switch]$RefreshVault
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$mobile = Join-Path $repoRoot 'OBS_Helper.Mobile'
$gradleHome = Join-Path $env:TEMP 'gradle-home'
$vault = Join-Path $env:TEMP 'm2vault'
$source = Join-Path $env:USERPROFILE '.gradle\caches\modules-2\files-2.1'

if (-not (Test-Path $source)) { throw "找不到 Gradle 依赖缓存：$source（先在联网环境构建一次）" }

if ($RefreshVault -or -not (Test-Path (Join-Path $vault 'com'))) {
    Write-Host "重建本地 Maven 仓库：$vault"
    if (Test-Path $vault) { Remove-Item $vault -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $vault | Out-Null
    $copied = 0
    Get-ChildItem $source -Recurse -File | ForEach-Object {
        $path = $_.FullName
        $rel = $path.Substring($source.Length + 1)
        $parts = $rel -split '\\'
        if ($parts.Length -lt 5) { return }
        $group = $parts[0].Replace('.', '\')
        $artifact = $parts[1]
        $version = $parts[2]
        $name = $parts[-1]
        $dir = Join-Path $vault ($group + '\' + $artifact + '\' + $version)
        New-Item -ItemType Directory -Force -Path $dir | Out-Null
        $target = Join-Path $dir $name
        if (-not (Test-Path $target)) { Copy-Item $path $target -Force; $copied++ }
        # Gradle 的 .module 引用的文件名可能不是 <artifact>-<version>.*，补一份规范名，POM 回退时也能找到。
        if ($name -match '\.(aar|jar)$') {
            $canonical = Join-Path $dir ($artifact + '-' + $version + [System.IO.Path]::GetExtension($name))
            if (-not (Test-Path $canonical)) { Copy-Item $path $canonical -Force }
        }
    }
    Write-Host "已复制 $copied 个文件"
}

$init = Join-Path $mobile 'local-vault.gradle'
$vaultUrl = $vault.Replace('\', '/')
@"
// 由 scripts/mobile-build.ps1 生成，不进版本库。
settingsEvaluated { settings ->
    settings.pluginManagement.repositories.clear()
    settings.pluginManagement.repositories { maven { url 'file:///$vaultUrl' } }
    settings.dependencyResolutionManagement.repositories.clear()
    settings.dependencyResolutionManagement.repositories { maven { url 'file:///$vaultUrl' } }
}
"@ | Set-Content -Path $init -Encoding UTF8

New-Item -ItemType Directory -Force -Path $gradleHome | Out-Null
$wrapperDists = Join-Path $env:USERPROFILE '.gradle\wrapper\dists'
$gradleBat = Get-ChildItem $wrapperDists -Recurse -Filter gradle.bat -ErrorAction SilentlyContinue |
    Where-Object { $_.FullName -match 'gradle-8\.13' } | Select-Object -First 1

Push-Location $mobile
try {
    if ($gradleBat) {
        & $gradleBat.FullName -g $gradleHome --offline --console=plain --init-script $init $Task
    } else {
        & '.\gradlew.bat' -g $gradleHome --offline --console=plain --init-script $init $Task
    }
    if ($LASTEXITCODE -ne 0) { throw "构建失败（exit $LASTEXITCODE）" }
} finally {
    Pop-Location
}

Get-ChildItem (Join-Path $mobile 'app\build\outputs\apk') -Recurse -Filter *.apk -ErrorAction SilentlyContinue |
    ForEach-Object { Write-Host ("{0}  {1:N2} MB" -f $_.Name, ($_.Length / 1MB)) }
