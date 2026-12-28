<#
  Creates a SEPARATE development database and a RESTRICTED MySQL user.
  - Does not touch the existing database (discharge_db) or any other schema.
  - You type the MySQL root password only into the mysql client's own prompt;
    this script and the AI assistant never see it.
  - The new user only has rights on the new database (no GRANT OPTION, no global rights).

  Usage (PowerShell, from the repo root):
      .\scripts\db\create-dev-db.ps1
      .\scripts\db\create-dev-db.ps1 -Database discharge_research_dev -User discharge_dev -SetUserEnv
#>
param(
    [string]$Database = "discharge_research_dev",
    [string]$User     = "discharge_dev",
    [string]$DbHost   = "localhost",
    [int]$Port        = 3306,
    [string]$AdminUser = "root",
    [switch]$SetUserEnv
)

$ErrorActionPreference = "Stop"

if ($Database -notmatch '^[A-Za-z0-9_]+$') { throw "Database name may contain only letters, digits and underscore." }
if ($User     -notmatch '^[A-Za-z0-9_]+$') { throw "User name may contain only letters, digits and underscore." }
if ($Database -eq "discharge_db") { throw "Refusing to use the existing database 'discharge_db'. Choose a new name." }

# 1) Choose a password for the NEW dev user (not the root password).
$sec1 = Read-Host "Choose a password for MySQL user '$User' (new, dev only)" -AsSecureString
$sec2 = Read-Host "Repeat password" -AsSecureString
$p1 = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec1))
$p2 = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec2))
if ($p1 -ne $p2) { throw "Passwords do not match." }
if ($p1.Length -lt 12) { throw "Use at least 12 characters." }
if ($p1 -match "['\\`"]") { throw "Avoid quotes and backslashes in the password (keeps the SQL safe)." }

# 2) Write the SQL to a temp file, run it through mysql (mysql prompts for the admin password itself), then delete it.
$sqlFile = Join-Path $env:TEMP ("create_dev_db_{0}.sql" -f ([guid]::NewGuid().ToString("N")))
$sql = @"
CREATE DATABASE IF NOT EXISTS ``$Database`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS '$User'@'localhost' IDENTIFIED BY '$p1';
ALTER USER '$User'@'localhost' IDENTIFIED BY '$p1';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, DROP, REFERENCES ON ``$Database``.* TO '$User'@'localhost';
FLUSH PRIVILEGES;
SHOW GRANTS FOR '$User'@'localhost';
"@
try {
    [IO.File]::WriteAllText($sqlFile, $sql, (New-Object Text.UTF8Encoding $false))
    Write-Host "`nmysql will now ask for the password of '$AdminUser' - type it there." -ForegroundColor Yellow
    $src = $sqlFile.Replace('\', '/')
    & mysql -h $DbHost -P $Port -u $AdminUser -p --execute="source $src"
    if ($LASTEXITCODE -ne 0) { throw "mysql exited with code $LASTEXITCODE" }
}
finally {
    if (Test-Path $sqlFile) { Remove-Item $sqlFile -Force }
}

$url = "jdbc:mysql://${DbHost}:${Port}/${Database}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"

if ($SetUserEnv) {
    [Environment]::SetEnvironmentVariable("DB_URL", $url, "User")
    [Environment]::SetEnvironmentVariable("DB_USERNAME", $User, "User")
    [Environment]::SetEnvironmentVariable("DB_PASSWORD", $p1, "User")
    Write-Host "`nSaved DB_URL / DB_USERNAME / DB_PASSWORD as USER environment variables (open a NEW terminal to use them)." -ForegroundColor Green
    Write-Host "Note: user-level env vars are stored unencrypted in your Windows profile; fine for local dev only."
} else {
    Write-Host "`nFor this PowerShell session only:" -ForegroundColor Green
    Write-Host "  `$env:DB_URL      = '$url'"
    Write-Host "  `$env:DB_USERNAME = '$User'"
    Write-Host "  `$env:DB_PASSWORD = '<the password you just chose>'"
}
Write-Host "`nVerify (as the new user):  mysql -u $User -p -e `"SHOW DATABASES;`" ; expect only information_schema and $Database."
