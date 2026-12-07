package com.projet.philosopher.token.message;

import com.projet.philosopher.common.PhilosopherState;

import java.util.List;

/** GET /protocol/state : photo de l'état interne (debug et tests). */
public record ProtocolView(int philoId, long clock, PhilosopherState state, RequestMessage myReq,
                           List<Integer> tokens, List<Long> epochs, List<RequestMessage> known) {
}
