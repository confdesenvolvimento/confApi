CREATE TABLE IF NOT EXISTS ConfiancaManger.rodoviario_pre_reserva_mobile (
    protocolo CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    agencia INT NOT NULL,
    usuario INT NOT NULL,
    fase VARCHAR(16) NOT NULL,
    atualizado_em TIMESTAMP(3) NOT NULL,
    expira_em TIMESTAMP(3) NULL,
    booking VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NULL,
    valor DECIMAL(15,2) NULL,
    pedido MEDIUMTEXT NULL,
    trechos MEDIUMTEXT NULL,
    id_reserva INT NULL,
    id_recebimento INT NULL,
    mensagem VARCHAR(255) NULL,
    PRIMARY KEY (protocolo),
    KEY idx_pre_reserva_agencia (agencia, atualizado_em),
    KEY idx_pre_reserva_fase (fase, atualizado_em)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
