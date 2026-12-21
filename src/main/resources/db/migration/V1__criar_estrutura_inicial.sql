
-- =========================================================
-- V1 - Estrutura inicial do serviço de emissão de NF-e
-- Schema exclusivo: nfe
-- =========================================================

-- 1. Solicitações recebidas pelo RabbitMQ
CREATE TABLE nfe.solicitacoes (
                                  id UUID PRIMARY KEY,
                                  correlation_id VARCHAR(100) NOT NULL,
                                  idempotency_key VARCHAR(150) NOT NULL,
                                  status VARCHAR(40) NOT NULL,
                                  payload JSONB NOT NULL,
                                  tentativas INTEGER NOT NULL DEFAULT 0,
                                  erro TEXT,
                                  criado_em TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                                  atualizado_em TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

                                  CONSTRAINT uk_solicitacoes_idempotency
                                      UNIQUE (idempotency_key),

                                  CONSTRAINT uk_solicitacoes_correlation
                                      UNIQUE (correlation_id),

                                  CONSTRAINT ck_solicitacoes_tentativas
                                      CHECK (tentativas >= 0),

                                  CONSTRAINT ck_solicitacoes_status
                                      CHECK (status IN (
                                                        'RECEBIDA',
                                                        'PROCESSANDO',
                                                        'CONCLUIDA',
                                                        'FALHA',
                                                        'AGUARDANDO_REPROCESSAMENTO'
                                          ))
);

-- 2. Documentos fiscais gerados
CREATE TABLE nfe.documentos (
                                id UUID PRIMARY KEY,

                                solicitacao_id UUID NOT NULL,

                                chave_acesso VARCHAR(44),
                                numero BIGINT,
                                serie INTEGER,
                                modelo VARCHAR(2) NOT NULL DEFAULT '55',
                                ambiente VARCHAR(20) NOT NULL,

                                status VARCHAR(30) NOT NULL,

                                protocolo VARCHAR(50),

                                xml_gerado_path TEXT,
                                xml_assinado_path TEXT,
                                xml_autorizado_path TEXT,

                                emitido_em TIMESTAMPTZ,
                                criado_em TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                                atualizado_em TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

                                CONSTRAINT uk_documentos_solicitacao
                                    UNIQUE (solicitacao_id),

                                CONSTRAINT uk_documentos_chave_acesso
                                    UNIQUE (chave_acesso),

                                CONSTRAINT fk_documentos_solicitacao
                                    FOREIGN KEY (solicitacao_id)
                                        REFERENCES nfe.solicitacoes (id)
                                        ON DELETE RESTRICT,

                                CONSTRAINT ck_documentos_ambiente
                                    CHECK (ambiente IN ('HOMOLOGACAO', 'PRODUCAO')),

                                CONSTRAINT ck_documentos_status
                                    CHECK (status IN (
                                                      'RASCUNHO',
                                                      'ASSINADO',
                                                      'TRANSMITIDO',
                                                      'AUTORIZADO',
                                                      'REJEITADO',
                                                      'CANCELADO',
                                                      'DENEGADO'
                                        )),

                                CONSTRAINT ck_documentos_numero
                                    CHECK (numero IS NULL OR numero > 0),

                                CONSTRAINT ck_documentos_serie
                                    CHECK (serie IS NULL OR serie > 0),

                                CONSTRAINT ck_documentos_chave_acesso
                                    CHECK (
                                        chave_acesso IS NULL
                                            OR chave_acesso ~ '^[0-9]{44}$'
)
    );

-- 3. Histórico de eventos do processamento fiscal
CREATE TABLE nfe.eventos (
                             id UUID PRIMARY KEY,

                             solicitacao_id UUID NOT NULL,
                             documento_id UUID,

                             tipo VARCHAR(60) NOT NULL,
                             codigo VARCHAR(30),
                             descricao TEXT,
                             dados JSONB,

                             ocorrido_em TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

                             CONSTRAINT fk_eventos_solicitacao
                                 FOREIGN KEY (solicitacao_id)
                                     REFERENCES nfe.solicitacoes (id)
                                     ON DELETE RESTRICT,

                             CONSTRAINT fk_eventos_documento
                                 FOREIGN KEY (documento_id)
                                     REFERENCES nfe.documentos (id)
                                     ON DELETE RESTRICT
);

-- 4. Índices para consultas e acompanhamento
CREATE INDEX idx_solicitacoes_status
    ON nfe.solicitacoes (status);

CREATE INDEX idx_solicitacoes_criado_em
    ON nfe.solicitacoes (criado_em);

CREATE INDEX idx_documentos_status
    ON nfe.documentos (status);

CREATE INDEX idx_documentos_numero_serie
    ON nfe.documentos (numero, serie);

CREATE INDEX idx_eventos_solicitacao
    ON nfe.eventos (solicitacao_id);

CREATE INDEX idx_eventos_documento
    ON nfe.eventos (documento_id);

CREATE INDEX idx_eventos_ocorrido_em
    ON nfe.eventos (ocorrido_em);
