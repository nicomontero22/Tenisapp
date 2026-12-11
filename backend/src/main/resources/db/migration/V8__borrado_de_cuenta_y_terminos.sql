-- Fase 8: términos y privacidad aceptados, y borrado de cuenta (Ley 25.326).
-- Al borrar una cuenta, la fila de users queda anonimizada (sin nombre, email ni teléfono) para no romper
-- las reservas y pagos que la ley contable pide guardar; deleted_at marca que ya no existe.
ALTER TABLE users
    ADD COLUMN terms_version     varchar(20),
    ADD COLUMN terms_accepted_at timestamptz,
    ADD CONSTRAINT users_terms_completos CHECK ((terms_version IS NULL) = (terms_accepted_at IS NULL));
