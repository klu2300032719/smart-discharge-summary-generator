package com.example.discharge.ledger.domain;

/** Interim development roles (X-Actor-Role header) until real authentication in Module 6. */
public enum ActorRole {
    CLINICIAN,  // may approve, reject, correct, flag and reopen facts
    OPERATOR,   // may create cases, upload documents, run extraction, add and flag facts
    VIEWER,     // read-only
    SYSTEM      // internal automated actions only; never accepted from a request header
}
