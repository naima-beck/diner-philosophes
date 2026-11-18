package com.projet.philosopher.protocol;

/**
 * Message d'une génération plus récente que la mienne : l'expéditeur a déjà reçu un RESET que je n'ai pas
 * encore traité (Kafka ne livre pas les commandes à tout le monde au même instant). Réponse 409 : l'expéditeur
 * réessaie (CONTRACT.md 5.6), et le message sera accepté dès que j'aurai traité le RESET.
 */
public class GenerationAheadException extends RuntimeException {

    public GenerationAheadException(long received, long mine) {
        super("génération " + received + " en avance sur la mienne (" + mine + ")");
    }
}
