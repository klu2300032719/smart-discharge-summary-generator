package com.example.discharge.ledger.api;

import java.util.Objects;

/**
 * CONTRACT ONLY. Not called by anything yet and no approval blocking exists. Decided policy for a later
 * phase: approval must be blocked while active HIGH or CRITICAL findings exist on the fact.
 */
public interface ApprovalGate {

    Decision check(String factId);

    record Decision(boolean allowed, String reason) {

        public Decision {
            if (!allowed && (reason == null || reason.isBlank())) {
                throw new IllegalArgumentException("a denial needs a reason");
            }
        }

        public static Decision allow() {
            return new Decision(true, null);
        }

        public static Decision deny(String reason) {
            return new Decision(false, Objects.requireNonNull(reason));
        }
    }
}