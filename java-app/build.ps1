# ParkSense build script for Windows PowerShell. Needs JDK 11 or newer.
#   .\build.ps1          compile and package out\parksense.jar
#   .\build.ps1 test     compile and run the self-test suite
#   .\build.ps1 run      build, then start the GUI (extra args are passed on, e.g. --sim)
param([string]$Task = "build", [Parameter(ValueFromRemainingArguments = $true)][string[]]$AppArgs)

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$bin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin" } else { "" }
$javac = if ($bin) { Join-Path $bin "javac.exe" } else { "javac" }
$java  = if ($bin) { Join-Path $bin "java.exe" }  else { "java" }
$jar   = if ($bin) { Join-Path $bin "jar.exe" }   else { "jar" }
if (-not (Get-Command $javac -ErrorAction SilentlyContinue)) {
    throw "javac not found. Install JDK 17 (e.g. Eclipse Temurin) or set JAVA_HOME."
}

$lib = "lib\jSerialComm-2.11.0.jar"
Remove-Item -Recurse -Force out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force out\classes, out\test-classes | Out-Null

$main = Get-ChildItem -Recurse src\main\java -Filter *.java | ForEach-Object FullName
& $javac --release 11 -encoding UTF-8 -Xlint:all -cp $lib -d out\classes $main
if ($LASTEXITCODE -ne 0) { throw "Compilation failed." }
Copy-Item -Recurse -Force src\main\resources\* out\classes\   # e.g. the wokwi.com bridge script
Copy-Item -Recurse -Force src\mainesources\* out\classes\   # e.g. the wokwi.com bridge script

"Main-Class: parksense.App`r`nClass-Path: lib/jSerialComm-2.11.0.jar`r`n" | Out-File -Encoding ascii out\manifest.txt
& $jar --create --file out\parksense.jar --manifest out\manifest.txt -C out\classes .
New-Item -ItemType Directory -Force out\lib | Out-Null
Copy-Item $lib out\lib\
Write-Host "Built out\parksense.jar"

if ($Task -eq "test") {
    $tests = Get-ChildItem -Recurse src\test\java -Filter *.java | ForEach-Object FullName
    & $javac --release 11 -encoding UTF-8 -cp "out\classes;$lib" -d out\test-classes $tests
    if ($LASTEXITCODE -ne 0) { throw "Test compilation failed." }
    & $java -cp "out\classes;out\test-classes;$lib" parksense.SelfTest
    exit $LASTEXITCODE
}
if ($Task -eq "run") {
    & $java -jar out\parksense.jar @AppArgs
}
