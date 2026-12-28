package com.example.discharge.ledger.api;

import java.util.List;
import java.util.Optional;

/**
 * CONTRACT ONLY (no implementation yet). Read-only access for the verification engine to every fact of a
 * case, whatever its status. Implementations live in the ledger and must not expose entities or
 * repositories. Verification code may read Module 1 data only through this interface.
 */
public interface FactSnapshotReader {

    List<FactSnapshot> factsOfCase(String caseId);

    Optional<FactSnapshot> fact(String factId);
}