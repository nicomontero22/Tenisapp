-- Fase 8: términos y privacidad aceptados, y borrado de cuenta (Ley 25.326).
-- Al borrar una cuenta, la fila de users queda anonimizada (sin nombre, email ni teléfono) para no romper
-- las reservas y pagos que la ley contable pide guardar; deleted_at marca que ya no existe.
ALTER TABLE users
    ADD COLUMN terms_version     varchar(20),
    ADD COLUMN terms_accepted_at timestamptz,
    ADD CONSTRAINT users_terms_completos CHECK ((terms_version IS NULL) = (terms_accepted_at IS NULL)),
    -- Huella (SHA-256) del uid de Firebase de una cuenta borrada: sin guardar el uid, alcanza para rechazar
    -- los tokens emitidos antes del borrado y que no vuelvan a crear la cuenta.
    ADD COLUMN deleted_uid_hash  char(64);
CREATE INDEX users_deleted_uid_hash_idx ON users (deleted_uid_hash) WHERE deleted_uid_hash IS NOT NULL;
