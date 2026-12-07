package com.projet.philosopher.token.message;

import java.util.List;

/**
 * POST /protocol/request (CONTRACT.md 5.4). Sert aussi à mémoriser une demande en attente.
 * gen = génération du RESET qui a lancé ce tour (CONTRACT.md 5.10) ; absent dans le JSON = 0.
 */
public record RequestMessage(int from, long ts, List<Integer> forks, long gen) {

    public RequestMessage(int from, long ts, List<Integer> forks) {
        this(from, ts, forks, 0L);
    }
}
