# SR 처리 대장을 만든다. `SR` 라벨이 붙은 Issue와 그 Issue를 닫은 PR을 읽어 md·csv로 쓴다.
# 사용: powershell -ExecutionPolicy Bypass -File .\scripts\sr-report.ps1 [-OutDir build\sr-report] [-Since 2026-12-01]
# 필요: gh CLI 로그인. PR 본문의 「## 처리 내용」·「## 테스트 결과」 첫 줄을 대장에 싣는다(.github/pull_request_template.md).
# 이 파일은 UTF-8 BOM으로 저장한다. Windows PowerShell 5.1은 BOM이 없으면 한글을 깨뜨려 읽는다.
param(
    [string]$OutDir = "build\sr-report",
    [string]$Since = ""
)
$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [Text.Encoding]::UTF8

function Get-Section([string]$body, [string]$name) {
    if (-not $body) { return "" }
    # 패턴은 작은따옴표로 잇는다. 큰따옴표 안의 $(...)는 PowerShell이 명령으로 실행한다.
    $m = [regex]::Match($body, '(?ms)^#{2,3}\s*' + [regex]::Escape($name) + '\s*$(.*?)(?=^#{2,3}\s|\z)')
    if (-not $m.Success) { return "" }
    $text = [regex]::Replace($m.Groups[1].Value, "(?s)<!--.*?-->", "")
    foreach ($line in $text -split "`r?`n") {
        $t = $line.Trim().TrimStart("-", "*", " ")
        if ($t) { return $t }
    }
    return ""
}

function Format-Day($iso) {
    if (-not $iso) { return "" }
    return ([DateTime]::Parse($iso).ToUniversalTime().AddHours(9)).ToString("yyyy-MM-dd")
}

$issues = gh issue list --label SR --state all --limit 1000 `
    --json number,title,body,labels,createdAt,closedAt,state,closedByPullRequestsReferences | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw "gh issue list 실패" }

$rows = foreach ($i in ($issues | Sort-Object number)) {
    $type = ($i.labels | Where-Object { $_.name -like "유형:*" } | Select-Object -First 1).name
    $prs = @($i.closedByPullRequestsReferences)
    $summary = ""; $test = ""; $prRef = ""
    $opened = Format-Day $i.createdAt; $closed = Format-Day $i.closedAt
    $legacy = [bool]($i.labels | Where-Object { $_.name -eq "이관" })
    if ($legacy) {
        # 이관 SR은 PR이 없다. 날짜·처리 내용·확인·커밋을 Issue 본문에서 읽는다.
        $period = (Get-Section $i.body "실제 기간") -split "~"
        if ($period.Count -ge 1 -and $period[0].Trim()) { $opened = $period[0].Trim() }
        $closed = if ($period.Count -ge 2) { $period[1].Trim() } else { $opened }
        $summary = Get-Section $i.body "처리 내용"
        $test = Get-Section $i.body "확인"
        $prRef = Get-Section $i.body "커밋"
    } elseif ($prs.Count -gt 0 -and $prs[0].number) {
        $pr = gh pr view $prs[0].number --json number,body,mergeCommit | ConvertFrom-Json
        $summary = Get-Section $pr.body "처리 내용"
        $test = Get-Section $pr.body "테스트 결과"
        $sha = if ($pr.mergeCommit) { $pr.mergeCommit.oid.Substring(0, 7) } else { "" }
        $prRef = "PR #$($pr.number) $sha".Trim()
    }
    [pscustomobject]@{
        "SR번호"   = "SR-$($i.number)"
        "유형"     = if ($type) { $type -replace "^유형:", "" } else { "" }
        "제목"     = $i.title -replace "^\[SR\]\s*", ""
        "요청일"   = $opened
        "완료일"   = $closed
        "처리 내용" = $summary
        "PR·커밋"  = $prRef
        "테스트 결과" = $test
        "상태"     = if ($i.state -ne "CLOSED") { "진행" } elseif ($legacy) { "완료(이관)" } else { "완료" }
    }
}
$rows = @($rows | Where-Object { -not $Since -or $_."요청일" -ge $Since } | Sort-Object "요청일", { [int]($_."SR번호" -replace '\D', '') })

New-Item -ItemType Directory -Force $OutDir | Out-Null
$csv = Join-Path $OutDir "SR_LIST.csv"
$md = Join-Path $OutDir "SR_LIST.md"
# 엑셀이 한글을 바로 읽도록 csv는 BOM을 붙인다(5.1의 UTF8 인코딩은 BOM을 붙인다).
$rows | Export-Csv -Path $csv -NoTypeInformation -Encoding UTF8

$cols = "SR번호", "유형", "제목", "요청일", "완료일", "처리 내용", "PR·커밋", "테스트 결과", "상태"
# 배열 안에서는 쉼표가 +보다 먼저 묶이므로 표 머리는 따로 만든다.
$head = "| " + ($cols -join " | ") + " |"
$rule = "|" + ("---|" * $cols.Count)
$lines = @("# SR 처리 대장", "", "만든 날: $((Get-Date).ToString('yyyy-MM-dd')) / 건수: $($rows.Count)", "", $head, $rule)
foreach ($r in $rows) {
    $cells = foreach ($c in $cols) { ([string]$r.$c) -replace "\|", "\|" }
    $lines += "| " + ($cells -join " | ") + " |"
}
[IO.File]::WriteAllText((Resolve-Path $OutDir).Path + "\SR_LIST.md", ($lines -join "`n") + "`n", (New-Object Text.UTF8Encoding $false))
Write-Output "SR $($rows.Count)건 -> $md, $csv"
