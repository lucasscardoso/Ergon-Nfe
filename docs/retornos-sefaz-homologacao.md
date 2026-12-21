# Retornos observados em homologação

Registros coletados em 18/12/2026 no ambiente HOMOLOGACAO da SEFAZ/SP. Os três envios abaixo foram confirmados nos logs de operação do `ergon-nfe` como iniciando transmissão e recebendo retorno da SEFAZ. O retorno da aplicação pode exibir uma mensagem genérica dizendo que não transmitiu; para estes casos, prevalecem os logs `SEFAZ: retorno fiscal processado`.

| NF / solicitação | Perfil tentado | Código | Nome para log | Retorno da SEFAZ / tratamento |
|---|---|---:|---|---|
| 1020 / `0dc6fe0d-0a6b-4634-ad9e-8ba5fe16a38b` | CSOSN 102, ORC-0016, com frete | 535 | `TOTAL_FRETE_DIVERGENTE` | Total do Frete difere do somatório dos itens. A validação encerrou antes de avaliar o CSOSN. |
| 1021 / `9dd5242b-d239-437b-bcc6-28ce7e5c1fbd` | CSOSN 102, ORC-0019, forma de pagamento 99 | 441 | `DESCRICAO_PAGAMENTO_AUSENTE` | Descrição obrigatória para o meio 99-outros. A tentativa também não avaliou o CSOSN. |
| 1022 / `2d51f449-e42b-4469-a71c-90b355644e93` | CSOSN 102, ORC-0019, forma 01 | 232 | `IE_DESTINATARIO_NAO_INFORMADA` | IE do destinatário não informada ou indicador de contribuinte divergente. Não avaliar o CSOSN a partir deste retorno. |

## Resultado de CSOSN até aqui

Os três envios rejeitados nesta rodada usaram CSOSN 102 no XML. Nenhum chegou a uma rejeição que valide ou invalide esse código, pois as rejeições 535, 441 e 232 ocorreram antes. A tentativa anterior com CSOSN 101 mostrou código 600 na interface, mas esse retorno ainda não foi confirmado nos logs preservados após a reinicialização do container.

O resultado autorizado cStat 100 é sucesso, não uma rejeição. A validação `BUDGET_TOTAL_MISMATCH` do backend também não é código SEFAZ e deve ser tratada como erro de consistência comercial.

## Tratamento recomendado

Tratar rejeições fiscais como resultado de negócio com código, nome e descrição da `RejeicaoSefazException` catalogada; o evento também preserva `motivo` retornado pela SEFAZ. Não reenfileirar automaticamente: a mensagem já foi processada e o usuário precisa corrigir os dados. O código 600 não entra no catálogo até haver novo log que confirme o motivo.

## Bloqueios para novas tentativas de CSOSN

1. Confirmar com o contador/SEFAZ a IE e o indicador de contribuinte do destinatário usado no teste.
2. Corrigir o frete por item quando houver frete informado.
3. Evitar forma de pagamento `99` sem a descrição do meio.
4. O mapper do perfil de homologação fixa CSOSN; o campo visual “CST / CSOSN” do formulário não controla o XML deste perfil.
