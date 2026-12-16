param([switch]$Check,[switch]$Standard)
$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot '..')
$env:JAVA_HOME = 'D:\Tools\openjdk-26.0.2'
$env:Path = "$PWD\target\pg17\bin;" + $env:Path
$env:PGHOST='127.0.0.1'
$env:PGPORT='55436'
$env:PGUSER='postgres'
$env:PGDATABASE='taeklink_v7_test_phase5'

if ($Check) {
    $env:PHASE5_UPGRADE_DB = 'taeklink_v7_test_upgrade_' + [guid]::NewGuid().ToString('N')
    createdb $env:PHASE5_UPGRADE_DB
    if ($LASTEXITCODE) { throw "Cannot create disposable upgrade DB" }
    $env:V7_TEST_DATABASE_URL = "jdbc:postgresql://127.0.0.1:55436/taeklink_v7_test_phase5"
    $env:V7_TEST_DATABASE_USER = $env:PGUSER
    .\mvnw.cmd -q "-Dtest=V7Mission*PostgresIntegrationTest" test
    exit $LASTEXITCODE
}
$env:TAEKLINK_GAME_V7_EXPERIMENTAL_ACCEPTANCEENABLED="true"
$env:SPRING_JPA_HIBERNATE_DDL_AUTO="validate"
$env:SPRING_DATA_REDIS_HOST=$env:SPRING_RABBITMQ_HOST=$env:SPRING_MAIL_HOST="127.0.0.1"
$env:SPRING_RABBITMQ_LISTENER_SIMPLE_AUTO_STARTUP="false"
$env:FIREBASE_ENABLED="false"
$env:SPRING_CONFIG_LOCATION="file:./target/phase5.yml"
Get-Content src/main/resources/application.yml | Where-Object { $_ -notmatch 'optional:file:.env|^  config:$' } | Set-Content target/phase5.yml
$env:SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:55436/taeklink_v7_test_phase5"
$env:SPRING_DATASOURCE_USERNAME="phase5_app"
$env:SPRING_DATASOURCE_PASSWORD=([guid]::NewGuid().ToString("N"))
$env:SPRING_FLYWAY_URL=$env:SPRING_DATASOURCE_URL
$env:SPRING_FLYWAY_USER="postgres"
$env:SPRING_FLYWAY_PASSWORD=([guid]::NewGuid().ToString("N"))
$env:SPRING_FLYWAY_ENABLED="true"
$env:SERVER_ADDRESS="127.0.0.1"
$env:PORT="18085";if (!$env:PHASE5_JWT) { throw "Set PHASE5_JWT to a base64-encoded 64-byte test secret" }
$env:JWT_BASE64_SECRET=$env:PHASE5_JWT
$env:JWT_ACCESS_TOKEN_VALIDITY_IN_SECONDS="7200"
$env:JWT_REFRESH_TOKEN_VALIDITY_IN_SECONDS="7200"
$env:BYTESCALE_ACCOUNT_ID=$env:BYTESCALE_API_KEY=$env:FACEBOOK_APP_ID=$env:FACEBOOK_APP_SECRET=([guid]::NewGuid().ToString("N"))
$env:SPRING_DATA_REDIS_PORT="56379"
$env:SPRING_RABBITMQ_PORT="55672"
if ($Standard) { .\mvnw.cmd -q spring-boot:run "-Dspring-boot.run.jvmArguments=-Duser.timezone=Asia/Ho_Chi_Minh"; exit $LASTEXITCODE }
$xml=[xml](Get-Content (Get-ChildItem target/surefire-reports/TEST-*V7*.xml | Select-Object -First 1).FullName -Raw)
$cp=($xml.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
$cp=$cp -replace '^[^;]+;',''
@('-cp',('"'+$cp.Replace('\','/')+'"'),'scripts/Phase5Acceptance.java') | Set-Content target/args5
& "$env:JAVA_HOME\bin\java.exe" '-XX:TieredStopAtLevel=1' '@target/args5'


