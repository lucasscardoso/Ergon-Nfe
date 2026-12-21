# Arquitetura do microsserviço Ergon NF-e

O guia principal atualizado é [`ergon-nfe.md`](ergon-nfe.md). Ele cobre o fluxo ativo com Java_NFe/SEFAZ, armazenamento de XML, erros observados e comandos Docker.

## Banco do motor fiscal

O schema `nfe` mantém solicitações recebidas, documentos fiscais (status, chave, número, série, protocolo e referências aos XMLs) e eventos de processamento. As migrations Flyway do microserviço vivem em `src/main/resources/db/migration`; a V1 cria as tabelas `nfe.solicitacoes`, `nfe.documentos` e `nfe.eventos`. O backend mantém as solicitações HTTP, Outbox e uma cópia central do conteúdo XML, criada na migration V13.

## Arquivos e tráfego

`XmlFiscalStorage` grava XMLs no volume em `nfe/{ambiente}/{ano}/{mês}/{documentoId}/` e `nfe.documentos` registra os caminhos relativos. O consumer `nfe.solicitacao` persiste antes do ACK, processa a mensagem com idempotência e publica o estado final em `nfe.resultado`. Para baixar o conteúdo no Ergon, use a API autenticada do backend descrita em `../../ergon-backend/docs/documentacao-tecnica-backend.md`.

Logs de processamento devem usar `correlationId`/`solicitacaoId` e nunca incluir payload, XML, PFX ou senha. O controle de transmissão para homologação e a DLQ estão detalhados no guia principal.
