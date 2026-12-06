# Builds a new version and publishes it as a GitHub release.
# The app on the phone finds it the next time it is opened and updates itself.
#   powershell -ExecutionPolicy Bypass -File publish.ps1 "What changed"
param([string]$Notes = "Update")
$ErrorActionPreference = "Stop"
$Repo = "mohadmasri/calls-to-whatsapp"
$T = "C:\Users\masri\android-tools"
$env:JAVA_HOME = "$T\jdk"; $env:ANDROID_HOME = "$T\sdk"
Set-Location $PSScriptRoot

# 1. bump the version
$gradle = "app\build.gradle"
$text = Get-Content $gradle -Raw
$code = [int]([regex]::Match($text, 'def appVersion = (\d+)').Groups[1].Value) + 1
$text = $text -replace 'def appVersion = \d+', "def appVersion = $code"
[IO.File]::WriteAllText((Resolve-Path $gradle), $text)
$name = "1.$code"
Write-Host "Building version $name ($code)..."

# 2. build the signed APK
& "$T\gradle-8.7\bin\gradle.bat" assembleRelease --no-daemon -q
if ($LASTEXITCODE -ne 0) { throw "Build failed" }
New-Item -ItemType Directory -Force release | Out-Null
Copy-Item app\build\outputs\apk\release\app-release.apk release\CallsToWhatsApp.apk -Force
$json = @{ versionCode = $code; versionName = $name; notes = $Notes } | ConvertTo-Json
[IO.File]::WriteAllText((Join-Path $PSScriptRoot "release\version.json"), $json)   # no BOM: the app's JSON parser rejects it

# 3. commit and push the code
git add -A
git commit -q -m "v${name}: $Notes"
git push -q origin HEAD:main
if ($LASTEXITCODE -ne 0) { throw "git push failed" }

# 4. create the release and upload the two files (uses git's saved GitHub login)
$req = Join-Path $env:TEMP "gh-cred-req.txt"
[IO.File]::WriteAllText($req, "protocol=https`nhost=github.com`n`n")   # plain file: PowerShell 5 pipes break git's parser
$cred = cmd /c "git credential fill < `"$req`""
Remove-Item $req
$token = ($cred | Where-Object { $_ -like "password=*" }) -replace '^password=', ''
$h = @{ Authorization = "Bearer $token"; Accept = "application/vnd.github+json" }
$body = @{ tag_name = "v$code"; name = "v$name"; body = $Notes; make_latest = "true" } | ConvertTo-Json
$rel = Invoke-RestMethod -Method Post -Uri "https://api.github.com/repos/$Repo/releases" -Headers $h -Body $body -ContentType "application/json"
$up = $rel.upload_url -replace '\{.*\}', ''
foreach ($f in @("CallsToWhatsApp.apk", "version.json")) {
    $type = if ($f -like "*.apk") { "application/vnd.android.package-archive" } else { "application/json" }
    Invoke-RestMethod -Method Post -Uri "${up}?name=$f" -Headers $h -InFile "release\$f" -ContentType $type | Out-Null
}
Write-Host "Published v$name - the phone updates next time the app is opened."
