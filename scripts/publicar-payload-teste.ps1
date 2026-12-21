param(
    [string]$ManagementUrl = "http://localhost:15672",
    [string]$FixturePath = (Join-Path $PSScriptRoot "..\src\test\resources\payloads\nfe-1001-plast-nova.json"),
    [System.Management.Automation.PSCredential]$Credential
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path -LiteralPath $FixturePath -PathType Leaf)) {
    throw "Fixture JSON não encontrado: $FixturePath"
}

if (-not $Credential) {
    $Credential = Get-Credential -UserName "guest" -Message "Credenciais locais do RabbitMQ Management"
}

$fixture = Get-Content -LiteralPath $FixturePath -Raw -Encoding UTF8
$payload = $fixture | ConvertFrom-Json
$plainPassword = $Credential.GetNetworkCredential().Password
$basicToken = [Convert]::ToBase64String(
    [Text.Encoding]::UTF8.GetBytes($Credential.UserName + ":" + $plainPassword)
)
$body = @{
    properties       = @{}
    routing_key      = "nfe.solicitacao"
    payload          = $fixture
    payload_encoding = "string"
} | ConvertTo-Json -Depth 10 -Compress

try {
    $queueStatus = Invoke-RestMethod `
        -Method Get `
        -Uri "$($ManagementUrl.TrimEnd('/'))/api/queues/%2F/nfe.solicitacao" `
        -Headers @{ Authorization = "Basic $basicToken" }

    if ($queueStatus.consumers -lt 1) {
        throw "A fila nfe.solicitacao está sem consumidores. Inicie o microsserviço antes de publicar para não deixar a fixture pendente na fila."
    }

    $response = Invoke-RestMethod `
        -Method Post `
        -Uri "$($ManagementUrl.TrimEnd('/'))/api/exchanges/%2F/amq.default/publish" `
        -Headers @{ Authorization = "Basic $basicToken" } `
        -ContentType "application/json" `
        -Body $body

    if (-not $response.routed) {
        throw "RabbitMQ aceitou a chamada, mas a mensagem não foi roteada para a fila."
    }

    [pscustomobject]@{
        Publicada      = $true
        Fila           = "nfe.solicitacao"
        SolicitacaoId  = $payload.solicitacaoId
        CorrelationId  = $payload.correlationId
        AmbienteFiscal = "Nenhum: este fixture só testa recebimento/persistência"
    }
}
finally {
    $plainPassword = $null
    $basicToken = $null
}
