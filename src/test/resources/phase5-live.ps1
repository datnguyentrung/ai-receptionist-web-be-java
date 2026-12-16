param([guid]$Tenant = '00000000-0000-4000-8000-000000000001')
$ErrorActionPreference = 'Stop'
$pass = [guid]::NewGuid().ToString('N')
$student = '097' + (Get-Random -Minimum 1000000 -Maximum 9999999)
$coach = '088' + (Get-Random -Minimum 1000000 -Maximum 9999999)
$env:PGCONNECT_TIMEOUT = 3
$session = & 'C:/Program Files/PostgreSQL/17/bin/psql.exe' -h 127.0.0.1 -p 55436 -U postgres -d taeklink_v7_test_phase5 -XqAt -v student=$student -v coach=$coach -v password=$pass -v tenant=$Tenant -f "$PSScriptRoot/phase5-live.sql"
if ($LASTEXITCODE -ne 0) { throw 'Test fixture insertion failed' }
@{student=$student;coach=$coach;password=$pass;session=$session} | ConvertTo-Json | Set-Content "$PSScriptRoot/../../../target/phase5-local.json" -Encoding utf8

