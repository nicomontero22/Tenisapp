package com.tenisreserve.usuario;

import java.util.UUID;

public record Usuario(UUID id, String firebaseUid, String name, String email, String phone,
        boolean phoneVerified, String role, String skillLevel, int elo, int attendanceScore) {

    public boolean perfilCompleto() {
        return phone != null && skillLevel != null;
    }
}
