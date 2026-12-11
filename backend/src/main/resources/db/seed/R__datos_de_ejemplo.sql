-- Datos de ejemplo SOLO para desarrollo local (perfil "dev"). No corre en producción ni en los tests.
-- Ids fijos y ON CONFLICT DO NOTHING: se puede volver a correr sin duplicar nada.
-- Horarios de las franjas en hora local del club (America/Argentina/Buenos_Aires).

INSERT INTO clubs (id, name, address, phone, timezone) VALUES
    ('00000000-0000-4000-8000-000000000001', 'Club de Tenis Ejemplo', 'Av. Siempre Viva 742, Córdoba',
     '+54 351 555 0000', 'America/Argentina/Buenos_Aires')
ON CONFLICT (id) DO NOTHING;

INSERT INTO courts (id, club_id, name, surface, covered, has_lights) VALUES
    ('00000000-0000-4000-8000-000000000101', '00000000-0000-4000-8000-000000000001', 'Cancha 1', 'CLAY', false, true),
    ('00000000-0000-4000-8000-000000000102', '00000000-0000-4000-8000-000000000001', 'Cancha 2', 'CLAY', false, true),
    ('00000000-0000-4000-8000-000000000103', '00000000-0000-4000-8000-000000000001', 'Cancha 3 (techada)', 'HARD', true, true)
ON CONFLICT (id) DO NOTHING;

-- Todos los días: turnos de 60 minutos de 8 a 18 ($15.000) y de 18 a 23 ($20.000, horario pico).
-- La cancha techada tiene turnos de 90 minutos ($24.000) de 8 a 23.
INSERT INTO price_rules (id, court_id, day_of_week, start_time, end_time, duration_minutes, price)
SELECT md5(c.id::text || d || f.inicio)::uuid, c.id, d, f.inicio, f.fin, f.duracion, f.precio
FROM (VALUES ('00000000-0000-4000-8000-000000000101'::uuid), ('00000000-0000-4000-8000-000000000102'::uuid)) AS c (id)
CROSS JOIN generate_series(1, 7) AS d
CROSS JOIN (VALUES (time '08:00', time '18:00', 60, 15000.00), (time '18:00', time '23:00', 60, 20000.00))
    AS f (inicio, fin, duracion, precio)
UNION ALL
SELECT md5('00000000-0000-4000-8000-000000000103'::text || d || '08:00')::uuid,
       '00000000-0000-4000-8000-000000000103', d, time '08:00', time '23:00', 90, 24000.00
FROM generate_series(1, 7) AS d
ON CONFLICT (id) DO NOTHING;
