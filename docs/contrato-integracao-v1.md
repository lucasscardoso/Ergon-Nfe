# Integração fiscal Ergon ↔ ergon-nfe ↔ Java_NFe

Este documento registra o contrato compatível com o fluxo existente e separa o que já funciona das próximas etapas. A geração fiscal não deve ser duplicada no backend do Ergon.

## Estado verificado dos projetos

| Projeto | O que existe | Limite atual |
|---|---|---|
| `ergon-frontend` | Formulário fiscal, orçamento/cliente/itens, revisão de NCM e CFOP no contexto da emissão, validação local, prévia e chamada HTTP de solicitação. | A prévia não gera XML. Os campos tributários próprios ainda não formam um conjunto fiscal aprovado. |
| `ergon-backend` | Valida acesso ao orçamento, confere documentos/UF/classificações e totais comerciais, registra solicitação e Outbox, publica JSON persistente no RabbitMQ com chave de idempotência. | IBPT e parte da memória de cálculo estão no backend; isso precisa ser movido/definido com o motor fiscal para evitar regra duplicada. Não há consumidor da fila de retorno. |
| serviço `ergon-nfe` | Spring Boot 4.2 / Java 17, consumer `nfe.solicitacao`, valida envelope, persiste a mensagem e é idempotente por `solicitacaoId`; migrations no schema `nfe`; prepara XML, valida, assina e guarda XML quando recebe um `TEnviNFe` já pronto. | O consumer não chama `PreparacaoFiscalService`; `NfePayloadMapper` é apenas uma interface sem implementação. Não há publicação do resultado de volta ao backend. |
| biblioteca `Java_NFe` | Biblioteca Maven `br.com.swconsultoria:java-nfe:4.3.2`, compilada para Java 8; oferece modelos JAXB, geração de XML, validação XSD, assinatura A1, transmissão e consulta à SEFAZ. | É uma biblioteca, não o microserviço: não fornece fila, banco/outbox, gestão de estado, cadastro de estabelecimento/certificado, IBPT nem callback ao Ergon. |

O certificado é lido pelo serviço a partir de caminho e senha de configuração externa e usado sob demanda. Não há cadastro persistido de certificados nem associação multiestabelecimento nesta versão. Nunca se deve enviar o PFX ou sua senha pelo JSON fiscal.

## Requisição atual compatível (versão 1)

O endpoint do backend recebe `idempotencyKey` e `dadosFiscais`. O backend cria `solicitacaoId` e publica no exchange default/RabbitMQ com routing key `nfe.solicitacao`. A mensagem observada pelo consumer tem este formato:

```json
{
  "solicitacaoId": "UUID-gerado-pelo-backend",
  "correlationId": "UUID-gerado-pelo-backend",
  "versaoContrato": 1,
  "dataSolicitacao": "2026-12-11T18:00:00Z",
  "orcamentoId": 16,
  "usuarioId": 7,
  "dadosFiscais": {
    "identificacao": {
      "modelo": "55",
      "numero": "",
      "serie": "",
      "dataEmissao": "2026-12-11",
      "naturezaOperacao": "Venda de produção",
      "tipoOperacao": "1",
      "finalidade": "1"
    },
    "emitente": {
      "razaoSocial": "Emitente cadastrado",
      "cnpj": "58488593000167",
      "inscricaoEstadual": "",
      "telefone": "",
      "logradouro": "Endereço cadastrado",
      "numero": "0",
      "bairro": "Centro",
      "municipio": "São Paulo",
      "uf": "SP",
      "cep": "01000000",
      "pais": "Brasil"
    },
    "destinatario": {
      "razaoSocial": "Cliente do orçamento",
      "cnpjCpf": "00000000000191",
      "inscricaoEstadual": "",
      "logradouro": "Endereço do cliente",
      "numero": "0",
      "bairro": "Centro",
      "municipio": "São Paulo",
      "uf": "SP",
      "cep": "01000000",
      "pais": "Brasil"
    },
    "produtos": [
      {
        "id": "orcamento-0",
        "origem": "ORCAMENTO",
        "tipo": "PRODUTO",
        "descricao": "Item do orçamento",
        "codigo": "",
        "ncm": "85371090",
        "cfop": "5101",
        "unidade": "UN",
        "quantidade": 1,
        "valorUnitario": 100.00,
        "valorTotal": 100.00,
        "desconto": 0,
        "gtin": ""
      }
    ],
    "calculoAutomaticoIbpt": false,
    "transportePagamento": {},
    "complementos": {},
    "duplicatasNfe": [],
    "memoriaCalculo": {
      "fonteValoresOrcamento": "BACKEND_ORCAMENTO_VALIDADO"
    }
  }
}
```

O exemplo é ilustrativo, não contém dados reais e não afirma que a classificação seja adequada a uma operação. Campos opcionais foram omitidos para leitura; o frontend envia os grupos completos. Itens do orçamento recebem `tipo: PRODUTO` explicitamente. CFOP/NCM são fotografados por item após a revisão na tela; nenhum dado mestre de produto/orçamento é alterado.

`duplicatasNfe` preserva as parcelas de cobrança no JSON da solicitação. No XML NF-e, esses dados devem ser mapeados para `cobr/fat/dup` (`nDup`, `dVenc`, `vDup`); o grupo de forma/condição de pagamento (`pag/detPag`) é separado. O consumer atual ainda não converte nenhum desses dados em XML porque `NfePayloadMapper` não está integrado.

### Propriedade dos dados

- **Ergon/backend:** identidade e autorização do usuário, orçamento de origem, dados comerciais recuperados, preços/quantidades/frete/descontos, CFOP/NCM revisados e informações de emitente/destinatário disponíveis no formulário. A Outbox mantém a mensagem até confirmação do broker.
- **Java_NFe/serviço fiscal:** validação fiscal final, enriquecimento por cadastro fiscal aprovado, IBPT oficial quando aplicável, montagem do `TEnviNFe`, XML, schema, assinatura, transmissão e interpretação dos retornos SEFAZ.
- **Identificação do estabelecimento:** o formulário atual tem emitente fixo e não envia `estabelecimentoId`. Para múltiplos estabelecimentos, adicionar um identificador estável e resolver cadastro/certificado no serviço fiscal antes de permitir emissão real.
- **Valores calculados:** valores de orçamento são dados comerciais e podem ser conferidos pelo backend. CFOP, regras tributárias, bases, CST/CSOSN e totais fiscais devem ter uma única autoridade no Java_NFe. A memória IBPT fictícia da prévia não pode ser usada para emissão.

## Fluxo assíncrono desejado

```mermaid
sequenceDiagram
    participant UI as Ergon Frontend
    participant API as Ergon Backend
    participant DB as PostgreSQL / Outbox
    participant MQ as RabbitMQ
    participant NFE as Serviço ergon-nfe
    participant SEFAZ as SEFAZ
    UI->>API: POST solicitação + dadosFiscais
    API->>DB: valida orçamento, salva fotografia e Outbox
    API->>UI: PENDENTE_ENVIO (não autorizado)
    DB->>MQ: publica nfe.solicitacao com confirmação
    MQ->>NFE: entrega persistente
    NFE->>DB: persiste idempotente; ACK após commit
    Note over NFE: Mapper, processamento fiscal e resultado assíncrono ainda pendentes
    NFE-->>SEFAZ: futuro: transmitir somente após validação e assinatura
    NFE-->>MQ: futuro: publicar nfe.resultado
    MQ-->>API: futuro: atualizar estado e protocolo
    API-->>UI: futuro: status, cStat/xMotivo e referências seguras
```

Já existem chave idempotente no backend, Outbox, confirmação de publicação, `correlationId`, fila de entrada e DLQ com retry no consumer. Foi adicionada a fila durável `nfe.resultado`: no momento, ela publica e o backend consome `RECEBIDO_PELO_MOTOR`, que confirma somente a persistência da solicitação. Ainda faltam: implementar mapper fiscal, chamar o serviço de preparação no consumer, publicar resultados de processamento/SEFAZ e reconciliar protocolo/chave. `ENVIADO` significa que o broker aceitou a solicitação; `RECEBIDO_PELO_MOTOR` significa que o microsserviço persistiu. Nenhum desses estados significa autorização da SEFAZ.

### Contrato proposto para retorno (a implementar)

```json
{
  "solicitacaoId": "UUID-original-do-backend",
  "correlationId": "UUID-original-do-backend",
  "versaoContrato": 1,
  "eventoEm": "2026-12-11T18:05:00Z",
  "status": "REJEITADA",
  "resultado": {
    "codigoSefaz": "cStat",
    "motivo": "xMotivo",
    "chaveAcesso": null,
    "protocolo": null,
    "documentoId": "UUID-interno",
    "xmlAutorizadoRef": null
  }
}
```

Publicar retorno de forma persistente, idempotente e correlacionada. Para `AUTORIZADA`, guardar XML/protocolo no serviço fiscal e devolver uma referência protegida, não senha/certificado nem conteúdo sensível em logs. `REJEITADA` e erro técnico precisam ser estados distintos; somente consulta SEFAZ/autorização confirma emissão.

## IBPT e emissão efetiva

A consulta IBPT está atualmente no backend (com modo de demonstração), não no Java_NFe. Para cumprir a separação pedida, o alvo é transferir importação/versão/vigência e consulta IBPT ao serviço fiscal. A tela de simulação continua explicitamente não fiscal. As regras de transição e campos obrigatórios devem ser confirmados pelo contador/IOB antes da implementação do mapper e de transmissão.
