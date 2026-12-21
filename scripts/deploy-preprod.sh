#!/usr/bin/env bash
set -euo pipefail

# Encaminha execuções do Git Bash para a distribuição WSL que mantém o Docker.
if [[ "${OSTYPE:-}" == msys* || "${OSTYPE:-}" == cygwin* ]]; then
  if ! command -v wsl.exe >/dev/null 2>&1; then
    echo "WSL não encontrado. Execute ./mvnw clean install dentro do Ubuntu/WSL." >&2
    exit 1
  fi
  echo "Encaminhando deploy do Git Bash para o Ubuntu/WSL..."
  wsl.exe -- bash -lc 'cd /mnt/c/ergon/ergon-nfe && bash scripts/deploy-preprod.sh'
  exit $?
fi

NFE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO_ROOT="$(cd "${NFE_DIR}/.." && pwd)"
ENV_FILE="${REPO_ROOT}/.env.preprod"

if [[ ! -f "${ENV_FILE}" ]]; then
  echo "Arquivo ${ENV_FILE} não encontrado; deploy de pré-produção cancelado." >&2
  exit 1
fi

cd "${REPO_ROOT}"

DOCKER=(docker)
if ! docker info >/dev/null 2>&1; then
  if ! command -v sudo >/dev/null 2>&1; then
    echo "Docker não está acessível e sudo não está disponível." >&2
    exit 1
  fi
  sudo -v
  DOCKER=(sudo docker)
fi

compose() {
  "${DOCKER[@]}" compose \
    -p ergon-sistema \
    -f compose.yaml \
    -f compose.preprod.yaml \
    --env-file "${ENV_FILE}" \
    "$@"
}

echo "Validando a configuração Compose de pré-produção..."
compose config --services >/dev/null
echo "Atualizando somente o serviço ergon-nfe..."
compose up -d --build --force-recreate ergon-nfe
compose ps ergon-nfe rabbitmq
