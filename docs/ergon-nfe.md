# Ergon NF-e: arquitetura e operação

Revisado em dezembro de 2026. O motor aceita ambiente `HOMOLOGACAO` ou `PRODUCAO`, ambos com transmissão bloqueada por padrão. O mapper usa CRT e tributação individuais do item; a cobertura atual e as limitações estão em `preparacao-producao-nfe.md`. A configuração técnica não equivale à aprovação do contador nem autoriza ligar produção.

## Arquitetura e fluxo

```text
Angular
  | POST /api/orcamentos/{id}/nfe/solicitacoes
  v
Ergon Backend -- transação: solicitacoes_fiscais + nfe_outbox
  | RabbitMQ, fila durável nfe.solicitacao
  v
ergon-nfe: valida envelope/idempotência -> mapper -> Java_NFe -> gera XML -> valida XSD -> assina A1
  |                                                   |
  |                                                   +-> XMLs locais no volume fiscal
  | gate do ambiente=true (default false)            +-> SEFAZ do ambiente configurado
  v
RabbitMQ, fila nfe.resultado <- código/motivo/status/XMLs
  |
  +-> Backend atualiza status e grava XML em nfe_xml_documentos
      GET /api/nfe/solicitacoes/{id}/xml/{GERADO|ASSINADO|AUTORIZADO}

Backend outbox de cancelamento -> RabbitMQ nfe.cancelamento -> evento SEFAZ 110111 assinado
RabbitMQ nfe.resultado <- retorno de cancelamento -> Backend atualiza o resultado
```

### Componentes

- `NfeConsumer`: valida JSON, identificadores e versão do contrato, persiste a mensagem antes de ACK e inicia o processador. Mensagens inválidas vão à DLQ.
- `CancelamentoNfeConsumer`: recebe a fila `nfe.cancelamento`, exige o gate de transmissão do ambiente configurado, monta e assina o evento de cancelamento `110111` pela Java_NFe e publica `CANCELADO`, `REJEITADO` ou `ERRO` no retorno.
- `PersistenciaNfeService`: controla idempotência, concorrência, documentos e eventos no schema `nfe`.
- `ProcessadorSolicitacaoNfe`: orquestra mapper, configuração A1, geração, schema, assinatura e envio opcional. Quando transmissão está ativa, consulta o recibo e interpreta `cStat`.
- `RetentativaSefazService`: para lotes recebidos sem protocolo, persiste o recibo/chave, retoma a consulta após 1 h e a cada 30 min, aplica o resultado quando a SEFAZ responder e encerra como `ERRO`/`SEFAZ_INDISPONIVEL` após 24 h sem confirmação. Não reenvia o XML para evitar duplicidade.
- `NfePayloadMapper`: o `PerfilPainelSimplesHomologacaoMapper` (nome histórico) monta grupos ICMS/IPI/PIS/COFINS por item a partir do CRT/tributação validados, usa NCM/CFOP individuais e completa transporte, pagamento, duplicatas, entrega e informações adicionais. O escopo suportado e as lacunas estão em `preparacao-producao-nfe.md`.
- `JavaNfeGateway`: encapsula geração, validação, assinatura e comunicação SEFAZ pela biblioteca Java_NFe.
- `XmlFiscalStorage`: grava XML gerado, assinado e autorizado no volume Docker configurado por `ERGON_STORAGE_PATH`. A tabela `nfe.documentos` registra os caminhos. O backend central também salva cópias dos XMLs na V13 para consulta autenticada.
- `PublicadorResultadoNfe`: publica resultado correlacionado por `solicitacaoId` e `correlationId`. XML não deve aparecer nos logs.

## Persistência e consulta do XML

O `ergon-nfe` guarda arquivos no volume, dentro de `nfe/{ambiente}/{ano}/{mês}/{documento}/`. O banco do motor guarda os caminhos dos XMLs. O backend central guarda o conteúdo XML em `nfe_xml_documentos` com tipos `GERADO`, `ASSINADO` e `AUTORIZADO`. Cada solicitação tem no máximo um artefato por tipo. O acesso passa por `GET /api/nfe/solicitacoes/{id}/xml/{tipo}` e exige ser proprietário do orçamento ou ADMIN. A resposta é `application/xml` com download; XML autorizado só existe quando a SEFAZ autoriza.

Verificação no PostgreSQL (no banco usado pelo backend):

```sql
SELECT solicitacao_fiscal_id, tipo, length(conteudo_xml) AS caracteres, criado_em
FROM nfe_xml_documentos
ORDER BY criado_em DESC;
```

## Diagnósticos e erros conhecidos

Rejeição SEFAZ é resultado fiscal persistido e não deve ser convertida em erro transitório que provoque reenvio automático. A exceção `RejeicaoSefazException` transporta `codigo`, `nomeErro` e `descricao`; o processador a usa como diagnóstico estruturado para log e retorno de negócio, preservando `xMotivo` sem reenfileirar o documento.

| Código | Nome usado nos logs | Descrição / tratamento | Evidência |
|---:|---|---|---|
| 232 | `IE_DESTINATARIO_NAO_INFORMADA` | A SEFAZ indicou ausência de IE ou divergência no indicador de contribuinte. Revisar situação e cadastro do destinatário. | NF 1022, homologação, resposta observada. |
| 441 | `DESCRICAO_PAGAMENTO_AUSENTE` | O pagamento `tPag=99` exige a descrição `xPag`. Preencher a descrição antes de nova emissão. | NF 1021, homologação, resposta observada. |
| 535 | `TOTAL_FRETE_DIVERGENTE` | Total de frete da NF-e não bate com a soma informada nos itens. A rejeição ocorreu antes de avaliar CSOSN. | NF 1020, homologação, resposta observada. |
| Outro código | `REJEICAO_SEFAZ_NAO_CATALOGADA` | O log e o retorno preservam o código e o motivo devolvidos pela SEFAZ para catalogação futura. | Fallback implementado. |
| 600 | **Pendente de confirmação** | Apareceu na interface em tentativa antiga de CSOSN 101; não há log SEFAZ preservado que confirme o código ou seu motivo. Não foi mapeado para não associar uma descrição errada. | Evidência incompleta no histórico. |
| `BUDGET_TOTAL_MISMATCH` | Validação de domínio do backend | Total enviado para os produtos do orçamento difere do total persistido; corrigir composição/valores. Não é código SEFAZ. | Erro de validação registrado na tela e implementado no backend. |
| 100 | `AUTORIZADO` (sucesso) | Uso da NF-e autorizado em homologação. Não é erro. | Testes homologados, inclusive NF 1026. |
| 135 / 155 | Cancelamento aceito | O motor trata evento registrado/vinculado (135) ou cancelamento homologado (155) como confirmação; outros cStat retornam como rejeição. | Implementado; falta validação por emissão controlada de cancelamento em homologação. |

Os códigos 232, 441 e 535 são os erros efetivamente registrados nos retornos preservados. Os testes de CSOSN não isolaram uma rejeição tributária: os retornos 535, 441 e 232 interromperam a validação antes de determinar se CSOSN 101 ou 102 era aceito. O código 600 precisa de novo log SEFAZ para catalogação segura.

## Configuração fiscal e segurança

- `NFE_AMBIENTE=HOMOLOGACAO` durante os testes; `NFE_PRODUCAO_HABILITADA=false`.
- `NFE_TRANSMISSAO_HOMOLOGACAO_HABILITADA` libera somente homologação; `NFE_PRODUCAO_HABILITADA` é chave separada de produção. Ambas têm default `false` no Compose. Em produção, a sequência fiscal precisa ser criada manualmente (V17).
- O PFX e sua senha são montados por secret/path externo (`NFE_CERTIFICADO_PATH`, `NFE_CERTIFICADO_SENHA`). Não versionar, enviar em payload nem escrever nos logs.
- `NFE_UF`, schemas e outras propriedades ficam no ambiente; confira `compose.preprod.yaml` e as configurações de `application` antes de recriar container.
- Cancelamento usa o mesmo certificado A1 e a configuração de ambiente. A justificativa precisa ter entre 15 e 255 caracteres; a janela e as demais condições legais são avaliadas pela SEFAZ, sem prazo fixo codificado no sistema.
- O conteúdo do XML contém dados fiscais e cadastrais. Logs mostram IDs, etapa, status, código, nome e motivo limitado/sanitizado, sem XML, PFX ou senha.

## Docker: operação de pré-produção

Execute no Ubuntu/WSL no diretório `/mnt/c/ergon`. Os comandos usam os dois arquivos Compose e o arquivo de ambiente da pré-produção:

```bash
# Acompanhar logs em tempo real
sudo docker compose -p ergon-sistema \
  -f compose.yaml \
  -f compose.preprod.yaml \
  --env-file .env.preprod \
  logs -f --tail 200 ergon-nfe

# Consultar estado dos serviços
sudo docker compose -p ergon-sistema \
  -f compose.yaml \
  -f compose.preprod.yaml \
  --env-file .env.preprod \
  ps

# Reconstruir e recriar somente o motor fiscal
sudo docker compose -p ergon-sistema \
  -f compose.yaml \
  -f compose.preprod.yaml \
  --env-file .env.preprod \
  up -d --build --force-recreate ergon-nfe

# Logs do backend (resultado/retorno RabbitMQ)
sudo docker compose -p ergon-sistema \
  -f compose.yaml \
  -f compose.preprod.yaml \
  --env-file .env.preprod \
  logs -f --tail 200 backend
```

Procure por `Iniciando NF-e`, `Validando dados NF-e`, `RabbitMQ NF-e`, `SEFAZ: NF-e rejeitada` ou `SEFAZ: retorno fiscal processado`. Correlacione por `correlationId`/`solicitacaoId`. Para ver logs direto pelo container: `sudo docker logs -f --tail 200 ergon-preprod-nfe`.

## Documentos relacionados

- `arquitetura-microsservico.md`: visão de persistência interna e limites do serviço.
- `retornos-sefaz-homologacao.md`: evidências dos retornos observados.
- `transmissao-homologacao.md`: chave de habilitação e limites de envio à SEFAZ.
- `preparacao-producao-nfe.md`: contrato tributário por item, cobertura do XML, validações, resultados e pendências antes de produção.
- `../../ergon-backend/docs/documentacao-banco-migrations.md`: migrations e armazenamento central de XML.
