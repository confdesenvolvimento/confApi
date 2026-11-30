param(
    [Parameter(Mandatory=$true)][string]$MobileConfigPath,
    [Parameter(Mandatory=$true)][string]$CserviceConfigPath,
    [string]$CserviceProjectPath='D:\Projetos\cServices3.0'
)
$ErrorActionPreference='Stop'
$projectPath=Split-Path $PSScriptRoot -Parent
$mobileSource=Get-Item -LiteralPath $MobileConfigPath
if ($mobileSource.Extension -ne '.properties') { throw 'Use o arquivo privado .properties da ConfApi.' }
$mobileTarget=Join-Path $projectPath 'src\main\resources\confapi-mobile.properties'
if ($mobileSource.FullName -ne [IO.Path]::GetFullPath($mobileTarget)) {
    Copy-Item -LiteralPath $mobileSource.FullName -Destination $mobileTarget -Force
}

# Preserve the existing private datasource and cryptographic material, removing
# local-only switches and any external config imports from the production resource.
$cserviceLines=[IO.File]::ReadAllLines($CserviceConfigPath)
$cserviceLines=@($cserviceLines | Where-Object {
    $_ -notmatch '^\s*(app\.dev(?:\.allowed-origins)?|cservices\.token\.debug-log-enabled|server\.port|spring\.config\.[^=\s]+|spring\.profiles\.[^=\s]+)\s*[:=]'
})
$cserviceLines+=@('','app.dev=false','cservices.token.debug-log-enabled=false','server.port=8087')
foreach($key in @('tokens.storage.url','tokens.storage.username','tokens.storage.password','cservices.token.hash-secret')) {
    if(-not ($cserviceLines -match ('^'+[regex]::Escape($key)+'\s*[:=]\s*\S'))) {
        throw "Configuracao privada incompleta: $key"
    }
}
$cserviceTarget=Join-Path $CserviceProjectPath 'src\main\resources\application-bundled-prod.properties'
[IO.File]::WriteAllLines($cserviceTarget,$cserviceLines,[Text.UTF8Encoding]::new($false))
Write-Output 'Configuracoes privadas de producao incorporadas aos recursos locais; valores nao exibidos.'
