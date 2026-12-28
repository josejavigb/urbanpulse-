package com.urbanpulse.audit.query;

/** Dónde acabó una página de la actividad del personal: la última persona. */
record StaffCursor(long actorId) {

    String encode() {
        return PageToken.encode(Long.toString(actorId));
    }

    static StaffCursor decode(String token) {
        return PageToken.decode(token, content -> new StaffCursor(Long.parseLong(content)));
    }
}
