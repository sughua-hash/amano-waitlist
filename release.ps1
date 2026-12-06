# 사용법: .\release.ps1 1.2.0  (태그 v1.2.0 을 푸시하면 GitHub Actions 가 APK 를 빌드해 릴리스로 올립니다)
param([Parameter(Mandatory=$true)][string]$Version)
$Version = $Version.TrimStart("v")
git add -A
git commit -m "release v$Version" 2>$null
git tag "v$Version"
git push origin HEAD
git push origin "v$Version"
Write-Host "태그 v$Version 푸시 완료. GitHub Actions 에서 빌드가 끝나면 앱이 자동으로 새 버전을 감지합니다."
