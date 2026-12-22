# Preparação técnica da NF-e para produção — revisão ampliada

Revisão de 21/12/2026. Escopo: ampliar o formulário fiscal, a validação do
backend, o mapper do `ergon-nfe`, a cobertura de grupos tributários e os
campos legados. **Nenhuma NF-e real foi transmitida, autorizada ou cancelada em
produção durante esta entrega.** O ambiente local de pré-produção permaneceu em
`HOMOLOGACAO`, com `NFE_PRODUCAO_HABILITADA=false`.

## Cobertura fiscal implementada

### ICMS, CST/CSOSN e substituição tributária

- Simples Nacional: CSOSN **101, 102, 103, 201, 202, 203, 300, 400, 500 e
  900**. Os grupos são distintos (`ICMSSN101`, `ICMSSN102`, `ICMSSN201`,
  `ICMSSN202`, `ICMSSN500`, `ICMSSN900`), não um ICMS genérico.
- Regime Normal: CST **00, 02, 10, 15, 20, 40, 41, 50, 51, 53, 60, 61, 70 e
  90**, com as classes/grupos correspondentes do leiaute (inclusive `ICMS51`,
  `ICMS60`, `ICMS61`, `ICMS90`, `ICMSST`, `ICMS02`, `ICMS15`, `ICMS53`).
- ICMS-ST próprio: modalidade de BC-ST (0 a 6), MVA (`pMVAST`), redução da
  BC-ST, base/alíquota/valor, FCP-ST próprio (`vBCFCPST`, `pFCPST`, `vFCPST`).
- ST retido/repasse: `vBCSTRet`, `pST`, `vICMSSubstituto`, `vICMSSTRet`,
  FCP-ST retido, base/alíquota/valores efetivos. O grupo **ICMSST** (CST 41/60
  com repasse à UF destino) tem flag própria e campos `vBCSTDest`/`vICMSSTDest`.
  O grupo **ICMSSN500** usa a retenção anterior do Simples.
- Desoneração: `vICMSDeson`, `motDesICMS`, `indDeduzDeson` nos CST que os
  admitem e `vICMSSTDeson`/`motDesICMSST` nos CST 10/70/90. O motivo é validado
  contra a lista admitida por CST.
- Diferimento: CST 51 e 90 com `vICMSOp`, `pDif`, `vICMSDif`, `cBenefRBC`, FCP
  diferido (`pFCPDif`, `vFCPDif`, `vFCPEfet`).
- ICMS monofásico: CST 02, 15, 53 e 61 com quantidade tributável, alíquota
  ad rem, valor monofásico, retenção, redução ad rem, diferimento e campos de
  retenção anterior.

### DIFAL, partilha, IBS/CBS e CEST

- Grupo `ICMSUFDest`: base UF destino, base/alíquota/valor FCP UF destino,
  alíquota interna do destino, alíquota interestadual, percentual de partilha,
  valor devido à UF destino e à UF remetente (totais em `ICMSTot`).
- O backend só aceita DIFAL quando `indFinal=1`, UF de destino diferente da UF
  de origem e destino não exterior; valida alíquota interestadual 4/7/12 e a
  aritmética de diferença/partilha. O DIFAL não é calculado ou aplicado
  indiscriminadamente.
- IBS/CBS: grupo `IBSCBS` com CST, `cClassTrib`, indicador de doação,
  `gIBSCBS` (base, IBS UF, IBS municipal, CBS, alíquotas e valores), redução
  (`gRed`), diferimento (`gDif`), devolução de tributo (`gDevTrib`), crédito
  presumido normal (`gCredPresOper`), transferência de crédito
  (`gTransfCred`), ajuste de competência (`gAjusteCompet`) e estorno
  (`gEstornoCred`). `IBSCBSTot` e `vNFTot` são emitidos no total.
- `CEST` é campo editável por produto, opcional, validado como exatamente 7
  dígitos e enviado em `det/prod/cest`; não é preenchido automaticamente.

### Serviços e ISSQN

- O item `SERVICO` deixou de ser bloqueado. A NF-e modelo 55 usa o ramo
  alternativo `IPI? + ISSQN` e **não emite ICMS para esse item**.
- Grupo `ISSQN` por item: base, alíquota, valor, município do fato gerador,
  item da lista de serviços, dedução, outras retenções, descontos, ISS retido,
  indicador de exigibilidade (1–7), código do serviço, município de incidência,
  país, processo, indicador de incentivo e regime especial.
- `ISSQNtot`: valor dos serviços, base, ISS, PIS/COFINS de serviço, competência
  (`dCompet`, obrigatória), deduções, retenções, descontos e regime especial.
- PIS/COFINS do serviço são opcionais; quando ausentes o backend normaliza para
  o CST 99 sem valor. O serviço pode ser configurado nos campos existentes de
  PIS/COFINS na interface.
- A integração com **NFS-e municipal não foi implementada** (não há provedor
  municipal no Ergon). Quando a operação exigir NFS-e, ela não pode ser
  simulada como NF-e modelo 55. O suporte ISSQN aqui cobre apenas hipóteses em
  que o leiaute da NF-e e a legislação permitam esse documento, a critério do
  responsável fiscal.

### Campos legados e cobrança

- `indFinal` (0/1) é campo editável na tela, vai no payload, é usado pelo
  mapper e validado junto com DIFAL. O backend deixa de aceitar payload sem o
  campo; o frontend inicia em 1 e, quando há IE confiável do cliente, ajusta
  para 0.
- `defensivosAgricolas` → `infNFe/agropecuario/defensivo` (receituário e CPF
  do responsável técnico; até 20).
- Guias de trânsito → `agropecuario/guiaTransito` (tipo, UF, série, número).
  Defensivo e guia são mutuamente exclusivos, conforme o choice do XSD.
- `sigiloFiscal` → `NFref/refNFeSig` em vez de `refNFe`; o mapper exige cNF
  zerado na chave e o backend/documentação registra a condição.
- Duplicatas → `cobr/dup`. O backend valida número, vencimento e valor, soma
  das duplicatas igual ao total da NF-e (tolerância de centavo), quantidade e
  total na memória. O campo `parcelas` não tem tag NF-e própria; ele é apenas
  validado como inteiro positivo e continua sem ser confundido com as
  duplicatas nem com `detPag`.
- Endereço de entrega, informações complementares/fisco, observações de
  transporte, intermediador, cartão e NCM/CFOP individuais continuam ligados ao
  XML.

## Backend, validação e memória de cálculo

`ValidacaoSolicitacaoFiscalService` calcula e valida com `BigDecimal`:

- base/alíquota/valor de ICMS, ICMS-ST, FCP, FCP-ST, FCP-ST retido, IPI, PIS e
  COFINS; crédito ICMS do Simples (101/201 e CSOSN 900);
- bases, alíquotas e valores monofásicos, DIFAL/partilha, IBS/CBS e crédito
  presumido;
- desoneração, diferimento, retenção anterior e repasse ICMSST;
- somas de duplicatas, parcelas e totais da NF-e.

A memória `memoriaCalculo` contém, além dos campos anteriores:

`totalBaseIcmsSt`, `totalFcpSt`, `totalFcpStRetido`, `totalIcmsDesonerado`,
`totalIcmsDesoneradoDeduzido`, `totalFcpUfDest`, `totalIcmsUfDest`,
`totalIcmsUfRemet`, `totalQbcMono`, `totalValorIcmsMono`,
`totalQbcMonoReten`, `totalValorIcmsMonoReten`, `totalQbcMonoRet`,
`totalValorIcmsMonoRet`, `totalBaseIbsCbs`, `totalValorIbsUf`,
`totalValorIbsMun`, `totalValorIbs`, `totalValorCbs`, totais de diferimento e
devolução IBS/CBS, créditos presumidos, estornos, `totalIssBase`, `totalIss` e
demais totais de ISSQN, `quantidadeDuplicatas`, `totalDuplicatas`.

Cada item tem a fotografia normalizada em `memoriaCalculo.itens[i].tributacao`;
para serviço, o objeto `issqn` fica nessa mesma fotografia. O mapper usa a
memória validada, não o JSON bruto do browser.

### Perfis tributários reutilizáveis (V18)

Foi adicionado um cadastro de **Perfis Tributários** no padrão que o IOB
Emissor chama de “Categoria de ICMS”: um perfil tem nome, descrição, flag de
padrão, flag de ativo e uma lista de parâmetros. Cada parâmetro é escolhido
por UF de destino (ou coringa “Demais UFs”) e tipo de destinatário
(`CONTRIBUINTE`/`CONSUMIDOR_FINAL`). Na resolução, a UF exata vence o coringa.

O perfil guarda somente códigos, alíquotas, percentuais e opções; bases e
valores monetários continuam no item da NF-e. O tipo de destinatário é ligado
ao `indFinal` do item: `indFinal=0` usa Contribuinte; `indFinal=1` usa
Consumidor final. A tela administrativa fica em
`Configurações > Perfis tributários` (`/configuracoes/perfis-tributarios`).

Na emissão, cada item tem um seletor de perfil. Itens novos sem CST/CSOSN e
sem perfil escolhido recebem automaticamente o perfil padrão ativo; os
campos do perfil são aplicados, mas o usuário continua podendo editar o item.
Ao mudar a UF do destinatário ou o `indFinal`, os perfis já vinculados são
reaplicados. Se o perfil não tiver parâmetro para a nova combinação, os campos
gerenciados pelo perfil são limpos e a tela avisa; não há preenchimento
automático com regra de outra UF.

API: `GET /api/nfe/perfis-tributarios`, `GET /{id}`, `POST`, `PUT /{id}`,
`DELETE /{id}` e `GET /resolver?perfilId=&ufDestino=&tipoDestinatario=`.
Leitura exige sessão autenticada; criação, alteração, exclusão e definição do
padrão exigem `ADMIN`. A tabela está na V18; não há perfis-semente porque
valores tributários reais precisam da aprovação do responsável fiscal.

Limitações desta primeira versão: o vínculo é no item da NF-e, não no cadastro
de produto usado pelos orçamentos; não foram copiadas as opções do IOB de
“somar à base do ICMS próprio”/“excluir ICMS da base PIS/COFINS”; observações
parametrizadas da categoria e histórico/versionamento de perfis ainda não
foram implementados. O perfil não calcula bases/valores automaticamente: ele
preenche parâmetros, e o usuário ou os handlers existentes calculam o item.

## Mapper, XML e XSD

O `PerfilPainelSimplesHomologacaoMapper` (nome histórico mantido) foi ampliado
para emitir:

- todos os grupos ICMS acima, com ordem e campos exigidos pelo XSD;
- `ICMSUFDest`, `IBSCBS`, `ISSQN`, `ISSQNtot`, `IBSCBSTot` e `vNFTot`;
- `ICMSTot` reconstruído na ordem do XSD com totalizadores de FCP-ST, DIFAL,
  monofásico e desoneração; `retTrib` mantido;
- `refNFe`/`refNFeSig`, `agropecuario/defensivo`, `agropecuario/guiaTransito`;
- transporte, pagamento, cartão, intermediador, duplicatas, entrega e
  informações adicionais.

O `verProc` do template foi alinhado ao valor observado no XML autorizado da
IOB: **`0`**. O teste do mapper confirma `<verProc>0</verProc>` e garante que o
texto antigo de teste não permaneça.

Foram validados contra o XSD oficial `enviNFe_v4.00.xsd` (que inclui
`DFeTiposBasicos_v1.00.xsd`) com uma assinatura estrutural sintética apenas no
teste: todos os grupos ICMS suportados, FCP-ST, desoneração, monofásico, DIFAL,
IBS/CBS normal/reduzido/diferido/devolvido/creditado/transferido/ajustado/
estornado, ISSQN de serviço, referência sigilosa, defensivo e guia de trânsito.

## Ambiente, numeração e cancelamento

- `ergon.nfe.ambiente` no backend e motor; Compose tem `NFE_AMBIENTE` com
  default `HOMOLOGACAO`.
- `NFE_PRODUCAO_HABILITADA` e `NFE_TRANSMISSAO_HOMOLOGACAO_HABILITADA` têm
  default `false` no Compose. O runtime local verificado está em
  `HOMOLOGACAO`, com produção `false` e transmissão de homologação no valor
  preexistente do ambiente.
- V17 permanece aplicada: `numeracao_fiscal` tem `ambiente` na PK e a linha
  histórica 1030 está em `HOMOLOGACAO`; não há sequência de produção criada.
- A V18 criou `perfil_tributario` (perfis, parâmetros JSONB, flag padrão única
  e ativo). Foi aplicada no backend local em 21/12/2026; os demais campos
  fiscais continuam no JSON já persistido (`dados_fiscais`) e na memória.
- Cancelamento e emissão usam a mesma configuração de ambiente e o gate de
  transmissão do ambiente. Nenhum cancelamento real foi executado.
- Retomada de lote sem protocolo (22/12/2026): a V2 do motor adiciona
  `recibo`, `chave_acesso` e `proxima_retentativa_em` em `nfe.solicitacoes`.
  Após 1 h em `PROCESSANDO`, a recuperação agenda a primeira consulta; a cada
  30 min o `RetentativaSefazService` consulta o recibo (ou a chave, quando não
  há recibo). O mesmo XML não é retransmitido, para evitar duplicidade. Se a
  SEFAZ devolver autorização/rejeição, o resultado é aplicado normalmente.
  Após 24 h sem confirmação, a solicitação é encerrada como `ERRO`, código
  `SEFAZ_INDISPONIVEL`, com a mensagem “Serviço da SEFAZ indisponível...”.
  Não é usado `CANCELADO`, pois não há autorização/protocolo para cancelar.
- Produção exige backup, V17 aplicada, inserção manual da sequência real de
  `PRODUCAO`, revisão fiscal, certificado/schemas/IBPT/RabbitMQ/storage e
  `NFE_AMBIENTE=PRODUCAO` nos dois serviços antes de
  `NFE_PRODUCAO_HABILITADA=true`.

## Evidências de teste

| Projeto | Comando | Resultado |
|---|---|---:|
| Backend | `mvn -B test` | 77 testes, 0 falhas |
| Motor NF-e | `mvn -B -Dtest='!ErgonJavaNfeApplicationTests' test` | 47 testes unitários, 0 falhas; `contextLoads` exige PostgreSQL local |
| Frontend | `npm test -- --watch=false --browsers=ChromeHeadless` | 46 testes, 0 falhas |
| Frontend | `npm run build -- --configuration docker` | sucesso |

Cobertura de perfis tributários: 7 novos testes de backend (validação,
normalização, padrão único e resolução UF/tipo) e 7 novos testes Angular
(tela administrativa, serialização, aplicação no item e perfil padrão).

Ordem de preenchimento (21/12/2026): o formulário de emissão foi reordenado
para seguir a IOB: destinatário/cliente → operação → identificação/datas →
produtos → tributação → transporte → totais → pagamento → impostos retidos →
informações adicionais → emitente (dados fixos ao final). As retenções saíram
de dentro de `nfe-totais` para a nova seção `nfe-retencoes`; a navegação e a
seção ativa acompanham a nova ordem. Inclui um teste Angular de regressão da
ordem. A suíte frontend passou a ter 42 testes nessa etapa (hoje 45).

Validação (21/12/2026): o botão **Validar** passou a coletar todos os campos
pendentes/inválidos e exibir um modal Ergon com a lista completa e apenas o
botão **Okay**, além de rolar até a primeira seção pendente. Os campos
inválidos ficam circulados em vermelho até serem corrigidos. A suíte frontend
passou a ter 45 testes.

Cobertura adicionada nesta rodada: CSOSN 500/900, CST 51/60/61/90/02/15/53,
ICMS-ST/FCP-ST/ST retido, DIFAL/partilha, desoneração, IBS/CBS, ISSQN, CEST,
referência sigilosa, defensivos, guias, indFinal, duplicatas, parcelas e
combinações inválidas (DIFAL fora do contexto, monofásico indevido, ICMSST em
CST incompatível, indFinal ausente, soma de duplicatas divergente).

## Deploy local verificado

Os três serviços foram reconstruídos e recriados em 21/12/2026. Após o deploy,
`/` e `/api/auth/csrf` responderam HTTP 200; backend e motor não mostraram
erros recentes de inicialização; os gates de produção permaneceram desligados.
O bundle publicado contém os novos blocos IBS/CBS.

O relatório anterior de backup de `numeracao_fiscal` permanece em
`.work-logs/numeracao_fiscal_before_v17.sql`.

## Limitações honestas e pendências

A implementação amplia substancialmente a cobertura, mas não deve ser declarada
produção liberada. Riscos/pendências remanescentes:

- **IBS/CBS avançado ainda incompleto:** o núcleo, redução, diferimento,
  devolução, crédito presumido normal, transferência, ajuste e estorno foram
  implementados. Ainda não há UI/mapeamento para monofasia IBS/CBS
  (`gIBSCBSMono`), `gTribSN`, `gTribRegular`, `gTribCompraGov`, `gALCZFMCBS`,
  `gCredPresIBSZFM` nem crédito em condição suspensiva
  (`vCredPresCondSus`). O `IbsCbsUtil` da biblioteca é parcial e não foi usado
  como fonte automática de alíquotas/classificações.
- **NFS-e municipal não integrada.** ISSQN foi implementado no modelo 55; não
  foi criado provedor municipal nem há garantia de que a operação concreta
  admita NF-e em vez de NFS-e. Essa decisão exige o responsável fiscal.
- **CST 30 e `ICMSPart`** não foram adicionados nesta rodada; o escopo pedido
  cobria 51/60/90 e os demais CST já existentes. Regras específicas de cada UF
  e classificações fiscais precisam de revisão contábil.
- **Perfis tributários — primeira versão:** não há vínculo no cadastro de
  produtos; a seleção é feita no item da NF-e. Também ainda não existem
  observações parametrizadas, histórico/versionamento de perfis nem as flags
  específicas do IOB de inclusão na base de ICMS/exclusão da base PIS/COFINS.
  O perfil preenche códigos/percentuais, mas não calcula automaticamente bases
  e valores; a validação aritmética continua no backend.
- **Campos sem tag direta:** `parcelas` de cartão não tem tag no `detPag/card`;
  ela não é desdobrada em duplicatas nem inventada em outra tag. As duplicatas
  reais continuam em `duplicatasNfe`. `tipoPessoaRecebedor` e o país textual da
  entrega não alteram as tags correspondentes do leiaute.
- **Personalização NFS-e/ISSQN:** nem todos os regimes municipais ou
  particularidades de retenção foram modelados; o sistema valida o que foi
  informado, não calcula a legislação municipal.
- **Contingência/DANFE/distribuição** permanecem no que já existia; não foram
  adicionadas novas integrações de distribuição ou contingência nesta rodada.
- **Sem nova transmissão SEFAZ:** não houve transmissão em homologação/produção
  com dados reais nesta rodada. Não há prova operacional de campo, protocolo ou
  autorização nova. O XML foi validado por XSD e a lógica por testes.

## Validação operacional com dados reais — não concluída

Existia a instrução para executar um diagnóstico completo na aba “Criar NF-e”
com dados reais antes de produção. A janela do navegador do usuário estava em
uso ativo (mudou de YouTube para WhatsApp durante a tentativa); foi aberta uma
janela nova do Firefox, mas ela desapareceu antes da leitura e não prossegui
intervindo na janela em uso. Mais importante: **não há confirmação registrada
do responsável fiscal para escolher uma operação real, aprovar a classificação
tributária e autorizar a transmissão**. Portanto, o teste com dados reais e a
comparação operacional com a SEFAZ ficam registrados como pendência/bloqueio,
não como sucesso. Nenhum dado real de cliente foi alterado ou transmitido.

## Classificação de conclusão

**Implementação ampliada, testes técnicos aprovados; homologação operacional
pendente de aprovação fiscal e de dados autorizados.** Produção não está
liberada, não foi habilitada e nenhuma NF-e real foi transmitida.

## Arquivos principais

- Backend: `service/ValidacaoSolicitacaoFiscalService.java`,
  `service/NumeracaoNfeService.java`, `application.properties`, V17 e testes de
  validação tributária/numeração.
- Motor: `mapper/PerfilPainelSimplesHomologacaoMapper.java`,
  `config/JavaNfeProperties.java`, `consumer/CancelamentoNfeConsumer.java`,
  `service/ProcessadorSolicitacaoNfe.java`, testes do mapper (XSD).
- Frontend: `pages/preencher-nfe/preencher-nfe.component.{ts,html,scss}` e o
  spec do componente (campos avançados, ISSQN, indFinal, totais, payload).
- Compose: `compose.preprod.yaml`.
