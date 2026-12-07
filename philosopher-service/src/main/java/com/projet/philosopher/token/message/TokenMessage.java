package com.projet.philosopher.token.message;

/** POST /protocol/token : transfert du jeton de forkId. epoch = numéro du transfert (anti-doublon). gen : voir RequestMessage. */
public record TokenMessage(int from, int forkId, long epoch, long ts, long gen) {

    public TokenMessage(int from, int forkId, long epoch, long ts) {
        this(from, forkId, epoch, ts, 0L);
    }
}
