# Transmissão de NF-e em homologação

O microserviço pode enviar uma NF-e de homologação à SEFAZ, consultar o recibo
quando o lote for assíncrono, registrar autorização/rejeição e armazenar o
`nfeProc` autorizado. O caminho permanece desligado por padrão.

## Habilitação controlada

No serviço `ergon-nfe` do `compose.preprod.yaml`, inclua em `environment`:

```yaml
NFE_TRANSMISSAO_HOMOLOGACAO_HABILITADA: ${NFE_TRANSMISSAO_HOMOLOGACAO_HABILITADA:-false}
```

No `.env.preprod`, use `NFE_TRANSMISSAO_HOMOLOGACAO_HABILITADA=true` somente
para uma janela de teste. Reconstrua/recrie o serviço `ergon-nfe` para aplicar a
variável. Depois do teste, volte a `false` e recrie o serviço.

O serviço valida o gate do ambiente configurado em `NFE_AMBIENTE`. Em
`HOMOLOGACAO` usa `NFE_TRANSMISSAO_HOMOLOGACAO_HABILITADA`; em `PRODUCAO` usa
`NFE_PRODUCAO_HABILITADA`. Para este teste de homologação, não altere
`NFE_AMBIENTE` para `PRODUCAO` nem ligue a chave de produção. Os defaults das
duas chaves no Compose são `false`.

## Resultado esperado

- `AUTORIZADO`: grava o protocolo e o XML processado/autorizado (`nfeProc`) no
  volume fiscal e publica o resultado para o Ergon Backend.
- `REJEITADO`: registra o código/motivo informado pela SEFAZ, sem criar XML
  autorizado.
- `EM_PROCESSAMENTO`: o lote não trouxe protocolo após as consultas limitadas;
  requer acompanhamento antes de tentar nova emissão.

Os logs próprios registram etapa, código e status sem expor XML ou dados do
destinatário. A biblioteca fiscal registra XML integral durante a chamada de
envio, por isso esse logger é desativado no microserviço.

## Perfil fiscal e limite

O mapper passou a usar CRT e tributação individuais do item (ver
`preparacao-producao-nfe.md`), mas a homologação não tem valor fiscal e não
substitui aprovação do contador. Produção continua bloqueada por padrão e exige
revisão fiscal, certificado/schemas e sequência própria no banco.
