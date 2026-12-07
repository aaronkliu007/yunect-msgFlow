$ErrorActionPreference='Stop'
& mvn -q -Pworkflow -pl msgflow-app -am '-Dtest=OpenApiHandoffHarnessTest' '-Dsurefire.failIfNoSpecifiedTests=false' '-Dmsgflow.open-api-harness=true' test
if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
