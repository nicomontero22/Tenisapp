-- Fase 5: avisos. PostgreSQL es la fuente de verdad; Firestore solo refleja (users/{uid}/notifications
-- y users/{uid}/fcmTokens) y una Cloud Function manda el push. Spring decide qué avisar y a quién.

-- Tokens de push (FCM) de cada dispositivo. Se identifican por el hash del token: si un mismo
-- dispositivo entra con otra cuenta, el token pasa a la cuenta nueva.
CREATE TABLE push_devices (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       uuid          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash    char(64)      NOT NULL UNIQUE,
    token         varchar(4096) NOT NULL,
    platform      varchar(10)   NOT NULL CHECK (platform IN ('WEB', 'ANDROID', 'IOS')),
    created_at    timestamptz   NOT NULL DEFAULT now(),
    last_seen_at  timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX push_devices_user_idx ON push_devices (user_id, last_seen_at);

-- Bandeja de notificaciones. dedupe_key hace que cada aviso salga una sola vez aunque la tarea que
-- lo genera corra en varias instancias o se repita (por ejemplo, el recordatorio de 2 horas).
CREATE TABLE notifications (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind        varchar(30)  NOT NULL CHECK (kind IN ('BOOKING_CONFIRMED', 'BOOKING_CANCELLED', 'BOOKING_RELEASED',
                                                      'BOOKING_REMINDER', 'WAITLIST_OFFER', 'SPLIT_PAYMENT_REMINDER')),
    booking_id  uuid         REFERENCES bookings (id) ON DELETE CASCADE,
    title       varchar(120) NOT NULL,
    body        varchar(300) NOT NULL,
    -- Ruta dentro de la app (siempre relativa, empieza con /). El push lleva solo esto.
    link        varchar(200) NOT NULL CHECK (link LIKE '/%'),
    -- Hasta cuándo sirve el aviso (oferta de lista de espera): después no se manda el push.
    expires_at  timestamptz,
    dedupe_key  varchar(160) NOT NULL UNIQUE,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    read_at     timestamptz
);
CREATE INDEX notifications_user_idx ON notifications (user_id, created_at DESC);
CREATE INDEX notifications_unread_idx ON notifications (user_id) WHERE read_at IS NULL;

-- Para buscar rápido los turnos confirmados que empiezan pronto (recordatorio de 2 horas).
CREATE INDEX bookings_confirmed_start_idx ON bookings (start_at) WHERE status = 'CONFIRMED';
