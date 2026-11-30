$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
& .\mvnw.cmd -q -DskipTests compile
if ($LASTEXITCODE -ne 0) { throw 'Production compile failed' }
& .\mvnw.cmd -q dependency:build-classpath '-Dmdep.outputFile=target/feature-test-classpath.txt'
if ($LASTEXITCODE -ne 0) { throw 'Classpath resolution failed' }
$featureClasspath = (Get-Content -Raw target/feature-test-classpath.txt).Trim()
$featureTests = @(
 'src/test/java/com/dat/ai_receptionist_web/config/ActivityFeatureFilterTest.java',
 'src/test/java/com/dat/ai_receptionist_web/service/Security/ActivityFeatureFlagServiceTest.java',
 'src/test/java/com/dat/ai_receptionist_web/service/Security/ActivityFeatureFlagIntegrationTest.java',
 'src/test/java/com/dat/ai_receptionist_web/controller/Security/ActivityFeatureFlagControllerTest.java'
)
& javac -proc:none -cp "target/classes;$featureClasspath" -d target/test-classes @featureTests
if ($LASTEXITCODE -ne 0) { throw 'Feature test compile failed' }
& .\mvnw.cmd -q surefire:test '-Dtest=ActivityFeatureFilterTest,ActivityFeatureFlagServiceTest,ActivityFeatureFlagControllerTest,ActivityFeatureFlagIntegrationTest'
if ($LASTEXITCODE -ne 0) { throw 'Feature tests failed' }
