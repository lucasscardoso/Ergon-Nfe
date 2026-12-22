-- V2 - Identificação da NF-e e retomada de lotes que ficaram em processamento.
-- O recibo (NRec) e a chave de acesso permitem consultar a SEFAZ posteriormente,
-- sem reenviar o mesmo XML e arriscar duplicidade.
ALTER TABLE nfe.solicitacoes
    ADD COLUMN recibo VARCHAR(30),
    ADD COLUMN chave_acesso CHAR(44),
    ADD COLUMN proxima_retentativa_em TIMESTAMPTZ;

ALTER TABLE nfe.solicitacoes
    ADD CONSTRAINT ck_solicitacoes_chave_acesso
        CHECK (chave_acesso IS NULL OR chave_acesso ~ '^[0-9]{44}$');

CREATE INDEX idx_solicitacoes_retentativa
    ON nfe.solicitacoes (proxima_retentativa_em)
    WHERE status = 'AGUARDANDO_REPROCESSAMENTO';
