package com.projet.philosopher.token.message;

/** POST /protocol/release : la demande (from, reqTs) est terminée. gen : voir RequestMessage. */
public record ReleaseMessage(int from, long reqTs, long ts, long gen) {

    public ReleaseMessage(int from, long reqTs, long ts) {
        this(from, reqTs, ts, 0L);
    }
}
