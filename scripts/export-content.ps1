# 로컬 DB의 문서·문제·코스를 운영 DB에 처음 한 번 넣을 SQL 파일로 뽑는다. 넣는 순서는 docs/35.
# 사용: powershell -ExecutionPolicy Bypass -File .\scripts\export-content.ps1 [-Out backup\content.sql]
# 이 파일은 UTF-8 BOM으로 저장한다. Windows PowerShell 5.1은 BOM이 없으면 한글을 깨뜨려 읽는다.
param(
    [string]$Out = "backup\content.sql",
    [string]$MysqlBin = "C:\Program Files\MySQL\MySQL Server 8.0\bin"
)
$ErrorActionPreference = "Stop"

# 옮길 표만 적는다. 새 표는 여기 적기 전에는 나가지 않으므로 회원 정보가 딸려 가지 않는다.
$tables = "domain_setting", "topic_queue", "topic_link", "station_open", "tag", "document", "document_tag",
    "domain_course_order", "problem", "choice", "problem_tag", "learning_path", "learning_path_step"

$password = $env:DB_PASSWORD
if (-not $password) { $password = "csquiz1234" }   # docker-compose.yml의 로컬 값
$env:MYSQL_PWD = $password

New-Item -ItemType Directory -Force (Split-Path $Out) | Out-Null
$dump = [IO.Path]::GetTempFileName()
try {
    # 표 잠금과 키 끄기는 뺀다. 둘 다 트랜잭션을 중간에 끝내서, 실패했을 때 되돌릴 수 없게 된다.
    & "$MysqlBin\mysqldump.exe" -ucsquiz "--result-file=$dump" --default-character-set=utf8mb4 --single-transaction `
        --no-create-info --complete-insert --skip-triggers --no-tablespaces --skip-add-locks --skip-disable-keys csquiz $tables
    if ($LASTEXITCODE -ne 0) { throw "mysqldump 실패 (종료 코드 $LASTEXITCODE)" }

    # 앱이 처음 뜰 때 스스로 채우는 두 표만 비운다. 나머지가 이미 있으면 번호가 겹쳐 멈추고 전부 되돌아간다.
    $sql = "SET FOREIGN_KEY_CHECKS=0;`nSTART TRANSACTION;`nDELETE FROM domain_setting;`nDELETE FROM station_open;`n" +
        [IO.File]::ReadAllText($dump) + "`nCOMMIT;`n"
    $path = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Out)
    [IO.File]::WriteAllText($path, $sql, (New-Object Text.UTF8Encoding $false))
    "{0} ({1:N1} MB, 표 {2}개)" -f $path, ((Get-Item $path).Length / 1MB), $tables.Count
}
finally {
    Remove-Item $dump
    Remove-Item Env:MYSQL_PWD
}
