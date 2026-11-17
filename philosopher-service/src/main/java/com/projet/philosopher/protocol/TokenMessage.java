package com.projet.philosopher.protocol;

/** POST /protocol/token : transfert du jeton de forkId. epoch = numéro du transfert (anti-doublon). */
public record TokenMessage(int from, int forkId, long epoch, long ts) {
}
