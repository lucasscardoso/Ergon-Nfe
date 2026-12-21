# Ergon Java NF-e

Microserviço responsável por receber solicitações de emissão via RabbitMQ e preparar documentos NF-e.

Consulte o [guia atualizado de arquitetura, erros, XML e operação](docs/ergon-nfe.md) antes de executar o serviço. A [arquitetura do banco do motor](docs/arquitetura-microsservico.md) complementa o guia.
O envio à SEFAZ em homologação é opcional e fica desligado por padrão; veja o [procedimento de habilitação controlada](docs/transmissao-homologacao.md).

## Build e deploy em pré-produção

No Ubuntu/WSL, execute `./mvnw clean install`. Ao concluir a fase `install`, o Maven chama `scripts/deploy-preprod.sh`, que atualiza somente o serviço `ergon-nfe` no projeto Compose `ergon-sistema`. O script usa os arquivos `C:\ergon\compose.yaml`, `C:\ergon\compose.preprod.yaml` e `C:\ergon\.env.preprod`; no Git Bash, encaminha a execução para o WSL.

O overlay de pré-produção mantém PostgreSQL e RabbitMQ na rede privada do Compose e usa volumes nomeados para os dados. A variável `RABBITMQ_PASSWORD` pode ser adicionada ao `.env.preprod`; se ausente, a configuração atual usa `POSTGRES_PASSWORD` como fallback. `RABBITMQ_USER` tem o padrão `ergon_service`. O serviço NF-e fica limitado ao ambiente de homologação e produção permanece desabilitada.
