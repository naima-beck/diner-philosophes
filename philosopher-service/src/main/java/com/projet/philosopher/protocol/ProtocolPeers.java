package com.projet.philosopher.protocol;

/**
 * Envoi de messages aux autres philosophes.
 * IMPORTANT : les trois méthodes doivent être NON BLOQUANTES (elles sont appelées pendant que
 * TokenProtocol tient son verrou). Elles se contentent de mettre le message en file d'envoi.
 */
public interface ProtocolPeers {
    void sendRequest(int to, RequestMessage message);

    void sendToken(int to, TokenMessage message);

    void sendRelease(int to, ReleaseMessage message);
}
