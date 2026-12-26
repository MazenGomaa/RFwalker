# Runs Gradle with the full output in build/gradle-last.log and prints only a short summary:
# compiler errors, failures, the BUILD line, test totals per module and failed test names.
# Usage: powershell -NoProfile -File tools/gradle-quiet.ps1 test :app:assembleRelease
$root = Split-Path $PSScriptRoot -Parent
$log = Join-Path $root 'build\gradle-last.log'
New-Item -ItemType Directory -Force (Split-Path $log) | Out-Null
$start = Get-Date

cmd /c "cd /d `"$root`" && .\gradlew.bat --console=plain $($args -join ' ') > `"$log`" 2>&1"
$code = $LASTEXITCODE

$pattern = '^e: |error:|FAILED|What went wrong|^> (?!Task|Run |Get more help|For more)|BUILD (SUCCESSFUL|FAILED)|Lint found'
$lines = @(Get-Content $log)
$shown = 0
for ($i = 0; $i -lt $lines.Count -and $shown -lt 40; $i++) {
    if ($lines[$i] -match $pattern) { $lines[$i]; $shown++ }
    if ($lines[$i] -match 'What went wrong' -and $i + 1 -lt $lines.Count) { $lines[$i + 1]; $shown++ }
}

# Test totals from the JUnit XML files this run wrote.
$xml = Get-ChildItem -Path $root -Recurse -Filter 'TEST-*.xml' -ErrorAction SilentlyContinue |
    Where-Object { $_.FullName -match '\\build\\' -and $_.LastWriteTime -ge $start }
foreach ($group in ($xml | Group-Object { ($_.FullName.Substring($root.Length + 1) -split '\\')[0] })) {
    $tests = 0; $failed = 0; $skipped = 0
    foreach ($f in $group.Group) {
        $s = ([xml](Get-Content -Raw $f.FullName)).testsuite
        $tests += [int]$s.tests; $failed += [int]$s.failures + [int]$s.errors; $skipped += [int]$s.skipped
        foreach ($c in $s.testcase) { if ($c.failure -or $c.error) { "  FAILED TEST: $($c.classname).$($c.name)" } }
    }
    "Tests $($group.Name): $tests run, $failed failed, $skipped skipped"
}
"Exit code $code. Full log: $log"
exit $code
