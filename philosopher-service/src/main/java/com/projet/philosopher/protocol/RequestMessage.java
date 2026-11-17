package com.projet.philosopher.protocol;

import java.util.List;

/** POST /protocol/request (CONTRACT.md 5.4). Sert aussi à mémoriser une demande en attente. */
public record RequestMessage(int from, long ts, List<Integer> forks) {
}
