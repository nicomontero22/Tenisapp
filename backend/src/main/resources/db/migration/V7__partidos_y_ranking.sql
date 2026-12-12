-- Fase 7: resultados de partidos y ranking ELO.
-- Usa V7 (y no V6) para no chocar con la migración del panel del club (Fase 6).

-- Quien carga el resultado es player_a; su rival, player_b. El rival confirma o rechaza.
ALTER TABLE matches
    ADD COLUMN status      varchar(20) NOT NULL DEFAULT 'PENDING'
                           CHECK (status IN ('PENDING', 'CONFIRMED', 'REJECTED')),
    -- Un partido confirmado cuenta para el ELO salvo que la pareja ya llegara al tope semanal.
    ADD COLUMN ranked      boolean     NOT NULL DEFAULT false,
    ADD COLUMN rejected_at timestamptz,
    ADD CONSTRAINT matches_reportado_por_un_jugador CHECK (reported_by IN (player_a_id, player_b_id)),
    ADD CONSTRAINT matches_confirmado_coherente
        CHECK ((status = 'CONFIRMED') = confirmed_by_rival
               AND (status <> 'CONFIRMED' OR confirmed_at IS NOT NULL)
               AND (status = 'CONFIRMED' OR NOT ranked));

-- En tenis siempre hay ganador.
ALTER TABLE matches ALTER COLUMN winner_id SET NOT NULL;

-- Un resultado vivo por reserva; si el rival lo rechaza, se puede volver a cargar.
ALTER TABLE matches DROP CONSTRAINT matches_booking_id_key;
CREATE UNIQUE INDEX matches_booking_activo_uq ON matches (booking_id) WHERE status <> 'REJECTED';

CREATE INDEX matches_player_a_idx ON matches (player_a_id);
CREATE INDEX matches_player_b_idx ON matches (player_b_id);
-- Para el tope de partidos rankeados por semana entre los mismos dos jugadores.
CREATE INDEX matches_pareja_rankeada_idx
    ON matches (LEAST(player_a_id, player_b_id), GREATEST(player_a_id, player_b_id), confirmed_at)
    WHERE status = 'CONFIRMED' AND ranked;

CREATE INDEX rating_history_user_idx ON rating_history (user_id, created_at);
