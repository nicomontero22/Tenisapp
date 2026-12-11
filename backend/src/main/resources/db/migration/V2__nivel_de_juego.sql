-- Fase 1: el nivel de juego del perfil solo acepta valores conocidos.
ALTER TABLE users
    ADD CONSTRAINT users_skill_level_ck
    CHECK (skill_level IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED', 'PROFESSIONAL'));
