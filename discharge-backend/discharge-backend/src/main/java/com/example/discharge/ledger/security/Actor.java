package com.example.discharge.ledger.security;

import com.example.discharge.ledger.domain.ActorRole;

/** Who performs an action. Interim development identity until Module 6 adds real authentication. */
public record Actor(String id, ActorRole role) {

    public static final Actor SYSTEM = new Actor("system", ActorRole.SYSTEM);
}
