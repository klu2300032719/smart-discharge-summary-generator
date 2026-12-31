package com.example.discharge.ledger.verification.eval;

import com.example.discharge.ledger.service.GroundingVerifier;
import com.example.discharge.ledger.verification.eval.EvalCase.EvalFact;

/** Computes what Module 1's unchanged GroundingVerifier says about a fixture fact (baseline column). */
public final class Baselines {

    private static final GroundingVerifier VERIFIER = new GroundingVerifier();

    private Baselines() {}

    public static String grounding(String pageText, EvalFact f) {
        return VERIFIER.verify(pageText, f.currentValue(), f.evidenceText()).status().name();
    }
}