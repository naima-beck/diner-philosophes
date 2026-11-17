package com.projet.philosopher.protocol;

/** POST /protocol/release : la demande (from, reqTs) est terminée. */
public record ReleaseMessage(int from, long reqTs, long ts) {
}
