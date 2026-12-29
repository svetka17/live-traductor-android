#requires -Version 5.1
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repo = 'svetka17/live-traductor-android'
$env:GH_HOST = 'github.com'
if ($env:CI) { throw 'Запускайте только на личном компьютере.' }
if ($env:GH_TOKEN -or $env:GITHUB_TOKEN) {
    throw 'Обнаружен токен в окружении. Для настройки откройте обычное окно без переменных GH_TOKEN и GITHUB_TOKEN.'
}

function Find-Program([string]$name) {
    $cmd = Get-Command $name -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cmd) { return $cmd.Source }
    if ($env:OS -eq 'Windows_NT') {
        if ($name -eq 'gh') {
            $candidate = Join-Path $env:ProgramFiles 'GitHub CLI\gh.exe'
            if (Test-Path -LiteralPath $candidate) { return $candidate }
        } else {
            $jdk = Get-ChildItem "$env:ProgramFiles\Microsoft\jdk-21*\bin\keytool.exe" -ErrorAction SilentlyContinue | Select-Object -First 1
            if ($jdk) { return $jdk.FullName }
        }
    }
}

function Require-Program([string]$name, [string]$package) {
    $exe = Find-Program $name
    if ($exe) { return $exe }
    if (-not (Get-Command winget -ErrorAction SilentlyContinue)) {
        throw "Установите $package вручную и запустите настройку снова. Команда winget недоступна."
    }
    if ((Read-Host "Установить $package через winget? Введите 1 для установки") -ne '1') {
        throw 'Установка отменена.'
    }
    & winget install --id $package --exact --source winget | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "Не удалось установить $package." }
    $exe = Find-Program $name
    if (-not $exe) { throw 'Откройте новое окно и повторите запуск.' }
    return $exe
}

function Get-SigningSecrets {
    $list = & $gh secret list --repo $repo --json name
    if ($LASTEXITCODE -ne 0) { throw 'Нет доступа к списку секретов GitHub Actions.' }
    $items = @($list | ConvertFrom-Json | ForEach-Object { $_ })
    if ($items.Count -ge 1000) { throw 'Список секретов неполный.' }
    foreach ($item in $items) { $item.name }
}

function Send-SigningSecret([string]$name, [string]$value) {
    # Never put the secret on the command line or append CR/LF.
    $process = New-Object System.Diagnostics.Process
    $process.StartInfo.FileName = $gh
    $process.StartInfo.Arguments = "secret set $name --repo $repo"
    $process.StartInfo.UseShellExecute = $false
    $process.StartInfo.RedirectStandardInput = $true
    try {
        if (-not $process.Start()) { throw 'Не удалось запустить GitHub CLI.' }
        $bytes = [Text.Encoding]::ASCII.GetBytes($value)
        $process.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length)
        $process.StandardInput.Close()
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw "Не удалось записать $name. Повторите на этом компьютере." }
    } finally { $process.Dispose() }
}

Write-Host "LiveTraductor • Подпись APK для $repo"
$gh = Require-Program 'gh' 'GitHub.cli'
& $gh auth status --hostname github.com | Out-Null
if ($LASTEXITCODE -ne 0) {
    Write-Host 'Войдите в GitHub через браузер под svetka17.'
    & $gh auth login --hostname github.com --git-protocol https --web
    if ($LASTEXITCODE -ne 0) { throw 'Не удалось войти в GitHub.' }
}
$login = & $gh api user --jq '.login'
if ($LASTEXITCODE -ne 0 -or $login -ne 'svetka17') { throw 'Нужен активный аккаунт GitHub svetka17.' }
$info = & $gh api "repos/$repo" | ConvertFrom-Json
if ($LASTEXITCODE -ne 0 -or $info.full_name -ne $repo -or $info.private -ne $true) {
    throw 'GitHub не подтвердил имя и приватность репозитория.'
}
$names = @(Get-SigningSecrets)
if ($names -contains 'LT_KEYSTORE_B64') {
    if ($names -notcontains 'LT_KEYSTORE_PASSWORD') { throw 'Ключ уже есть, но отсутствует пароль. Нужна исходная резервная копия.' }
    Write-Host 'Оба секрета уже есть. Замена заблокирована. Значения не проверялись.'
    exit 0
}
$dir = Join-Path $HOME '.livetraductor-signing'
$key = Join-Path $dir 'release.p12'
$pass = Join-Path $dir 'password'
if ($names -contains 'LT_KEYSTORE_PASSWORD' -and -not (Test-Path -LiteralPath $key)) {
    throw 'Настройка начата ранее. Повторите на компьютере с исходным ключом.'
}
$keytool = Require-Program 'keytool' 'Microsoft.OpenJDK.21'
if ((Read-Host "Создать или использовать ключ в $dir и передать его и пароль в GitHub Actions Secrets для ${repo}? Введите 1") -ne '1') {
    throw 'Настройка отменена.'
}
if (-not (Test-Path -LiteralPath $dir)) {
    New-Item -ItemType Directory -Path $dir | Out-Null
    if ($env:OS -eq 'Windows_NT') {
        $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
        & "$env:SystemRoot\System32\icacls.exe" $dir /inheritance:r /grant:r "*${sid}:(OI)(CI)F" | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Не удалось защитить папку ключа.' }
    }
    $random = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($random) } finally { $rng.Dispose() }
    [IO.File]::WriteAllText($pass, [BitConverter]::ToString($random).Replace('-', ''), [Text.Encoding]::ASCII)
    & $keytool -genkeypair -storetype PKCS12 -keystore $key -alias livetraductor -storepass:file $pass -keyalg RSA -keysize 3072 -validity 15000 -dname 'CN=LiveTraductor' -noprompt
    if ($LASTEXITCODE -ne 0) { throw 'Ошибка создания ключа. Не удаляйте каталог.' }
}
if (-not (Test-Path -LiteralPath $key) -or -not (Test-Path -LiteralPath $pass)) {
    throw "В каталоге $dir нет полной пары файлов. Перезапись запрещена."
}
& $keytool -list -keystore $key -storetype PKCS12 -alias livetraductor -storepass:file $pass
if ($LASTEXITCODE -ne 0) { throw 'Ошибка проверки ключа или пароля.' }
Write-Host "Сохраните защищённую резервную копию всей папки $dir"
$password = [IO.File]::ReadAllText($pass).Trim()
if ($password -notmatch '^[a-fA-F0-9]{64}$') { throw 'Неизвестный формат пароля.' }
if ($names -notcontains 'LT_KEYSTORE_PASSWORD') {
    Send-SigningSecret 'LT_KEYSTORE_PASSWORD' $password
}
Send-SigningSecret 'LT_KEYSTORE_B64' ([Convert]::ToBase64String([IO.File]::ReadAllBytes($key)))
$after = @(Get-SigningSecrets)
if ($after -notcontains 'LT_KEYSTORE_PASSWORD' -or $after -notcontains 'LT_KEYSTORE_B64') {
    throw 'Проверьте наличие обоих секретов в настройках GitHub Actions.'
}
Write-Host 'Готово. GitHub подтвердил наличие двух секретов.' -ForegroundColor Green
